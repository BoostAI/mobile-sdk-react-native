package com.boostai.reactnative.panels

import android.os.Handler
import android.os.Looper
import kotlinx.serialization.json.JsonElement
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.ChatBackend.Objects.Response.APIMessage
import no.boostai.sdk.UI.ChatViewFragment
import java.util.Collections
import java.util.WeakHashMap

/**
 * Chat panels opened with `startConversationOnLoad: false` that have not been started yet, for
 * `BoostAI.startPanelConversation` (e.g. the app opens the chat first and starts it once an
 * asynchronous login has produced the user token). Main thread only.
 *
 * A waiting panel's input is blocked, as on iOS: SDK 1.3.2 leaves it enabled
 * (`ChatViewFragment.isBlocked` defaults to false), and a message typed there would start the
 * conversation without the user token the app is about to provide. The SDK unblocks a panel
 * whenever it renders a message (`setIsBlocked(ChatBackend.isBlocked)`), so a waiting panel is
 * blocked again after every message; [start] lifts it for good (the SDK's `start` replays the
 * conversation, which applies the backend's `isBlocked`). The input field is also disabled: the
 * SDK's block hides the keyboard and disables the send button, but its hardware-Enter handler
 * submits regardless (`ChatViewFragment.submitText` does not check `isBlocked`).
 */
object PanelStarts : ChatBackend.MessageObserver {

    private val waiting: MutableSet<ChatViewFragment> =
        Collections.newSetFromMap(WeakHashMap<ChatViewFragment, Boolean>())

    private var observing = false
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun register(panel: ChatViewFragment) {
        waiting.add(panel)
        if (!observing) {
            // ChatBackend keeps a weak reference; this object is never collected
            ChatBackend.addMessageObserver(this)
            observing = true
        }
    }

    fun unregister(panel: ChatViewFragment) {
        waiting.remove(panel)
    }

    /** Whether [panel] is registered and has not been started or released by [start] yet. */
    fun isWaiting(panel: ChatViewFragment): Boolean = panel in waiting

    /** Block [panel]'s input if it waits to be started. Call once its view exists. */
    fun blockIfWaiting(panel: ChatViewFragment) {
        if (panel !in waiting || panel.view == null) return
        panel.setIsBlocked(true)
        panel.editText.isEnabled = false
    }

    /**
     * Start (or resume) the conversation in a waiting panel — the resumed one if there are
     * several — with [userToken] / [customPayload] set first (`ChatViewFragment.start`). The other
     * waiting panels observe the backend and show the same conversation, so they are released
     * without sending a second START (their input unblocks with the first message they render).
     * Returns false (and does nothing) when no panel is waiting.
     */
    fun start(userToken: String?, customPayload: JsonElement?): Boolean {
        val live = waiting.filter { it.isAdded && it.view != null }
        waiting.clear()
        // The SDK unblocks each panel itself (start replays; the others with their next message)
        live.forEach { it.editText.isEnabled = true }
        val panel = live.firstOrNull { it.isResumed } ?: live.firstOrNull() ?: return false
        panel.start(userToken, customPayload)
        return true
    }

    override fun onMessageReceived(backend: ChatBackend, message: APIMessage) {
        if (waiting.isEmpty()) return
        // Posted: the panels' own observers (which unblock) run in the same dispatch, in
        // registration order, so re-block once all of them are done
        mainHandler.post { waiting.toList().forEach { blockIfWaiting(it) } }
    }

    override fun onFailure(backend: ChatBackend, error: Exception) {}
}
