package com.boostai.reactnative

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.fragment.app.Fragment
import com.boostai.reactnative.panels.ChatActivityHooks
import com.facebook.react.uimanager.ThemedReactContext
import com.facebook.react.uimanager.ViewGroupManager
import com.facebook.react.uimanager.annotations.ReactProp
import no.boostai.sdk.UI.AgentAvatarFragment
import no.boostai.sdk.UI.Events.BoostUIEvents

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

    @ReactProp(name = "startConversationOnLoad", defaultBoolean = true)
    fun setStartConversationOnLoad(view: BoostAIAvatarView, startConversationOnLoad: Boolean) {
        view.startConversationOnLoad = startConversationOnLoad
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

    /** Whether the chat the avatar opens starts the conversation itself (default true). */
    var startConversationOnLoad: Boolean = true
        set(value) {
            field = value
            (fragment as? RNAgentAvatarFragment)?.startConversationOnLoad = value
        }

    override fun createFragment(): Fragment = RNAgentAvatarFragment().also {
        it.avatarImageResource = avatarImageResId
        it.startConversationOnLoad = startConversationOnLoad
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
 *
 * The tap opens the same chat activity as the SDK's handler (the SDK's `ChatViewActivity`, as a
 * dialog, with the live global config), plus the `startConversationOnLoad` option; the SDK's
 * listener is replaced, not added to, so one tap opens one chat.
 */
class RNAgentAvatarFragment : AgentAvatarFragment(null, null) {

    internal var host: BoostAIAvatarView? = null

    var startConversationOnLoad: Boolean = true

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        imageView.setOnClickListener {
            val activity = activity ?: return@setOnClickListener
            startActivity(ChatActivityHooks.chatIntent(activity, customConfig, isDialog = true, startConversationOnLoad))
            BoostUIEvents.notifyObservers(BoostUIEvents.Event.chatPanelOpened)
        }
    }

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
