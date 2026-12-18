// Robolectric (androidx Fragment). Chat fragments are MockK mocks; ChatBackend is wrapped with mockkObject so
// the polling calls can be verified.
//
// Contract (EmbeddedPanelPolling, used by BoostAIChatView when its chat fragment goes away):
//   - removed (close, minimize, unmount) while another chat panel is resumed → polling handed back to it
//     (allowed, restarted in human chat); none resumed → nothing (the fragment's onPause suspended it);
//   - closed while another chat panel is resumed → NOT suspended (the hand-back stands), as on iOS;
//     closed with none → suspended;
//   - minimized → polling kept (allowed, restarted in human chat), with or without another chat;
//   - "another chat panel" = another embedded chat whose fragment is resumed, or a resumed chat activity.
package com.boostai.reactnative.panels

import androidx.fragment.app.Fragment
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import no.boostai.sdk.ChatBackend.ChatBackend
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EmbeddedPanelPollingTest {

    @Before
    fun setUp() {
        mockkObject(ChatBackend)
        every { ChatBackend.suspendPolling() } just runs
        every { ChatBackend.allowPolling() } just runs
        every { ChatBackend.startPolling() } just runs
        every { ChatBackend.isInHumanChat } returns true
    }

    @After
    fun tearDown() = unmockkAll()

    private fun chat(resumed: Boolean): Fragment = mockk { every { isResumed } returns resumed }

    /** What BoostAIChatView.close does: the removal hook, then the close decision. */
    private fun close(minimized: Boolean, anotherChatResumed: Boolean) {
        EmbeddedPanelPolling.onRemoved(anotherChatResumed)
        EmbeddedPanelPolling.onClosed(minimized, anotherChatResumed)
    }

    @Test
    fun anotherChatResumed_resumedEmbeddedChat() {
        assertTrue(EmbeddedPanelPolling.anotherChatResumed(listOf(chat(false), chat(true)), chatActivityResumed = false))
    }

    @Test
    fun anotherChatResumed_resumedChatActivity() {
        assertTrue(EmbeddedPanelPolling.anotherChatResumed(listOf(chat(false)), chatActivityResumed = true))
    }

    @Test
    fun anotherChatResumed_noneResumed() {
        // A view without a fragment (closed, not attached yet) counts as not resumed
        assertFalse(EmbeddedPanelPolling.anotherChatResumed(listOf(chat(false), null), chatActivityResumed = false))
        assertFalse(EmbeddedPanelPolling.anotherChatResumed(emptyList(), chatActivityResumed = false))
    }

    @Test
    fun close_withAnotherChatResumed_handsPollingBack_andDoesNotSuspend() {
        close(minimized = false, anotherChatResumed = true)
        verify(exactly = 0) { ChatBackend.suspendPolling() }
        verify(exactly = 1) { ChatBackend.allowPolling() }
        verify(exactly = 1) { ChatBackend.startPolling() }
    }

    @Test
    fun close_withNoOtherChat_suspendsPolling() {
        close(minimized = false, anotherChatResumed = false)
        verify(exactly = 1) { ChatBackend.suspendPolling() }
        verify(exactly = 0) { ChatBackend.allowPolling() }
        verify(exactly = 0) { ChatBackend.startPolling() }
    }

    @Test
    fun minimize_keepsPolling() {
        close(minimized = true, anotherChatResumed = false)
        verify(exactly = 0) { ChatBackend.suspendPolling() }
        verify(exactly = 1) { ChatBackend.allowPolling() }
        verify(exactly = 1) { ChatBackend.startPolling() }
    }

    @Test
    fun minimize_withAnotherChatResumed_neverSuspends() {
        close(minimized = true, anotherChatResumed = true)
        verify(exactly = 0) { ChatBackend.suspendPolling() }
    }

    @Test
    fun keptPolling_outsideHumanChat_isOnlyAllowed() {
        every { ChatBackend.isInHumanChat } returns false
        close(minimized = false, anotherChatResumed = true)
        verify(exactly = 1) { ChatBackend.allowPolling() }
        verify(exactly = 0) { ChatBackend.startPolling() }
        verify(exactly = 0) { ChatBackend.suspendPolling() }
    }

    @Test
    fun unmount_withNoOtherChat_leavesTheFragmentsSuspension() {
        EmbeddedPanelPolling.onRemoved(anotherChatResumed = false)
        verify(exactly = 0) { ChatBackend.suspendPolling() }
        verify(exactly = 0) { ChatBackend.allowPolling() }
    }
}
