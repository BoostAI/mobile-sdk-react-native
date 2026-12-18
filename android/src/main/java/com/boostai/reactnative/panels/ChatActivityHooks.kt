package com.boostai.reactnative.panels

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.boostai.reactnative.elements.ElementRenderer
import com.boostai.reactnative.elements.ElementRendererDelegate
import com.facebook.react.ReactApplication
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.ChatBackend.Objects.ChatConfig
import no.boostai.sdk.UI.ChatViewActivity
import no.boostai.sdk.UI.ChatViewFragment
import no.boostai.sdk.UI.Events.BoostUIEvents
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Wires the SDK's own [ChatViewActivity] (opened by `openChatModal` and `BoostAIAvatarView`) into
 * the wrapper, through activity lifecycle callbacks rather than an activity subclass, so the
 * activity keeps whatever manifest declaration (theme) the host app gives it.
 *
 * - **Delegates.** [onActivityCreated] is dispatched from inside `Activity.onCreate`, i.e. during
 *   `ChatViewActivity`'s `super.onCreate`, before it creates its `ChatViewFragment` — or, after a
 *   rotation or other recreation, before it re-wires its delegates into the restored fragment
 *   (delegates are not parcelable). So every instance gets the element renderer
 *   ([ElementRendererDelegate]) and URL handling ([UrlHandlingDelegate]); delegates the host app
 *   set itself are kept.
 * - **startConversationOnLoad.** [chatIntent] carries it as an extra; a fragment lifecycle
 *   callback applies it to the activity's `ChatViewFragment` after its `onCreate` and before its
 *   view is created (where the SDK starts the conversation), also after recreation, and registers
 *   the panel with [PanelStarts].
 * - **Started panels stay started.** The intent extra survives recreation (rotation, other
 *   configuration changes), but a panel already started (or released) by
 *   `startPanelConversation` must not wait again: the activity's saved state records that its
 *   panel no longer waits ([onActivitySaveInstanceState]), and a recreated instance with that
 *   record skips the deferred start. Its restored fragment then keeps the SDK's default
 *   `startConversationOnLoad` and behaves like any other started panel across a recreation: the
 *   SDK replays the conversation, and resumes it with the user token only if this open has not
 *   done so yet (`ChatViewFragment.hasResumedWithUserToken`, saved with the fragment). A panel
 *   that was never started still waits after a recreation. The record is scoped to the process
 *   ([processSession]): after process recreation the user token and the conversation in
 *   `ChatBackend` are gone, so the panel waits for `startPanelConversation` again rather than
 *   starting a conversation without the token.
 * - **Host lifecycle.** While the chat activity covers the React Native activity, the ReactHost is
 *   paused: Fabric stops dispatching mount items and JS timers stop, so a component rendered in
 *   the chat would never appear. While an element renderer is set, the chat activity therefore
 *   resumes the ReactHost with itself as the current activity and pauses it again in its own
 *   `onPause`, before the React Native activity resumes it (also when the renderer is set while
 *   the chat is already open). Without a renderer nothing changes: the app's JS stays paused (and
 *   `AppState` reports `background`) while the chat is open.
 * - **Leaving the chat.** The SDK publishes `chatPanelClosed` / `chatPanelMinimized` only from
 *   its close and minimize buttons; system Back (the only way out with `isDialog: false`)
 *   finishes the activity silently. When a chat activity finishes without either event, this
 *   publishes `chatPanelClosed` and suspends polling, like the SDK's close. A minimize keeps
 *   human-chat polling running, as on iOS (the SDK's `onPause` suspends it; it is allowed again
 *   and restarted in human chat once that pause is done). Close keeps the suspension.
 * - **One chat per avatar.** [launchChat] tags the intent so a launcher (the avatar) can ask
 *   [isChatOpen] and ignore taps while the chat it opened is still open.
 */
internal object ChatActivityHooks : Application.ActivityLifecycleCallbacks, BoostUIEvents.Observer {

    private const val EXTRA_START_CONVERSATION_ON_LOAD = "com.boostai.reactnative.startConversationOnLoad"
    private const val EXTRA_LAUNCH_TOKEN = "com.boostai.reactnative.launchToken"
    private const val STATE_PANEL_STARTED = "com.boostai.reactnative.panelStarted"

    private var installed = false

    /** Identifies this process in saved state, see the class docs (started panels). */
    private val processSession = java.util.UUID.randomUUID().toString()

    /** The chat activity the ReactHost was resumed for, see [resumeHostIfRendering]. */
    private var hostResumedFor: WeakReference<Activity>? = null

    /** The chat activity in the resumed state, if any. */
    private var resumedChat: WeakReference<Activity>? = null

    /** Close/minimize the SDK UI of a chat activity published, until that activity finishes. */
    private val panelEvents = WeakHashMap<Activity, BoostUIEvents.Event>()

    /** Chat activities whose finish was handled (it is seen from onPause and onDestroy). */
    private val finishedChats = WeakHashMap<Activity, Boolean>()

    /** Set while an embedded `BoostAIChatView` publishes close/minimize: not a chat activity's. */
    private var publishingEmbeddedPanelEvent = false

    internal val launches = ChatLaunches()

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Synchronized
    fun install(context: Context) {
        if (installed) return
        val application = context.applicationContext as? Application ?: return
        application.registerActivityLifecycleCallbacks(this)
        // BoostUIEvents keeps a weak reference; this object is never collected
        BoostUIEvents.addObserver(this)
        installed = true
    }

    /**
     * Open the SDK's chat activity from [activity] like [chatIntent], tagged with [launchToken]
     * so that [isChatOpen] can tell whether it is still open.
     */
    fun launchChat(
        activity: Activity,
        customConfig: ChatConfig?,
        isDialog: Boolean,
        startConversationOnLoad: Boolean,
        launchToken: String
    ) {
        val intent = chatIntent(activity, customConfig, isDialog, startConversationOnLoad)
            .putExtra(EXTRA_LAUNCH_TOKEN, launchToken)
        activity.startActivity(intent)
        launches.launched(launchToken, SystemClock.uptimeMillis())
    }

    /**
     * Whether a chat activity is resumed (on screen in front). An embedded chat closed meanwhile
     * leaves polling to it, see [EmbeddedPanelPolling].
     */
    val isChatActivityResumed: Boolean
        get() = resumedChat?.get() != null

    /** Whether the chat launched with [launchToken] is opening or open (not finishing). */
    fun isChatOpen(launchToken: String): Boolean = launches.isOpen(launchToken, SystemClock.uptimeMillis())

    /**
     * Publish an embedded `BoostAIChatView`'s close/minimize. It is not attributed to a chat
     * activity that happens to be resumed (a view command sent from JS while one is open).
     */
    fun publishEmbeddedPanelEvent(event: BoostUIEvents.Event) {
        publishingEmbeddedPanelEvent = true
        try {
            BoostUIEvents.notifyObservers(event)
        } finally {
            publishingEmbeddedPanelEvent = false
        }
    }

    override fun onUIEventReceived(event: BoostUIEvents.Event, detail: Any?) {
        if (event != BoostUIEvents.Event.chatPanelClosed && event != BoostUIEvents.Event.chatPanelMinimized) return
        if (publishingEmbeddedPanelEvent) return
        // The SDK's close/minimize buttons belong to the chat activity on screen. Its close paths
        // publish right before or right after finish(); its pause comes later either way.
        val chat = resumedChat?.get() ?: return
        panelEvents[chat] = event
    }

    /** The intent that opens the SDK's chat activity, as the SDK's avatar builds it, plus our options. */
    fun chatIntent(
        context: Context,
        customConfig: ChatConfig?,
        isDialog: Boolean,
        startConversationOnLoad: Boolean
    ): Intent = Intent(context, ChatViewActivity::class.java).apply {
        putExtra(ChatViewActivity.IS_DIALOG, isDialog)
        // Without an explicit config the activity uses the live global custom config
        customConfig?.let { putExtra(ChatViewActivity.CUSTOM_CONFIG, it) }
        putExtra(EXTRA_START_CONVERSATION_ON_LOAD, startConversationOnLoad)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        val chat = activity as? ChatViewActivity ?: return
        if (chat.chatViewFragmentDelegate == null) {
            chat.chatViewFragmentDelegate = ElementRendererDelegate {
                chat.supportFragmentManager.fragments.firstNotNullOfOrNull { it as? ChatViewFragment }
            }
        }
        if (chat.chatResponseViewURLHandlingDelegate == null) {
            chat.chatResponseViewURLHandlingDelegate = UrlHandlingDelegate
        }
        val panelStarted = savedInstanceState?.getString(STATE_PANEL_STARTED) == processSession
        if (defersStart(chat) && !panelStarted) {
            chat.supportFragmentManager.registerFragmentLifecycleCallbacks(deferredStart, false)
        }
        chat.intent.getStringExtra(EXTRA_LAUNCH_TOKEN)?.let { launches.created(it, chat) }
    }

    private fun defersStart(chat: ChatViewActivity): Boolean =
        !chat.intent.getBooleanExtra(EXTRA_START_CONVERSATION_ON_LOAD, true)

    /** Applies `startConversationOnLoad: false` to a chat activity's panel, see the class docs. */
    private val deferredStart = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentCreated(fm: FragmentManager, f: Fragment, savedInstanceState: Bundle?) {
            val panel = f as? ChatViewFragment ?: return
            panel.startConversationOnLoad = false
            PanelStarts.register(panel)
        }

        override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) {
            // After the SDK's onViewCreated, which may have replayed (and unblocked) the panel
            (f as? ChatViewFragment)?.let { PanelStarts.blockIfWaiting(it) }
        }

        override fun onFragmentDestroyed(fm: FragmentManager, f: Fragment) {
            (f as? ChatViewFragment)?.let { PanelStarts.unregister(it) }
        }
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity !is ChatViewActivity) return
        resumedChat = WeakReference(activity)
        resumeHostIfRendering()
    }

    override fun onActivityPaused(activity: Activity) {
        if (activity !is ChatViewActivity) return
        if (resumedChat?.get() === activity) resumedChat = null
        if (activity.isFinishing) onChatFinishing(activity)
        if (hostResumedFor?.get() !== activity) return
        hostResumedFor = null
        (activity.applicationContext as? ReactApplication)?.reactHost?.onHostPause(activity)
    }

    /** Once per chat activity, when it finishes; see the class docs (leaving the chat). */
    private fun onChatFinishing(chat: Activity) {
        if (finishedChats.put(chat, true) != null) return
        chat.intent.getStringExtra(EXTRA_LAUNCH_TOKEN)?.let { launches.finished(it) }
        when (panelEvents.remove(chat)) {
            BoostUIEvents.Event.chatPanelClosed -> {} // the SDK's close also suspended polling
            BoostUIEvents.Event.chatPanelMinimized -> {
                // Posted: called from Activity.onPause, before the chat fragment's onPause
                // suspends polling
                mainHandler.post {
                    ChatBackend.allowPolling()
                    if (ChatBackend.isInHumanChat) ChatBackend.startPolling()
                }
            }
            else -> {
                ChatBackend.suspendPolling()
                BoostUIEvents.notifyObservers(BoostUIEvents.Event.chatPanelClosed)
            }
        }
    }

    /**
     * Resume the ReactHost for the resumed chat activity if an element renderer is set. Called on
     * resume and when JS sets a renderer while the chat is already open.
     */
    fun resumeHostIfRendering() {
        val activity = resumedChat?.get() ?: return
        if (ElementRenderer.config == null || hostResumedFor?.get() === activity) return
        val reactHost = (activity.applicationContext as? ReactApplication)?.reactHost ?: return
        reactHost.onHostResume(activity)
        hostResumedFor = WeakReference(activity)
    }

    override fun onActivityStarted(activity: Activity) {}

    override fun onActivityStopped(activity: Activity) {}

    /**
     * Record that a chat activity opened with `startConversationOnLoad: false` has a panel and
     * none of its panels waits any more (started or released by [PanelStarts.start], or already
     * restored as started), so its recreation does not make it wait again. See the class docs.
     */
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {
        val chat = activity as? ChatViewActivity ?: return
        if (!defersStart(chat)) return
        val panels = chat.supportFragmentManager.fragments.filterIsInstance<ChatViewFragment>()
        if (panels.isNotEmpty() && panels.none { PanelStarts.isWaiting(it) }) {
            outState.putString(STATE_PANEL_STARTED, processSession)
        }
    }

    override fun onActivityDestroyed(activity: Activity) {
        // A chat finished before it was ever resumed (no onPause)
        if (activity is ChatViewActivity && activity.isFinishing) onChatFinishing(activity)
    }
}

/**
 * Chat activities opened through [ChatActivityHooks.launchChat], by launch token: launched (the
 * activity is not created yet), then created, until the activity finishes. A launch whose
 * activity never appears stops counting after [launchTimeoutMs]. Main thread only.
 */
internal class ChatLaunches(private val launchTimeoutMs: Long = 10_000) {

    private class Launch(val launchedAt: Long, var activity: WeakReference<Activity>? = null)

    private val launches = HashMap<String, Launch>()

    fun launched(token: String, now: Long) {
        launches[token] = Launch(now)
    }

    /** Also after a recreation (rotation): the new instance carries the same intent. */
    fun created(token: String, activity: Activity) {
        launches[token]?.activity = WeakReference(activity)
    }

    fun finished(token: String) {
        launches.remove(token)
    }

    fun isOpen(token: String, now: Long): Boolean {
        val launch = launches[token] ?: return false
        val activity = launch.activity
        if (activity == null) {
            if (now - launch.launchedAt < launchTimeoutMs) return true
            launches.remove(token)
            return false
        }
        // A collected instance without a finish was recreated (rotation); the new one re-attaches
        return activity.get()?.let { !it.isFinishing } ?: false
    }
}
