package com.boostai.reactnative

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.fragment.app.Fragment
import com.facebook.react.uimanager.ThemedReactContext
import com.facebook.react.uimanager.ViewGroupManager
import com.facebook.react.uimanager.annotations.ReactProp
import no.boostai.sdk.UI.AgentAvatarFragment

/**
 * ViewManager for `<BoostAIAvatarView>`: hosts the SDK's [AgentAvatarFragment] — a floating,
 * inset-aware avatar that opens the chat (ChatViewActivity) when tapped.
 *
 * `avatarImageResource` is a drawable (or mipmap) resource name and may change at any time.
 * Styling comes from the live global config (`BoostAI.setCustomConfig`): the fragment is created
 * without a config snapshot, so ChatViewActivity resolves `ChatBackend.customConfig` when the
 * avatar is tapped — a later `setCustomConfig` applies.
 */
class BoostAIAvatarViewManager : ViewGroupManager<BoostAIAvatarView>() {

    companion object {
        const val REACT_CLASS = "BoostAIAvatarView"
    }

    override fun getName(): String = REACT_CLASS

    override fun createViewInstance(reactContext: ThemedReactContext): BoostAIAvatarView =
        BoostAIAvatarView(reactContext)

    @ReactProp(name = "avatarImageResource")
    fun setAvatarImageResource(view: BoostAIAvatarView, resourceName: String?) {
        view.setAvatarImage(resolveImageResource(view, resourceName))
    }

    override fun onDropViewInstance(view: BoostAIAvatarView) {
        super.onDropViewInstance(view)
        view.dispose()
    }

    override fun needsCustomLayoutForChildren(): Boolean = true

    /** Look the name up as a drawable first, then as a mipmap (launcher-style icons live there). */
    @DrawableRes
    private fun resolveImageResource(view: View, resourceName: String?): Int? {
        if (resourceName.isNullOrBlank()) return null
        val resources = view.context.resources
        val packageName = view.context.packageName
        return listOf("drawable", "mipmap")
            .map { type -> resources.getIdentifier(resourceName, type, packageName) }
            .firstOrNull { it != 0 }
    }
}

/** The native view behind `<BoostAIAvatarView>`: hosts one [RNAgentAvatarFragment]. */
class BoostAIAvatarView(context: ThemedReactContext) : FragmentHostLayout(context) {

    override val logTag = "BoostAIAvatarView"

    @DrawableRes
    private var avatarImageResId: Int? = null

    override fun createFragment(): Fragment = RNAgentAvatarFragment().also {
        it.avatarImageResource = avatarImageResId
        it.host = this
    }

    override fun onFragmentRemoved(removed: Fragment) {
        (removed as? RNAgentAvatarFragment)?.host = null
    }

    /** Apply a new avatar image, also when the fragment is already showing. Null clears it. */
    fun setAvatarImage(@DrawableRes resId: Int?) {
        avatarImageResId = resId
        val avatar = fragment as? RNAgentAvatarFragment ?: return
        avatar.avatarImageResource = resId
        if (avatar.view != null) {
            if (resId != null) avatar.imageView.setImageResource(resId)
            else avatar.imageView.setImageDrawable(null)
        }
    }
}

/**
 * [AgentAvatarFragment] as embedded in a React Native view. A copy re-created by FragmentManager
 * from saved state has no [host] (React Native rebuilds the view from JS), so it gets no view and
 * removes itself — see [RNChatViewFragment].
 */
class RNAgentAvatarFragment : AgentAvatarFragment(null, null) {

    internal var host: BoostAIAvatarView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (host == null) {
            parentFragmentManager.beginTransaction().remove(this).commitAllowingStateLoss()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = if (host == null) null else super.onCreateView(inflater, container, savedInstanceState)
}
