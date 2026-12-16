// Robolectric (main-looper Handler). The SDK's ChatViewActivity instances are MockK mocks driven through the
// lifecycle callbacks the way Android calls them; ChatBackend is wrapped with mockkObject so the polling
// calls can be verified.
//
// Contract:
//   - a chat activity that finishes without the SDK publishing close/minimize (system Back, the only
//     way out with isDialog:false) publishes chatPanelClosed exactly once and suspends polling;
//   - after the SDK's own close nothing more is published; after its minimize nothing is published
//     and polling is allowed again (restarted in human chat) once the pause is done — as on iOS;
//   - a close/minimize published by an embedded BoostAIChatView is not taken for the chat activity's;
//   - recreation (rotation) publishes nothing;
//   - a chat launched with a token counts as open from the launch until it finishes (avatar
//     double-tap guard); a launch whose activity never appears stops counting after the timeout.
package com.boostai.reactnative.panels

import android.app.Activity
import android.content.Intent
import android.os.Looper
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.UI.ChatViewActivity
import no.boostai.sdk.UI.Events.BoostUIEvents
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatActivityHooksTest {

    private val published = mutableListOf<BoostUIEvents.Event>()
    private val recorder = object : BoostUIEvents.Observer {
        override fun onUIEventReceived(event: BoostUIEvents.Event, detail: Any?) {
            published += event
        }
    }

    @Before
    fun setUp() {
        mockkObject(ChatBackend)
        every { ChatBackend.suspendPolling() } just runs
        every { ChatBackend.allowPolling() } just runs
        every { ChatBackend.startPolling() } just runs
        every { ChatBackend.isInHumanChat } returns true
        // What install() does besides registering the lifecycle callbacks
        BoostUIEvents.addObserver(ChatActivityHooks)
        BoostUIEvents.addObserver(recorder)
    }

    @After
    fun tearDown() {
        BoostUIEvents.removeObserver(recorder)
        BoostUIEvents.removeObserver(ChatActivityHooks)
        unmockkAll()
    }

    private fun chatActivity(finishing: Boolean = true, intent: Intent = Intent()): ChatViewActivity =
        mockk(relaxed = true) {
            every { isFinishing } returns finishing
            every { this@mockk.intent } returns intent
        }

    private fun idleMainLooper() = shadowOf(Looper.getMainLooper()).idle()

    /** The SDK button handler publishes while the activity is resumed; Android pauses it later. */
    private fun leave(chat: ChatViewActivity, sdkEvent: BoostUIEvents.Event? = null) {
        ChatActivityHooks.onActivityResumed(chat)
        sdkEvent?.let { BoostUIEvents.notifyObservers(it) }
        ChatActivityHooks.onActivityPaused(chat)
        ChatActivityHooks.onActivityDestroyed(chat)
        idleMainLooper()
    }

    @Test
    fun back_publishesChatPanelClosedOnce_andSuspendsPolling() {
        leave(chatActivity())
        assertEquals(listOf(BoostUIEvents.Event.chatPanelClosed), published)
        verify(exactly = 1) { ChatBackend.suspendPolling() }
        verify(exactly = 0) { ChatBackend.allowPolling() }
    }

    @Test
    fun sdkClose_isNotPublishedAgain() {
        leave(chatActivity(), BoostUIEvents.Event.chatPanelClosed)
        assertEquals(listOf(BoostUIEvents.Event.chatPanelClosed), published)
        // The SDK's close suspends polling itself
        verify(exactly = 0) { ChatBackend.suspendPolling() }
    }

    @Test
    fun sdkMinimize_publishesNothingMore_andKeepsPollingInHumanChat() {
        leave(chatActivity(), BoostUIEvents.Event.chatPanelMinimized)
        assertEquals(listOf(BoostUIEvents.Event.chatPanelMinimized), published)
        verify(exactly = 0) { ChatBackend.suspendPolling() }
        verify(exactly = 1) { ChatBackend.allowPolling() }
        verify(exactly = 1) { ChatBackend.startPolling() }
    }

    @Test
    fun sdkMinimize_outsideHumanChat_onlyAllowsPolling() {
        every { ChatBackend.isInHumanChat } returns false
        leave(chatActivity(), BoostUIEvents.Event.chatPanelMinimized)
        verify(exactly = 1) { ChatBackend.allowPolling() }
        verify(exactly = 0) { ChatBackend.startPolling() }
    }

    @Test
    fun embeddedViewEvent_isNotTakenForTheResumedChatActivity() {
        val chat = chatActivity()
        ChatActivityHooks.onActivityResumed(chat)
        ChatActivityHooks.publishEmbeddedPanelEvent(BoostUIEvents.Event.chatPanelClosed)
        ChatActivityHooks.onActivityPaused(chat)
        idleMainLooper()
        assertEquals(listOf(BoostUIEvents.Event.chatPanelClosed, BoostUIEvents.Event.chatPanelClosed), published)
    }

    @Test
    fun recreation_publishesNothing() {
        leave(chatActivity(finishing = false))
        assertTrue(published.isEmpty())
        verify(exactly = 0) { ChatBackend.suspendPolling() }
    }

    @Test
    fun finishedBeforeEverResumed_publishesOnDestroy() {
        ChatActivityHooks.onActivityDestroyed(chatActivity())
        assertEquals(listOf(BoostUIEvents.Event.chatPanelClosed), published)
    }

    @Test
    fun launchedChat_isOpenFromLaunchUntilItFinishes() {
        val launcher = mockk<Activity>(relaxed = true)
        val intent = slot<Intent>()
        every { launcher.startActivity(capture(intent)) } just runs

        ChatActivityHooks.launchChat(launcher, null, isDialog = true, startConversationOnLoad = true, launchToken = "avatar-1")
        assertTrue("opening", ChatActivityHooks.isChatOpen("avatar-1"))

        val chat = chatActivity(finishing = false, intent = intent.captured)
        ChatActivityHooks.onActivityCreated(chat, null)
        assertTrue("open", ChatActivityHooks.isChatOpen("avatar-1"))
        assertFalse(ChatActivityHooks.isChatOpen("another"))

        every { chat.isFinishing } returns true
        leave(chat)
        assertFalse("finished", ChatActivityHooks.isChatOpen("avatar-1"))
    }

    @Test
    fun chatLaunches_launchWithoutActivity_expires() {
        val launches = ChatLaunches(launchTimeoutMs = 1_000)
        launches.launched("t", now = 0)
        assertTrue(launches.isOpen("t", now = 999))
        assertFalse(launches.isOpen("t", now = 1_000))
        assertFalse(launches.isOpen("t", now = 0))
    }

    @Test
    fun chatLaunches_finishingActivity_isNotOpen() {
        val launches = ChatLaunches()
        val activity = mockk<Activity> { every { isFinishing } returns true }
        launches.launched("t", now = 0)
        launches.created("t", activity)
        assertFalse(launches.isOpen("t", now = 0))
    }
}
