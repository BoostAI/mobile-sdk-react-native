package com.boostai.reactnative

import android.os.Bundle
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.annotation.ColorInt
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import com.boostai.reactnative.elements.ElementRendererDelegate
import com.boostai.reactnative.panels.ChatActivityHooks
import com.boostai.reactnative.panels.EmbeddedPanelPolling
import com.boostai.reactnative.panels.PanelStarts
import com.boostai.reactnative.panels.SettingsMenuState
import com.boostai.reactnative.panels.UrlHandlingDelegate
import com.facebook.react.uimanager.ThemedReactContext
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.ChatBackend.Objects.ChatConfig
import no.boostai.sdk.ChatBackend.Objects.ChatPanelDefaults
import no.boostai.sdk.ChatBackend.Objects.Response.SourceType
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
            (fragment as? RNChatViewFragment)?.let {
                it.isDialog = value
                it.refreshHeader()
            }
        }

    /** Show the chat header (title, filter picker, menu, dialog buttons); default true. */
    var showHeader: Boolean = true
        set(value) {
            field = value
            (fragment as? RNChatViewFragment)?.showHeader = value
        }

    /**
     * Start (or resume) the conversation when the chat appears (default true); false → the panel
     * waits for `BoostAI.startPanelConversation`. Read when the chat fragment is created.
     */
    var startConversationOnLoad: Boolean = true

    private val chatFragment: ChatViewFragment?
        get() = fragment as? ChatViewFragment

    init {
        liveViews.add(this)
    }

    override fun createFragment(): Fragment = RNChatViewFragment().also {
        it.isDialog = isDialog
        it.showHeader = showHeader
        it.startConversationOnLoad = startConversationOnLoad
        it.host = this
    }

    override fun onFragmentRemoved(removed: Fragment) {
        (removed as? RNChatViewFragment)?.host = null
        // The removed fragment's onPause suspended polling globally; hand it back to a chat that
        // is still on screen
        EmbeddedPanelPolling.onRemoved(anotherChatResumed())
    }

    /** Whether another wrapper chat panel is resumed, see [EmbeddedPanelPolling]. */
    private fun anotherChatResumed(): Boolean = EmbeddedPanelPolling.anotherChatResumed(
        liveViews.filter { it !== this }.map { it.chatFragment },
        ChatActivityHooks.isChatActivityResumed
    )

    // ==================== Commands ====================

    /**
     * Close the embedded chat: remove the chat fragment from this view (the host activity keeps
     * running) and publish [event] (`chatPanelClosed`, or `chatPanelMinimized` from the header's
     * minimize button). Close suspends human-chat polling unless another chat panel is still on
     * screen; minimize keeps it running, so agent messages keep arriving (same as iOS, see
     * [EmbeddedPanelPolling]). The view stays mounted but empty; unmount it (or mount a new one)
     * to show the chat again.
     */
    fun close(event: BoostUIEvents.Event = BoostUIEvents.Event.chatPanelClosed) {
        if (fragment == null) return
        removeFragment()
        EmbeddedPanelPolling.onClosed(
            minimized = event == BoostUIEvents.Event.chatPanelMinimized,
            anotherChatResumed = anotherChatResumed()
        )
        ChatActivityHooks.publishEmbeddedPanelEvent(event)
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
        /** Mounted chat views, so a removed or closed chat can leave polling to a visible one. */
        val liveViews: MutableSet<BoostAIChatView> =
            Collections.newSetFromMap(WeakHashMap<BoostAIChatView, Boolean>())
    }
}

/**
 * [ChatViewFragment] as embedded in a React Native view.
 *
 * - **Header.** The SDK builds its header (title, filter picker, menu, minimize, close) as an
 *   options menu for the host activity's action bar, which a React Native activity does not have.
 *   The fragment therefore gets its own [Toolbar] above the chat, styled like `ChatViewActivity`'s,
 *   and the SDK's own [onCreateOptionsMenu] / [onOptionsItemSelected] fill it and handle its
 *   items — filter picker and menu behave exactly as in the SDK's activity. Calls from the host
 *   activity's options menu are ignored. Close and minimize are handled here, since the SDK's
 *   versions finish the activity (the whole React Native app): both close the embedded view.
 * - [closeChat] (reached from the SDK's own UI, e.g. the feedback sheet's back button in dialog
 *   mode) likewise closes the embedded view instead of finishing the host activity.
 * - Its [delegate] renders elements with the JS element renderer (`BoostAI.setElementRenderer`),
 *   and its URL handling delegate applies `BoostAI.setUrlHandling`.
 * - With [startConversationOnLoad] false the panel waits for `BoostAI.startPanelConversation`,
 *   with its input blocked.
 * - [showMenu] does not stack a second settings menu, and [hideMenu] publishes `menuClosed` only
 *   for an open menu ([SettingsMenuState]), as on iOS.
 * - A copy re-created by FragmentManager from saved state (activity or process recreation) has no
 *   [host]: React Native rebuilds its views and a fresh fragment from JS, so the restored copy is
 *   given no view and removed immediately. Otherwise it would run a hidden second chat (starting a
 *   conversation, observing the backend) in the background.
 */
class RNChatViewFragment : ChatViewFragment() {

    /** The view hosting this fragment; null for a fragment restored by FragmentManager. */
    internal var host: BoostAIChatView? = null

    /** Whether the header toolbar is shown. */
    var showHeader: Boolean = true
        set(value) {
            field = value
            header?.visibility = if (value) View.VISIBLE else View.GONE
        }

    private var header: Toolbar? = null

    /** Set while the SDK fills [header]'s menu, see [onCreateOptionsMenu]. */
    private var fillingHeader = false

    private val settingsMenu = SettingsMenuState()

    /** Filter changes made in another panel change the filter shown here too. */
    private val filterObserver = object : BoostUIEvents.Observer {
        override fun onUIEventReceived(event: BoostUIEvents.Event, detail: Any?) {
            if (event == BoostUIEvents.Event.filterValuesChanged) refreshHeader()
        }
    }

    init {
        // Custom element rendering (BoostAI.setElementRenderer); returns null — SDK rendering —
        // for every element while no renderer is set
        delegate = ElementRendererDelegate { this }
        chatResponseViewURLHandlingDelegate = UrlHandlingDelegate
    }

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
    ): View? {
        if (host == null) return null
        val chat = super.onCreateView(inflater, container, savedInstanceState) ?: return null
        val context = requireContext()
        val toolbar = Toolbar(ContextThemeWrapper(context, no.boostai.sdk.R.style.App_ToolbarStyle)).apply {
            minimumHeight = actionBarHeight(context)
            visibility = if (showHeader) View.VISIBLE else View.GONE
            setOnMenuItemClickListener { onOptionsItemSelected(it) }
        }
        // Pad the toolbar, not the chat, by the status bar where it overlaps this view (the insets
        // arrive clipped to the view's bounds, see FragmentHostLayout), as ChatViewActivity does
        val toolbarPaddingTop = toolbar.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(toolbar) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()).top
            v.updatePadding(top = toolbarPaddingTop + top)
            insets
        }
        header = toolbar
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(toolbar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(chat, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (!startConversationOnLoad) PanelStarts.register(this)
        super.onViewCreated(view, savedInstanceState)
        // Input stays blocked until startPanelConversation (see PanelStarts)
        PanelStarts.blockIfWaiting(this)
        BoostUIEvents.addObserver(filterObserver)
        refreshHeader()
    }

    override fun onResume() {
        super.onResume()
        refreshHeader()
    }

    override fun onDestroyView() {
        BoostUIEvents.removeObserver(filterObserver)
        PanelStarts.unregister(this)
        header = null
        super.onDestroyView()
    }

    override fun onConfigReceived(backend: ChatBackend, config: ChatConfig) {
        if (view == null) return
        super.onConfigReceived(backend, config)
        refreshHeader()
    }

    override fun onFailure(backend: ChatBackend, error: Exception) {
        if (view == null) return
        super.onFailure(backend, error)
    }

    /** Rebuild the header: menu items from the SDK (title, filter, buttons) and colours. */
    internal fun refreshHeader() {
        val toolbar = header ?: return
        if (view == null) return
        fillingHeader = true
        try {
            // The activity's inflater: AppCompat's understands app:showAsAction, so the SDK's
            // items stay in the bar instead of an overflow menu
            onCreateOptionsMenu(toolbar.menu, requireActivity().menuInflater)
        } finally {
            fillingHeader = false
        }
        styleHeader(toolbar)
    }

    /** Colours and title as ChatViewActivity.updateStyling resolves them. */
    private fun styleHeader(toolbar: Toolbar) {
        val context = toolbar.context
        val config = ChatBackend.config
        val custom = customConfig
        val global = ChatBackend.customConfig
        @ColorInt val primaryColor = custom?.chatPanel?.styling?.primaryColor
            ?: global?.chatPanel?.styling?.primaryColor
            ?: config?.chatPanel?.styling?.primaryColor
            ?: ContextCompat.getColor(context, no.boostai.sdk.R.color.primaryColor)
        @ColorInt val contrastColor = custom?.chatPanel?.styling?.contrastColor
            ?: global?.chatPanel?.styling?.contrastColor
            ?: config?.chatPanel?.styling?.contrastColor
            ?: ContextCompat.getColor(context, no.boostai.sdk.R.color.contrastColor)
        val language = ChatBackend.languageCode
        val title = custom?.chatPanel?.header?.title
            ?: global?.chatPanel?.header?.title
            ?: custom?.messages?.get(language)?.headerText
            ?: global?.messages?.get(language)?.headerText
            ?: config?.messages?.get(language)?.headerText
        toolbar.setBackgroundColor(primaryColor)
        toolbar.setTitleTextColor(contrastColor)
        toolbar.title = title
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        // Only for the header; the host activity's options menu stays untouched
        if (fillingHeader) super.onCreateOptionsMenu(menu, inflater)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val host = host
        return when (item.itemId) {
            no.boostai.sdk.R.id.action_minimize -> {
                host?.post { host.close(BoostUIEvents.Event.chatPanelMinimized) }
                true
            }
            no.boostai.sdk.R.id.action_close -> {
                closeWithFeedback()
                true
            }
            // Opening the filter picker / toggling the settings sheet: the SDK's own handling. No
            // header rebuild here, it would dismiss the picker's popup while it opens
            no.boostai.sdk.R.id.action_filter, no.boostai.sdk.R.id.action_settings ->
                super.onOptionsItemSelected(item)
            // A filter option: the SDK applies it; the header then shows the new filter
            else -> super.onOptionsItemSelected(item).also { refreshHeader() }
        }
    }

    /**
     * The SDK's close button logic (`closeChatWithFeedback`) without its `activity.finish()`: ask
     * for conversation feedback first when the config requests it and the user wrote something,
     * close on the second tap or when no feedback is requested.
     */
    private fun closeWithFeedback() {
        val feedbackShowing = childFragmentManager.findFragmentByTag(feedbackFragmentId) != null
        val requestFeedback = customConfig?.chatPanel?.settings?.requestFeedback
            ?: ChatBackend.customConfig?.chatPanel?.settings?.requestFeedback
            ?: ChatBackend.config?.chatPanel?.settings?.requestFeedback
            ?: ChatPanelDefaults.Settings.requestFeedback
        val hasClientMessages = ChatBackend.messages.any { message ->
            val source = message.response?.source ?: message.responses?.firstOrNull()?.source ?: SourceType.BOT
            source == SourceType.CLIENT
        }
        if (!feedbackShowing && requestFeedback && hasClientMessages) showFeedback() else closeChat()
    }

    override fun closeChat() {
        val host = host ?: return
        host.post { host.close() }
    }

    /** Opens the settings menu unless it is open already, see [SettingsMenuState]. */
    override fun showMenu() = settingsMenu.show { super.showMenu() }

    /** Closes the settings menu (publishing `menuClosed`) only while it is open. */
    override fun hideMenu() = settingsMenu.hide { super.hideMenu() }

    private fun actionBarHeight(context: android.content.Context): Int {
        val value = TypedValue()
        return if (context.theme.resolveAttribute(androidx.appcompat.R.attr.actionBarSize, value, true)) {
            TypedValue.complexToDimensionPixelSize(value.data, context.resources.displayMetrics)
        } else {
            (56 * context.resources.displayMetrics.density).toInt()
        }
    }
}
