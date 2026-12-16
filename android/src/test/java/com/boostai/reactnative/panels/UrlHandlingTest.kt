// Plain JVM (android.util.Log stubbed, see testutil/BridgeFixtures.kt). Covers BoostAI.setUrlHandling:
// UrlHandlingConfig.fromMap (the object JS passes, as ReadableMap.toHashMap() delivers it), pattern
// matching, and UrlHandling.shouldOpen, which the SDK asks before opening a link in any panel.
//
// Contract (src/types/Commands.ts UrlHandlingConfig):
//   - interceptPatterns are JS regex sources matched anywhere in the full URL (RegExp.test semantics);
//   - a matching URL is not opened and is reported once to the listener (→ BoostAI:onUrlIntercepted);
//   - no config / null / no patterns → every URL opens, nothing is reported;
//   - an invalid pattern is skipped with a warning, the others still apply;
//   - only the module that installed the listener can remove it (JS reload).
package com.boostai.reactnative.panels

import com.boostai.reactnative.testutil.stubAndroidLog
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UrlHandlingTest {

    private lateinit var logs: MutableList<String>
    private val intercepted = mutableListOf<String>()
    private val owner = Any()

    @Before
    fun setUp() {
        logs = stubAndroidLog()
        UrlHandling.setInterceptedListener(owner) { intercepted += it }
    }

    @After
    fun tearDown() {
        UrlHandling.config = null
        UrlHandling.removeInterceptedListener(owner)
        unmockkAll()
    }

    private fun config(vararg patterns: String) =
        UrlHandlingConfig.fromMap(mapOf("interceptPatterns" to patterns.toList()))

    @Test
    fun fromMap_defaults_andOpenInSystemBrowser() {
        assertEquals(UrlHandlingConfig(), UrlHandlingConfig.fromMap(emptyMap()))
        val withNulls = UrlHandlingConfig.fromMap(mapOf("openInSystemBrowser" to null, "interceptPatterns" to null))
        assertFalse(withNulls.openInSystemBrowser)
        assertTrue(withNulls.interceptPatterns.isEmpty())
        assertTrue(UrlHandlingConfig.fromMap(mapOf("openInSystemBrowser" to true)).openInSystemBrowser)
    }

    @Test
    fun patterns_matchAnywhereInTheUrl_likeJsRegExpTest() {
        val config = config("^myapp://", "example\\.com/account", "\\/orders\\/\\d+$")
        assertTrue(config.intercepts("myapp://open/profile"))
        assertTrue(config.intercepts("https://www.example.com/account/settings"))
        assertTrue(config.intercepts("https://shop.no/orders/42"))
        assertFalse(config.intercepts("https://vg.no/"))
        assertFalse(config.intercepts("https://example.org/account"))
        assertFalse(config.intercepts("https://shop.no/orders/42/items"))
    }

    @Test
    fun invalidPattern_isSkippedWithAWarning_othersApply() {
        val config = config("([unclosed", "vg\\.no")
        assertEquals(1, config.interceptPatterns.size)
        assertTrue(config.intercepts("https://vg.no/"))
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("([unclosed"))
    }

    @Test
    fun shouldOpen_interceptedUrlIsReportedAndNotOpened() {
        UrlHandling.config = config("vg\\.no")
        assertFalse(UrlHandling.shouldOpen("https://vg.no/nyheter"))
        assertTrue(UrlHandling.shouldOpen("https://boost.ai/"))
        assertEquals(listOf("https://vg.no/nyheter"), intercepted)
    }

    @Test
    fun shouldOpen_withoutConfigOrPatterns_opensEverything() {
        assertTrue(UrlHandling.shouldOpen("https://vg.no/"))
        UrlHandling.config = UrlHandlingConfig.fromMap(mapOf("openInSystemBrowser" to true))
        assertTrue(UrlHandling.shouldOpen("https://vg.no/"))
        UrlHandling.config = null
        assertTrue(UrlHandling.shouldOpen("myapp://x"))
        assertTrue(intercepted.isEmpty())
    }

    @Test
    fun listener_isOnlyRemovedByItsOwner() {
        UrlHandling.config = config("vg\\.no")
        UrlHandling.removeInterceptedListener(Any())
        assertFalse(UrlHandling.shouldOpen("https://vg.no/"))
        assertEquals(1, intercepted.size)

        UrlHandling.removeInterceptedListener(owner)
        // Still not opened, just no longer reported
        assertFalse(UrlHandling.shouldOpen("https://vg.no/"))
        assertEquals(1, intercepted.size)
    }
}
