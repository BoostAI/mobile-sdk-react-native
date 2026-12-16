package com.boostai.reactnative.panels

import androidx.fragment.app.Fragment
import no.boostai.sdk.ChatBackend.ChatBackend

/**
 * Human-chat polling when an embedded `BoostAIChatView` loses its chat fragment (closed,
 * minimized or unmounted).
 *
 * The SDK's `ChatViewFragment.onPause` suspends polling globally, also when the fragment is
 * removed while another chat panel is still on screen — the one the user now sees. So:
 *
 * - **Removed** (every path, see [onRemoved]): if another chat panel is resumed, polling is handed
 *   back to it (allowed, and restarted in human chat).
 * - **Closed** ([onClosed]): polling is suspended like the SDK's own close — but only when no other
 *   chat panel is resumed; otherwise the hand-back above stands (iOS does the same).
 * - **Minimized** ([onClosed]): polling keeps running, so agent messages keep arriving.
 *
 * "Another chat panel" is another embedded chat whose fragment is resumed, or the SDK's chat
 * activity (`openChatModal`, avatar) while it is resumed — e.g. a `close` command sent from JS
 * while the modal chat is open and an element renderer keeps React Native running.
 */
internal object EmbeddedPanelPolling {

    /** Whether one of [otherEmbeddedChats] is resumed, or [chatActivityResumed]. */
    fun anotherChatResumed(otherEmbeddedChats: Iterable<Fragment?>, chatActivityResumed: Boolean): Boolean =
        chatActivityResumed || otherEmbeddedChats.any { it?.isResumed == true }

    /** Right after the embedded chat fragment was removed. */
    fun onRemoved(anotherChatResumed: Boolean) {
        if (anotherChatResumed) keepPolling()
    }

    /** After [onRemoved], when the panel was closed ([minimized] false) or minimized. */
    fun onClosed(minimized: Boolean, anotherChatResumed: Boolean) {
        when {
            minimized -> keepPolling()
            // onRemoved handed polling back to the chat on screen
            anotherChatResumed -> {}
            else -> ChatBackend.suspendPolling()
        }
    }

    /** Lift the suspension the removed fragment's onPause applied; restart the timer in human chat. */
    private fun keepPolling() {
        ChatBackend.allowPolling()
        if (ChatBackend.isInHumanChat) ChatBackend.startPolling()
    }
}
