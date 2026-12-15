package com.boostai.reactnative

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.uimanager.ThemedReactContext
import com.facebook.react.uimanager.ViewGroupManager
import com.facebook.react.uimanager.annotations.ReactProp
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.UI.AgentAvatarFragment

/**
 * ViewManager for the SDK's [AgentAvatarFragment] — a floating, inset-aware avatar that opens the
 * chat (ChatViewActivity) when tapped. Hosts the official SDK fragment (rather than a plain
 * ImageView) so it gets the SDK's system-bar inset positioning and behaviour.
 *
 * `avatarImageResource` is a drawable resource name. Custom styling is taken from the global config
 * (`BoostAI.setCustomConfig`) — Fabric view props can't carry an arbitrary config object, matching
 * how BoostAIChatView works.
 */
class BoostAIAvatarViewManager(
    private val reactContext: ReactApplicationContext
) : ViewGroupManager<FrameLayout>() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var avatarFragment: AgentAvatarFragment? = null
    private var avatarImageResId: Int? = null

    companion object {
        const val REACT_CLASS = "BoostAIAvatarView"
    }

    override fun getName(): String = REACT_CLASS

    override fun createViewInstance(reactContext: ThemedReactContext): FrameLayout {
        // Custom FrameLayout that forces a layout pass through to the embedded fragment view —
        // Fabric does not propagate layout to fragment children automatically.
        val container = object : FrameLayout(reactContext) {
            override fun requestLayout() {
                super.requestLayout()
                post {
                    if (width > 0 && height > 0) {
                        measure(
                            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
                        )
                        layout(left, top, right, bottom)
                    }
                }
            }

            override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                super.onLayout(changed, l, t, r, b)
                val w = r - l
                val h = b - t
                for (i in 0 until childCount) {
                    val child = getChildAt(i)
                    if (w > 0 && h > 0) {
                        child.measure(
                            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
                        )
                        child.layout(0, 0, w, h)
                    }
                }
            }
        }

        container.id = View.generateViewId()

        container.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                container.removeOnAttachStateChangeListener(this)
                mainHandler.post { initAvatarFragment(reactContext, container) }
            }

            override fun onViewDetachedFromWindow(v: View) {}
        })

        return container
    }

    private fun initAvatarFragment(context: ThemedReactContext, container: FrameLayout) {
        val activity = context.currentActivity as? FragmentActivity
        if (activity == null) {
            Log.e("BoostAIAvatarView", "Current activity is not a FragmentActivity")
            return
        }
        activity.runOnUiThread {
            try {
                val fragment = AgentAvatarFragment(avatarImageResId, ChatBackend.customConfig)
                avatarFragment = fragment
                activity.supportFragmentManager.beginTransaction()
                    .replace(container.id, fragment, "agent_avatar_fragment")
                    .commitNow()

                container.post {
                    container.requestLayout()
                    for (i in 0 until container.childCount) {
                        container.getChildAt(i)?.requestLayout()
                    }
                }
            } catch (e: Exception) {
                Log.e("BoostAIAvatarView", "Error initializing avatar fragment", e)
            }
        }
    }

    @ReactProp(name = "avatarImageResource")
    fun setAvatarImageResource(view: FrameLayout, resourceName: String?) {
        if (resourceName.isNullOrBlank()) return
        // Look in drawable first, then mipmap (launcher-style icons live in mipmap).
        var resId = reactContext.resources.getIdentifier(
            resourceName, "drawable", reactContext.packageName
        )
        if (resId == 0) {
            resId = reactContext.resources.getIdentifier(
                resourceName, "mipmap", reactContext.packageName
            )
        }
        if (resId != 0) {
            avatarImageResId = resId
            avatarFragment?.avatarImageResource = resId
        }
    }

    override fun onDropViewInstance(view: FrameLayout) {
        super.onDropViewInstance(view)
        avatarFragment = null
    }
}
