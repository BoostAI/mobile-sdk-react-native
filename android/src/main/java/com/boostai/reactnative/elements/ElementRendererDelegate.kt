package com.boostai.reactnative.elements

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import com.boostai.reactnative.converters.MessageConverter
import com.facebook.react.ReactApplication
import com.facebook.react.ReactHost
import com.facebook.react.bridge.Arguments
import com.facebook.react.interfaces.fabric.ReactSurface
import no.boostai.sdk.ChatBackend.Objects.Response.Element
import no.boostai.sdk.ChatBackend.Objects.Response.ElementType
import no.boostai.sdk.ChatBackend.Objects.Response.Payload
import no.boostai.sdk.UI.ChatMessageFeedbackDelegate
import no.boostai.sdk.UI.ChatMessagePartView
import no.boostai.sdk.UI.ChatViewFragment
import no.boostai.sdk.UI.ChatViewFragmentDelegate

/**
 * The [ChatViewFragmentDelegate] of every chat panel the wrapper creates. For an element the JS
 * element renderer matches ([ElementRenderer]) it returns an [ElementSurfaceView] running the
 * registered component; for every other element null, which keeps the SDK's own rendering.
 *
 * @param chatFragment the panel's chat fragment, looked up when an element is rendered (its
 *   context hosts the surface, and its `scrollToBottom` follows the element as it gets its size)
 */
internal class ElementRendererDelegate(
    private val chatFragment: () -> ChatViewFragment?
) : ChatViewFragmentDelegate {

    override fun getChatMessagePartView(
        element: Element,
        responseId: String?,
        isClient: Boolean,
        animated: Boolean
    ): View? {
        val config = ElementRenderer.configFor(element) ?: return null
        val fragment = chatFragment() ?: return null
        val context = fragment.context ?: return null
        val reactHost = (context.applicationContext as? ReactApplication)?.reactHost
        if (reactHost == null) {
            Log.w(TAG, "No ReactHost (the Application is not a New Architecture ReactApplication): " +
                "rendering the element with the SDK")
            return null
        }
        val props = Arguments.toBundle(MessageConverter.elementRendererProps(element, responseId, isClient))
            ?: return null
        return ElementSurfaceView(
            context,
            reactHost,
            config.componentName,
            props,
            feedbackPart = {
                // An element part without content: only its thumbs row (feedback for responseId)
                ChatMessagePartView(
                    context,
                    Element(Payload(), ElementType.TEXT),
                    responseId,
                    customConfig = fragment.customConfig
                )
            },
            onContentShown = { if (fragment.view != null) fragment.scrollToBottom() }
        )
    }

    // Null keeps the SDK's own settings and feedback screens
    override fun getSettingsFragment(): Fragment? = null

    override fun getFeedbackFragment(): Fragment? = null

    private companion object {
        const val TAG = "BoostAIElementRenderer"
    }
}

/**
 * A message element rendered by a React Native component: hosts one Fabric [ReactSurface] of the
 * app's [ReactHost], whose root component gets [initialProps].
 *
 * **Sizing.** The SDK adds element views to a vertical `LinearLayout` of fixed width inside a
 * `ScrollView`, so this view is measured with an exact width and an unspecified (or at-most)
 * height. The surface view is a `MATCH_PARENT` × `WRAP_CONTENT` child, so it gets the same specs.
 * `ReactSurfaceView.onMeasure` hands them to Fabric as the root's layout constraints (exact width,
 * unbounded height → the component's natural height) and reports the height of its laid-out
 * content. Fabric mounts the content asynchronously, so the first pass measures 0; when the
 * root's child gets its frame, Fabric's `SurfaceMountingManager.updateLayout` calls
 * `requestLayout()` on the surface view (it is a `RootView`). That request alone is not reliable:
 * `View.requestLayout` stops climbing at an ancestor that already has a layout request pending,
 * and inside an embedded `BoostAIChatView` the ancestors are Fabric views whose pending requests
 * are never served by a normal traversal, so the element could stay 0 px high (seen on device).
 * [contentSizeWatcher] therefore compares the surface's height with its content's on every frame
 * and, when they differ, requests layout on every ancestor explicitly; that reaches the window
 * (modal) or `FragmentHostLayout`, which runs the pass itself (embedded). The first non-zero height scrolls the chat to the bottom again
 * ([onContentShown]): the SDK's own scroll ran when the view was added, while it was still empty.
 * Only size changes of the component's top-level view(s) re-measure (the root view's own size
 * follows its content); deeper changes that leave the root's size alone need no native layout.
 *
 * **Feedback.** When this element is the last one of a bot message that allows feedback, the SDK
 * calls [showFeedbackButtons]; the SDK's thumbs row ([feedbackPart], a content-less SDK part) is
 * then added under the component, aligned to the end like under the SDK's own bubbles.
 *
 * **Lifecycle.** The surface is created and started when the view is attached to a window and
 * stopped and detached from the host once it has been detached from the window — the message list
 * or the whole panel was removed (chat closed, activity destroyed or recreated, conversation
 * reset). The stop is posted, so a detach/re-attach within one main-loop turn (re-parenting) keeps
 * the surface; a later re-attach starts a fresh surface with the same props (component state is
 * not kept). The SDK 1.3.2 message list does not recycle views, so each view shows one element for
 * its whole life.
 */
@SuppressLint("ViewConstructor")
internal class ElementSurfaceView(
    context: Context,
    private val reactHost: ReactHost,
    private val componentName: String,
    private val initialProps: Bundle,
    private val feedbackPart: () -> View,
    private val onContentShown: () -> Unit
) : LinearLayout(context), ChatMessageFeedbackDelegate {

    private var surface: ReactSurface? = null
    private var feedbackView: View? = null
    private var contentShown = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val releaseIfDetached = Runnable { if (!isAttachedToWindow) releaseSurface() }

    /** Content height a re-layout was last requested for, so a capped height cannot loop. */
    private var requestedContentHeight = -1

    private val contentSizeWatcher = ViewTreeObserver.OnPreDrawListener {
        val surfaceView = surface?.view
        if (surfaceView != null) {
            // The height ReactSurfaceView.onMeasure reports for unconstrained content
            var contentHeight = 0
            for (i in 0 until surfaceView.childCount) {
                val child = surfaceView.getChildAt(i)
                contentHeight = maxOf(contentHeight, child.top + child.measuredHeight + child.paddingTop + child.paddingBottom)
            }
            if (contentHeight != surfaceView.height && contentHeight != requestedContentHeight) {
                requestedContentHeight = contentHeight
                var view: View? = surfaceView
                while (view != null) {
                    view.requestLayout()
                    view = view.parent as? View
                }
            }
        }
        true
    }

    private val surfaceLayoutListener = OnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
        if (!contentShown && bottom > top) {
            contentShown = true
            onContentShown()
        }
    }

    init {
        orientation = VERTICAL
        layoutParams = ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        mainHandler.removeCallbacks(releaseIfDetached)
        if (surface == null) startSurface()
        viewTreeObserver.addOnPreDrawListener(contentSizeWatcher)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(contentSizeWatcher)
        super.onDetachedFromWindow()
        // A Handler rather than View.post: a detached view queues posts until it is attached again
        mainHandler.post(releaseIfDetached)
    }

    override fun showFeedbackButtons() {
        if (feedbackView != null) return
        val part = feedbackPart()
        // The part's only child is its fixed-width content column; END puts the thumbs at the
        // right edge of the element, as the SDK does under a full-width bubble
        ((part as? ViewGroup)?.getChildAt(0) as? LinearLayout)?.gravity = Gravity.END
        addView(part)
        (part as? ChatMessageFeedbackDelegate)?.showFeedbackButtons()
        feedbackView = part
    }

    private fun startSurface() {
        val newSurface = reactHost.createSurface(context, componentName, initialProps)
        val surfaceView = newSurface.view ?: return
        surfaceView.addOnLayoutChangeListener(surfaceLayoutListener)
        addView(surfaceView, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        surface = newSurface
        newSurface.start()
    }

    private fun releaseSurface() {
        val current = surface ?: return
        surface = null
        requestedContentHeight = -1
        current.stop()
        current.detach()
        current.view?.let {
            it.removeOnLayoutChangeListener(surfaceLayoutListener)
            removeView(it)
        }
    }
}
