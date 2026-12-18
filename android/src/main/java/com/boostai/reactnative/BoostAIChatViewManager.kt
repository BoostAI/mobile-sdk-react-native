package com.boostai.reactnative

import com.facebook.react.bridge.ReadableArray
import com.facebook.react.uimanager.ThemedReactContext
import com.facebook.react.uimanager.ViewGroupManager
import com.facebook.react.uimanager.annotations.ReactProp

/**
 * ViewManager for `<BoostAIChatView>`.
 *
 * The manager is a singleton shared by every mounted chat view, so it holds no per-view state:
 * each [BoostAIChatView] owns its fragment, and commands act on the view they are dispatched to.
 * UI events (`BoostAI:onUIEvent`) are forwarded by [BoostAIModule], not per view.
 */
class BoostAIChatViewManager : ViewGroupManager<BoostAIChatView>() {

    companion object {
        const val REACT_CLASS = "BoostAIChatView"
        private const val COMMAND_CLOSE = "close"
        private const val COMMAND_SHOW_SETTINGS = "showSettings"
        private const val COMMAND_HIDE_SETTINGS = "hideSettings"
        private const val COMMAND_SHOW_FEEDBACK = "showFeedback"
        private const val COMMAND_HIDE_FEEDBACK = "hideFeedback"
    }

    override fun getName(): String = REACT_CLASS

    override fun createViewInstance(reactContext: ThemedReactContext): BoostAIChatView =
        BoostAIChatView(reactContext)

    @ReactProp(name = "isDialog")
    fun setIsDialog(view: BoostAIChatView, isDialog: Boolean) {
        view.isDialog = isDialog
    }

    @ReactProp(name = "showHeader", defaultBoolean = true)
    fun setShowHeader(view: BoostAIChatView, showHeader: Boolean) {
        view.showHeader = showHeader
    }

    @ReactProp(name = "startConversationOnLoad", defaultBoolean = true)
    fun setStartConversationOnLoad(view: BoostAIChatView, startConversationOnLoad: Boolean) {
        view.startConversationOnLoad = startConversationOnLoad
    }

    override fun getCommandsMap(): Map<String, Int> = mapOf(
        COMMAND_CLOSE to 1,
        COMMAND_SHOW_SETTINGS to 2,
        COMMAND_HIDE_SETTINGS to 3,
        COMMAND_SHOW_FEEDBACK to 4,
        COMMAND_HIDE_FEEDBACK to 5
    )

    override fun receiveCommand(root: BoostAIChatView, commandId: String, args: ReadableArray?) {
        when (commandId) {
            COMMAND_CLOSE, "1" -> root.close()
            COMMAND_SHOW_SETTINGS, "2" -> root.showSettings()
            COMMAND_HIDE_SETTINGS, "3" -> root.hideSettings()
            COMMAND_SHOW_FEEDBACK, "4" -> root.showFeedback()
            COMMAND_HIDE_FEEDBACK, "5" -> root.hideFeedback()
        }
    }

    override fun onDropViewInstance(view: BoostAIChatView) {
        super.onDropViewInstance(view)
        view.dispose()
    }

    // The hosted fragment's view is attached natively, not through React children.
    override fun needsCustomLayoutForChildren(): Boolean = true
}
