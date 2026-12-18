package com.boostai.reactnative.panels

/**
 * Whether an embedded chat's settings menu is open, so that opening and closing it happen only
 * when they change something.
 *
 * The SDK's `ChatViewFragment.showMenu` adds a settings sheet unconditionally (a second call stacks
 * a second sheet) and its `hideMenu` publishes `menuClosed` even when no menu is open (the
 * `hideSettings` command, the feedback sheet's Back). iOS publishes `menuClosed` only for an open
 * menu and does not stack a second one.
 *
 * Every open and close of the menu — the header's menu button (the SDK's toggle), the sheet's own
 * Back, the commands, deleting the conversation — goes through `showMenu` / `hideMenu`, which
 * the embedded chat fragment routes through [show] / [hide]. The menu counts as closed from the
 * moment [hide] runs, while the SDK's sheet still fades out.
 */
internal class SettingsMenuState {

    var isOpen = false
        private set

    /** Run [open] (the SDK's `showMenu`) unless the menu is already open. */
    fun show(open: () -> Unit) {
        if (isOpen) return
        isOpen = true
        open()
    }

    /** Run [close] (the SDK's `hideMenu`) only while the menu is open. */
    fun hide(close: () -> Unit) {
        if (!isOpen) return
        isOpen = false
        close()
    }
}
