// Robolectric (main-looper Handler). Panels are relaxed MockK ChatViewFragments.
//
// Contract (as on iOS): a panel waiting for startPanelConversation has its input blocked — once its view
// exists and again after every message the backend publishes (the SDK unblocks a panel whenever it
// renders one) — until startPanelConversation starts it; then no more blocking. The input field is
// disabled too (the SDK's hardware-Enter handler ignores isBlocked) and enabled again on start.
package com.boostai.reactnative.panels

import android.os.Looper
import android.widget.EditText
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.ChatBackend.Objects.Response.APIMessage
import no.boostai.sdk.UI.ChatViewFragment
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PanelStartsTest {

    private val input = mockk<EditText>(relaxed = true)
    private val panel = mockk<ChatViewFragment>(relaxed = true) {
        every { isAdded } returns true
        every { isResumed } returns true
        every { view } returns mockk(relaxed = true)
        every { editText } returns input
    }

    @After
    fun tearDown() {
        PanelStarts.unregister(panel)
    }

    private fun idleMainLooper() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun waitingPanel_isBlocked_alsoAfterEachMessage_untilStarted() {
        PanelStarts.register(panel)
        PanelStarts.blockIfWaiting(panel)
        verify(exactly = 1) { panel.setIsBlocked(true) }
        verify { input.isEnabled = false }

        PanelStarts.onMessageReceived(ChatBackend, APIMessage())
        idleMainLooper()
        verify(exactly = 2) { panel.setIsBlocked(true) }

        assertTrue(PanelStarts.start("token", null))
        verify { panel.start("token", null) }
        verify { input.isEnabled = true }
        clearMocks(panel, input, answers = false)
        PanelStarts.blockIfWaiting(panel)
        PanelStarts.onMessageReceived(ChatBackend, APIMessage())
        idleMainLooper()
        verify(exactly = 0) { panel.setIsBlocked(any()) }
        verify(exactly = 0) { input.isEnabled = false }
        assertFalse(PanelStarts.start(null, null))
    }

    @Test
    fun panelThatDoesNotWait_isNeverBlocked() {
        PanelStarts.blockIfWaiting(panel)
        verify(exactly = 0) { panel.setIsBlocked(any()) }
    }
}
