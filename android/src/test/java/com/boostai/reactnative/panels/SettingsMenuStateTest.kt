// Plain JVM.
//
// Contract (SettingsMenuState, behind RNChatViewFragment.showMenu / hideMenu): the SDK's showMenu runs only
// when the menu is closed (no second, stacked sheet), its hideMenu — which publishes menuClosed — only when the
// menu is open; the menu counts as closed as soon as it is hidden, so it can be reopened right away.
package com.boostai.reactnative.panels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsMenuStateTest {

    private val menu = SettingsMenuState()
    private var shown = 0
    private var hidden = 0

    private fun show() = menu.show { shown++ }
    private fun hide() = menu.hide { hidden++ }

    @Test
    fun hide_withNoMenuOpen_doesNothing() {
        hide()
        assertEquals(0, hidden)
        assertFalse(menu.isOpen)
    }

    @Test
    fun show_twice_opensOneMenu() {
        show()
        show()
        assertEquals(1, shown)
        assertTrue(menu.isOpen)
    }

    @Test
    fun hide_afterShow_closesOnce() {
        show()
        hide()
        hide()
        assertEquals(1, hidden)
        assertFalse(menu.isOpen)
    }

    @Test
    fun show_afterHide_opensAgain() {
        show()
        hide()
        show()
        assertEquals(2, shown)
        assertTrue(menu.isOpen)
    }
}
