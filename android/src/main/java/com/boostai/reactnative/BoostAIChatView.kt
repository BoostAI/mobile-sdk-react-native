package com.boostai.reactnative

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.facebook.react.uimanager.ThemedReactContext
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.ChatBackend.Objects.ChatConfig
import no.boostai.sdk.UI.ChatViewFragment
import no.boostai.sdk.UI.Events.BoostUIEvents
import java.util.Collections
import java.util.WeakHashMap

/**
 * The native view behind `<BoostAIChatView>`: hosts one [RNChatViewFragment].
 *
 * The fragment is created without a per-view custom config, so it reads the live global config
 * (`ChatBackend.customConfig`, set through `BoostAI.setCustomConfig`) like the native SDK does.
 */
class BoostAIChatView(context: ThemedReactContext) : FragmentHostLayout(context) {

    override val logTag = "BoostAIChatView"

    var isDialog: Boolean = false
        set(value) {
            field = value
            (fragment as? ChatViewFragment)?.isDialog = value
        }

    private val chatFragment: ChatViewFragment?
        get() = fragment as? ChatViewFragment

    init {
        liveViews.add(this)
    }

    override fun createFragment(): Fragment = RNChatViewFragment().also {
        it.isDialog = isDialog
        it.host = this
    }

    override fun onFragmentRemoved(removed: Fragment) {
        (removed as? RNChatViewFragment)?.host = null
        // The removed fragment's onPause suspended polling globally. If another embedded chat is
        // still on screen, it is the one the user sees: let polling continue for it.
        if (liveViews.any { it !== this && it.chatFragment?.isResumed == true }) {
            ChatBackend.allowPolling()
            if (ChatBackend.isInHumanChat) ChatBackend.startPolling()
        }
    }

    // ==================== Commands ====================

    /**
     * Close the embedded chat: remove the chat fragment from this view (the host activity keeps
     * running), stop human-chat polling and publish `chatPanelClosed`. The view stays mounted but
     * empty; unmount it (or mount a new one) to show the chat again.
     */
    fun close() {
        if (fragment == null) return
        removeFragment()
        ChatBackend.suspendPolling()
        BoostUIEvents.notifyObservers(BoostUIEvents.Event.chatPanelClosed)
    }

    fun showSettings() {
        chatFragment?.takeIf { it.view != null }?.showMenu()
    }

    fun hideSettings() {
        chatFragment?.takeIf { it.view != null }?.hideMenu()
    }

    fun showFeedback() {
        chatFragment?.takeIf { it.view != null }?.showFeedback()
    }

    fun hideFeedback() {
        chatFragment?.takeIf { it.view != null }?.hideFeedback()
    }

    override fun dispose() {
        super.dispose()
        liveViews.remove(this)
    }

    private companion object {
        /** Mounted chat views, so a removed fragment can hand polling back to a visible one. */
        val liveViews: MutableSet<BoostAIChatView> =
            Collections.newSetFromMap(WeakHashMap<BoostAIChatView, Boolean>())
    }
}

/**
 * [ChatViewFragment] as embedded in a React Native view.
 *
 * - [closeChat] (reached from the SDK's own UI, e.g. the feedback sheet's back button in dialog
 *   mode) closes the embedded view instead of finishing the host activity — the SDK's default
 *   `activity.finish()` would close the whole React Native app.
 * - A copy re-created by FragmentManager from saved state (activity or process recreation) has no
 *   [host]: React Native rebuilds its views and a fresh fragment from JS, so the restored copy is
 *   given no view and removed immediately. Otherwise it would run a hidden second chat (starting a
 *   conversation, observing the backend) in the background.
 */
class RNChatViewFragment : ChatViewFragment() {

    /** The view hosting this fragment; null for a fragment restored by FragmentManager. */
    internal var host: BoostAIChatView? = null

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

    override fun onConfigReceived(backend: ChatBackend, config: ChatConfig) {
        if (view == null) return
        super.onConfigReceived(backend, config)
    }

    override fun onFailure(backend: ChatBackend, error: Exception) {
        if (view == null) return
        super.onFailure(backend, error)
    }

    override fun closeChat() {
        val host = host ?: return
        host.post { host.close() }
    }
}
