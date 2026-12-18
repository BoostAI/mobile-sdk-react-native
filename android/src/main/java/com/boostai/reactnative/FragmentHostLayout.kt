package com.boostai.reactnative

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import com.facebook.react.uimanager.ThemedReactContext
import no.boostai.sdk.UI.ChatViewActivity

/**
 * A React Native (Fabric) view that hosts exactly one SDK fragment.
 *
 * Every instance owns its own fragment — the view managers are singletons and keep no per-view
 * state, so several views can coexist and commands act on the view they target.
 *
 * The fragment is added to the FragmentManager of the activity that owns the view (see
 * [hostActivity]) **without a container id**, and its view is attached to this layout by hand
 * (see [lifecycleCallbacks]). FragmentManager therefore never has to find a container in the
 * activity's window, which is what lets the view work inside an RN
 * `<Modal>` (a separate Dialog window), and no generated view id has to survive a state restore.
 * Fragments re-created by FragmentManager after activity or process recreation are discarded by
 * the fragment subclasses themselves ([RNChatViewFragment], [RNAgentAvatarFragment]): RN rebuilds
 * the views — and with them new fragments — from JS.
 *
 * [dispose] (called from the view manager's `onDropViewInstance`) removes the fragment
 * synchronously, so an unmounted view leaves no fragment running in the background.
 *
 * Window insets are clipped to this view's bounds before they reach the fragment (see
 * [clipInsetsToBounds]): the SDK fragments pad themselves by the full system-bar / IME insets,
 * which is right for a full-screen activity but double-pads a view that sits above a tab bar, a
 * SafeAreaView inset or the keyboard edge.
 */
abstract class FragmentHostLayout(
    private val themedContext: ThemedReactContext
) : FrameLayout(themedContext) {

    /** The hosted fragment, or null before it is attached and after it has been removed. */
    protected var fragment: Fragment? = null
        private set

    private var fragmentManager: FragmentManager? = null
    private var attachedFragmentView: View? = null

    /** Set once the view has been dropped or explicitly closed: no fragment is (re)created. */
    protected var finished = false
        private set

    protected abstract val logTag: String

    /** Creates the fragment for this view. Called on the main thread, once. */
    protected abstract fun createFragment(): Fragment

    /** Hook called right after the fragment has been removed from the FragmentManager. */
    protected open fun onFragmentRemoved(removed: Fragment) {}

    private val lifecycleCallbacks = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentViewCreated(
            fm: FragmentManager,
            f: Fragment,
            v: View,
            savedInstanceState: android.os.Bundle?
        ) {
            if (f === fragment) attachFragmentView(v)
        }

        override fun onFragmentViewDestroyed(fm: FragmentManager, f: Fragment) {
            if (f === fragment) detachFragmentView()
        }
    }

    // ==================== Window insets ====================

    /** Last insets the window dispatched to this view, unclipped. */
    private var windowInsets: WindowInsetsCompat? = null
    private val dispatchedBounds = IntArray(4)
    private val location = IntArray(2)

    private val insetTypes = intArrayOf(
        WindowInsetsCompat.Type.statusBars(),
        WindowInsetsCompat.Type.navigationBars(),
        WindowInsetsCompat.Type.captionBar(),
        WindowInsetsCompat.Type.ime(),
        WindowInsetsCompat.Type.displayCutout(),
        WindowInsetsCompat.Type.tappableElement(),
        WindowInsetsCompat.Type.systemGestures(),
        WindowInsetsCompat.Type.mandatorySystemGestures()
    )

    init {
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            windowInsets = insets
            dispatchClippedInsets()
            WindowInsetsCompat.CONSUMED
        }
    }

    /**
     * Re-dispatch when the view moves or resizes, since the overlap with the bars changes (e.g. an
     * RN `<Modal>` shrinking its content for the keyboard). A pre-draw check rather than a global
     * layout listener: Fabric positions views with direct `layout()` calls, outside the traversal
     * that fires global-layout callbacks.
     */
    private val boundsListener = ViewTreeObserver.OnPreDrawListener {
        if (windowInsets != null) {
            getLocationInWindow(location)
            if (location[0] != dispatchedBounds[0] || location[1] != dispatchedBounds[1] ||
                width != dispatchedBounds[2] || height != dispatchedBounds[3]
            ) {
                dispatchClippedInsets()
            }
        }
        true
    }

    private fun dispatchClippedInsets() {
        val insets = windowInsets ?: return
        val clipped = clipInsetsToBounds(insets)
        for (i in 0 until childCount) ViewCompat.dispatchApplyWindowInsets(getChildAt(i), clipped)
    }

    /**
     * Keep only the part of each inset that actually overlaps this view: a navigation bar or
     * keyboard covering the bottom 300px of the window overlaps a view ending 200px above the
     * window bottom by 100px.
     */
    private fun clipInsetsToBounds(insets: WindowInsetsCompat): WindowInsetsCompat {
        getLocationInWindow(location)
        val left = location[0]
        val top = location[1]
        val right = left + width
        val bottom = top + height
        dispatchedBounds[0] = left
        dispatchedBounds[1] = top
        dispatchedBounds[2] = width
        dispatchedBounds[3] = height
        val windowWidth = rootView.width
        val windowHeight = rootView.height

        val builder = WindowInsetsCompat.Builder(insets)
        for (type in insetTypes) {
            val inset = insets.getInsets(type)
            builder.setInsets(
                type,
                Insets.of(
                    maxOf(0, inset.left - left),
                    maxOf(0, inset.top - top),
                    maxOf(0, right - (windowWidth - inset.right)),
                    maxOf(0, bottom - (windowHeight - inset.bottom))
                )
            )
        }
        return builder.build()
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(boundsListener)
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(boundsListener)
        // Posted so the fragment transaction never runs inside another view/fragment callback
        if (fragment == null && !finished) post { attachFragment() }
    }

    private fun attachFragment() {
        if (fragment != null || finished || !isAttachedToWindow) return

        val activity = hostActivity(context, rootView?.context, themedContext.currentActivity)
        if (activity == null) {
            Log.e(logTag, "Cannot host the Boost.ai fragment: the view's activity is not a FragmentActivity")
            return
        }
        val fm = activity.supportFragmentManager
        if (fm.isDestroyed) return

        val newFragment = createFragment()
        fragment = newFragment
        fragmentManager = fm
        fm.registerFragmentLifecycleCallbacks(lifecycleCallbacks, false)
        try {
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .add(newFragment, null)
                .commitNowAllowingStateLoss()
        } catch (e: IllegalStateException) {
            Log.e(logTag, "Could not add the Boost.ai fragment", e)
            fm.unregisterFragmentLifecycleCallbacks(lifecycleCallbacks)
            fragment = null
            fragmentManager = null
        }
    }

    private fun attachFragmentView(view: View) {
        if (attachedFragmentView === view) return
        detachFragmentView()
        (view.parent as? ViewGroup)?.removeView(view)
        addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        attachedFragmentView = view
        requestLayout()
        dispatchClippedInsets()
    }

    private fun detachFragmentView() {
        attachedFragmentView?.let { removeView(it) }
        attachedFragmentView = null
    }

    /**
     * Remove the hosted fragment (synchronously when possible). The view stays empty afterwards;
     * no new fragment is created for it.
     */
    protected fun removeFragment() {
        finished = true
        val current = fragment ?: return
        val fm = fragmentManager

        if (fm != null && !fm.isDestroyed && current.isAdded) {
            try {
                fm.beginTransaction().remove(current).commitNowAllowingStateLoss()
            } catch (e: IllegalStateException) {
                // Already executing transactions (re-entrant call): fall back to an async commit
                fm.beginTransaction().remove(current).commitAllowingStateLoss()
            }
        }
        fm?.unregisterFragmentLifecycleCallbacks(lifecycleCallbacks)
        detachFragmentView()
        removeAllViews()
        fragment = null
        fragmentManager = null
        onFragmentRemoved(current)
    }

    /** Called when React Native drops this view. */
    open fun dispose() {
        removeFragment()
    }

    internal companion object {
        /**
         * The activity whose FragmentManager hosts the fragment: the one that owns the view's
         * window, found by unwrapping the view's context (a [ThemedReactContext] wrapping the
         * context of the RN surface, i.e. the React Native activity), then its root view's context
         * (an RN `<Modal>` dialog wraps its activity). The ReactContext's current activity is
         * only a fallback: while an element renderer is set, the SDK's chat activity is the
         * current activity (see ChatActivityHooks), and a fragment added there would die with
         * that chat. [ChatViewActivity] is never used.
         */
        fun hostActivity(viewContext: Context?, rootViewContext: Context?, currentActivity: Activity?): FragmentActivity? =
            unwrapHostActivity(viewContext)
                ?: unwrapHostActivity(rootViewContext)
                ?: (currentActivity as? FragmentActivity)?.takeUnless { it is ChatViewActivity }

        /** The first [FragmentActivity] other than [ChatViewActivity] in [context]'s wrapper chain. */
        fun unwrapHostActivity(context: Context?): FragmentActivity? {
            var current = context
            // Bounded: a wrapper chain is short, and a misbehaving one must not loop forever
            repeat(MAX_CONTEXT_DEPTH) {
                when (current) {
                    is ChatViewActivity -> return null
                    is FragmentActivity -> return current as FragmentActivity
                    is ContextWrapper -> {
                        val base = (current as ContextWrapper).baseContext
                        if (base == null || base === current) return null
                        current = base
                    }
                    else -> return null
                }
            }
            return null
        }

        private const val MAX_CONTEXT_DEPTH = 32
    }

    // ==================== Fabric layout ====================
    // Fabric lays out React children only; native children added outside of React (the
    // fragment's view) are never measured. Do it here, or the fragment view stays 0x0.

    private var layoutPassPending = false

    override fun requestLayout() {
        super.requestLayout()
        if (layoutPassPending) return
        layoutPassPending = true
        post {
            layoutPassPending = false
            if (width > 0 && height > 0) {
                measure(
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
                )
                layout(left, top, right, bottom)
            }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val w = right - left
        val h = bottom - top
        if (w <= 0 || h <= 0) return
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
            )
            child.layout(0, 0, w, h)
        }
    }
}
