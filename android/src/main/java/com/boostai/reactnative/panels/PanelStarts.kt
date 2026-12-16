package com.boostai.reactnative.panels

import kotlinx.serialization.json.JsonElement
import no.boostai.sdk.UI.ChatViewFragment
import java.util.Collections
import java.util.WeakHashMap

/**
 * Chat panels opened with `startConversationOnLoad: false` that have not been started yet, for
 * `BoostAI.startPanelConversation` (e.g. the app opens the chat first and starts it once an
 * asynchronous login has produced the user token). Main thread only.
 */
object PanelStarts {

    private val waiting: MutableSet<ChatViewFragment> =
        Collections.newSetFromMap(WeakHashMap<ChatViewFragment, Boolean>())

    fun register(panel: ChatViewFragment) {
        waiting.add(panel)
    }

    fun unregister(panel: ChatViewFragment) {
        waiting.remove(panel)
    }

    /**
     * Start (or resume) the conversation in a waiting panel — the resumed one if there are
     * several — with [userToken] / [customPayload] set first (`ChatViewFragment.start`). The other
     * waiting panels observe the backend and show the same conversation, so they are released
     * without sending a second START. Returns false (and does nothing) when no panel is waiting.
     */
    fun start(userToken: String?, customPayload: JsonElement?): Boolean {
        val live = waiting.filter { it.isAdded && it.view != null }
        waiting.clear()
        val panel = live.firstOrNull { it.isResumed } ?: live.firstOrNull() ?: return false
        panel.start(userToken, customPayload)
        return true
    }
}
