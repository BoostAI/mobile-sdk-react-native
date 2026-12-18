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
//   - isChatActivityResumed is true from the chat activity's resume to its pause (an embedded close then
//     leaves polling to it, see EmbeddedPanelPollingTest);
//   - recreation (rotation) publishes nothing;
//   - a chat launched with a token counts as open from the launch until it finishes (avatar
//     double-tap guard); a launch whose activity never appears stops counting after the timeout;
//   - startConversationOnLoad:false — the chat activity's panel waits for startPanelConversation
//     (registered, input blocked), also after a recreation while it was never started; once started
//     (or released) by startPanelConversation it stays started across recreations in the same
//     process (no deferred start, not registered or blocked again); after process recreation it
//     waits again (the user token is gone).
package com.boostai.reactnative.panels

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.widget.EditText
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.ChatBackend.Objects.Response.APIMessage
import no.boostai.sdk.UI.ChatViewActivity
import no.boostai.sdk.UI.ChatViewFragment
import no.boostai.sdk.UI.Events.BoostUIEvents
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
        panels.forEach { PanelStarts.unregister(it) }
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
    fun chatActivityResumed_whileResumedOnly() {
        val chat = chatActivity()
        ChatActivityHooks.onActivityResumed(chat)
        assertTrue(ChatActivityHooks.isChatActivityResumed)
        ChatActivityHooks.onActivityPaused(chat)
        assertFalse(ChatActivityHooks.isChatActivityResumed)
        ChatActivityHooks.onActivityDestroyed(chat)
        idleMainLooper()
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

    // ---------- startConversationOnLoad: false across recreation ----------

    private val panels = mutableListOf<ChatViewFragment>()

    private fun deferredIntent() = ChatActivityHooks.chatIntent(
        RuntimeEnvironment.getApplication(), null, isDialog = true, startConversationOnLoad = false
    )

    /** A chat activity instance and its panel, created the way Android does (callbacks, then fragment). */
    private class ChatInstance(val activity: ChatViewActivity, val panel: ChatViewFragment, val input: EditText) {
        val callbacks = mutableListOf<FragmentManager.FragmentLifecycleCallbacks>()
    }

    private fun createChat(intent: Intent, savedInstanceState: Bundle?): ChatInstance {
        val input = mockk<EditText>(relaxed = true)
        val panel = mockk<ChatViewFragment>(relaxed = true) {
            every { isAdded } returns true
            every { isResumed } returns true
            every { view } returns mockk(relaxed = true)
            every { editText } returns input
        }
        panels += panel
        val fm = mockk<FragmentManager>(relaxed = true)
        every { fm.fragments } returns listOf<Fragment>(panel)
        val activity = chatActivity(finishing = false, intent = intent)
        every { activity.supportFragmentManager } returns fm
        val chat = ChatInstance(activity, panel, input)
        every { fm.registerFragmentLifecycleCallbacks(capture(chat.callbacks), any()) } just runs

        ChatActivityHooks.onActivityCreated(activity, savedInstanceState)
        // The fragment (new or restored) is created, then its view
        chat.callbacks.forEach { it.onFragmentCreated(fm, panel, savedInstanceState) }
        chat.callbacks.forEach { it.onFragmentViewCreated(fm, panel, mockk(relaxed = true), savedInstanceState) }
        return chat
    }

    /** Rotation: the old instance saves its state, then the new one is created from it. */
    private fun recreate(chat: ChatInstance): Pair<ChatInstance, Bundle> {
        val state = Bundle()
        ChatActivityHooks.onActivitySaveInstanceState(chat.activity, state)
        chat.callbacks.forEach { it.onFragmentDestroyed(mockk(relaxed = true), chat.panel) }
        return createChat(chat.activity.intent, state) to state
    }

    @Test
    fun deferredPanel_waitsAndIsBlocked() {
        val chat = createChat(deferredIntent(), null)
        assertEquals(1, chat.callbacks.size)
        verify { chat.panel.startConversationOnLoad = false }
        assertTrue(PanelStarts.isWaiting(chat.panel))
        verify { chat.panel.setIsBlocked(true) }
        verify { chat.input.isEnabled = false }
    }

    @Test
    fun startedPanel_staysStartedAcrossRecreations() {
        val first = createChat(deferredIntent(), null)
        assertTrue(PanelStarts.start("token", null))
        verify { first.panel.start("token", null) }

        val (second, _) = recreate(first)
        // No deferred start: the restored fragment keeps the SDK's startConversationOnLoad (true),
        // so the SDK replays (and, once per open, resumes) the conversation itself
        assertTrue(second.callbacks.isEmpty())
        verify(exactly = 0) { second.panel.startConversationOnLoad = any() }
        assertFalse(PanelStarts.isWaiting(second.panel))
        verify(exactly = 0) { second.panel.setIsBlocked(any()) }
        verify(exactly = 0) { second.input.isEnabled = false }
        PanelStarts.blockIfWaiting(second.panel)
        PanelStarts.onMessageReceived(ChatBackend, APIMessage())
        idleMainLooper()
        verify(exactly = 0) { second.panel.setIsBlocked(any()) }
        assertFalse("nothing waits", PanelStarts.start("token", null))

        // A second rotation keeps it started
        val (third, _) = recreate(second)
        assertTrue(third.callbacks.isEmpty())
        assertFalse(PanelStarts.isWaiting(third.panel))
    }

    @Test
    fun neverStartedPanel_stillWaitsAfterRecreation() {
        val first = createChat(deferredIntent(), null)
        val (second, state) = recreate(first)
        assertNull(state.getString("com.boostai.reactnative.panelStarted"))
        assertEquals(1, second.callbacks.size)
        verify { second.panel.startConversationOnLoad = false }
        assertTrue(PanelStarts.isWaiting(second.panel))
        assertFalse(PanelStarts.isWaiting(first.panel))
        verify { second.panel.setIsBlocked(true) }
        verify { second.input.isEnabled = false }

        // And startPanelConversation still starts it
        assertTrue(PanelStarts.start("token", null))
        verify { second.panel.start("token", null) }
        verify { second.input.isEnabled = true }
    }

    @Test
    fun startedPanel_waitsAgainAfterProcessRecreation() {
        val first = createChat(deferredIntent(), null)
        PanelStarts.start("token", null)
        val state = Bundle()
        ChatActivityHooks.onActivitySaveInstanceState(first.activity, state)
        // Saved by another process: the user token and the conversation are gone
        state.putString("com.boostai.reactnative.panelStarted", "another-process")
        first.callbacks.forEach { it.onFragmentDestroyed(mockk(relaxed = true), first.panel) }

        val restored = createChat(first.activity.intent, state)
        assertEquals(1, restored.callbacks.size)
        assertTrue(PanelStarts.isWaiting(restored.panel))
        verify { restored.panel.setIsBlocked(true) }
    }

    @Test
    fun panelOpenedWithStartConversationOnLoad_isNeitherDeferredNorRecorded() {
        val chat = createChat(ChatActivityHooks.chatIntent(RuntimeEnvironment.getApplication(), null, isDialog = true, startConversationOnLoad = true), null)
        assertTrue(chat.callbacks.isEmpty())
        val state = Bundle()
        ChatActivityHooks.onActivitySaveInstanceState(chat.activity, state)
        assertTrue(state.isEmpty)
    }
}
