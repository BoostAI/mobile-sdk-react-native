package com.boostai.reactnative.panels

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.boostai.reactnative.elements.ElementRenderer
import com.boostai.reactnative.elements.ElementRendererDelegate
import com.facebook.react.ReactApplication
import no.boostai.sdk.ChatBackend.Objects.ChatConfig
import no.boostai.sdk.UI.ChatViewActivity
import no.boostai.sdk.UI.ChatViewFragment
import java.lang.ref.WeakReference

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
 * - **Host lifecycle.** While the chat activity covers the React Native activity, the ReactHost is
 *   paused: Fabric stops dispatching mount items and JS timers stop, so a component rendered in
 *   the chat would never appear. While an element renderer is set, the chat activity therefore
 *   resumes the ReactHost with itself as the current activity and pauses it again in its own
 *   `onPause`, before the React Native activity resumes it (also when the renderer is set while
 *   the chat is already open). Without a renderer nothing changes: the app's JS stays paused (and
 *   `AppState` reports `background`) while the chat is open.
 */
internal object ChatActivityHooks : Application.ActivityLifecycleCallbacks {

    private const val EXTRA_START_CONVERSATION_ON_LOAD = "com.boostai.reactnative.startConversationOnLoad"

    private var installed = false

    /** The chat activity the ReactHost was resumed for, see [resumeHostIfRendering]. */
    private var hostResumedFor: WeakReference<Activity>? = null

    /** The chat activity in the resumed state, if any. */
    private var resumedChat: WeakReference<Activity>? = null

    @Synchronized
    fun install(context: Context) {
        if (installed) return
        val application = context.applicationContext as? Application ?: return
        application.registerActivityLifecycleCallbacks(this)
        installed = true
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
        if (!chat.intent.getBooleanExtra(EXTRA_START_CONVERSATION_ON_LOAD, true)) {
            chat.supportFragmentManager.registerFragmentLifecycleCallbacks(deferredStart, false)
        }
    }

    /** Applies `startConversationOnLoad: false` to a chat activity's panel, see the class docs. */
    private val deferredStart = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentCreated(fm: FragmentManager, f: Fragment, savedInstanceState: Bundle?) {
            val panel = f as? ChatViewFragment ?: return
            panel.startConversationOnLoad = false
            PanelStarts.register(panel)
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
        if (resumedChat?.get() === activity) resumedChat = null
        if (hostResumedFor?.get() !== activity) return
        hostResumedFor = null
        (activity.applicationContext as? ReactApplication)?.reactHost?.onHostPause(activity)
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

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

    override fun onActivityDestroyed(activity: Activity) {}
}
