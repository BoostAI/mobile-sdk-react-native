// Robolectric (BoostAIModule creates Handler(Looper.getMainLooper()); the test thread IS the main looper
// thread, so runOnMainThread runs synchronously). ReactApplicationContext and Promise are MockK mocks;
// ChatBackend is a real SDK singleton wrapped with mockkObject so start()/resume() are intercepted
// (no network) and the command they would send can be inspected.
//
// Contract (same rules as the iOS wrapper):
//   filter values — explicit JS values (setFilterValues / start({filterValues})) win; setFilterValues(null)
//     falls back to the custom config's chatPanel.header.filters.filterValues; setCustomConfig applies the
//     config's filterValues only when they changed (so a filter the user picked in the panel survives an
//     unchanged config) and never over explicit JS values;
//   headless start/resume — `language` falls back to chatPanel.settings.startLanguage when JS gives none.
package com.boostai.reactnative

import com.boostai.reactnative.testutil.jsArray
import com.boostai.reactnative.testutil.jsMap
import com.boostai.reactnative.testutil.stubArgumentsWithJavaOnly
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import io.mockk.every
import io.mockk.just
import io.mockk.runs
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.ChatBackend.Objects.ChatConfig
import no.boostai.sdk.ChatBackend.Objects.ChatPanel
import no.boostai.sdk.ChatBackend.Objects.CommandResume
import no.boostai.sdk.ChatBackend.Objects.CommandStart
import no.boostai.sdk.ChatBackend.Objects.Filters
import no.boostai.sdk.ChatBackend.Objects.Header
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BoostAIModuleConfigTest {

    private lateinit var module: BoostAIModule
    private val starts = mutableListOf<CommandStart?>()
    private val resumes = mutableListOf<CommandResume?>()

    @Before
    fun setUp() {
        stubArgumentsWithJavaOnly()
        resetBackend()
        mockkObject(ChatBackend)
        every { ChatBackend.start(any(), any()) } answers { starts += firstArg<CommandStart?>() }
        every { ChatBackend.resume(any(), any()) } answers { resumes += firstArg<CommandResume?>() }
        module = BoostAIModule(mockk<ReactApplicationContext>(relaxed = true))
    }

    @After
    fun tearDown() {
        module.invalidate()
        unmockkAll()
        resetBackend()
    }

    /** ChatBackend is a process-wide singleton: leave no state behind for other tests. */
    private fun resetBackend() {
        ChatBackend.customConfig = null
        ChatBackend.filterValues = null
    }

    private fun promise(): Promise = mockk<Promise>(relaxed = true)

    private fun setCustomConfig(filterValues: List<String>? = null, startLanguage: String? = null) {
        val panel = mutableMapOf<String, Any?>()
        if (filterValues != null) panel["header"] = mapOf("filters" to mapOf("filterValues" to filterValues))
        if (startLanguage != null) panel["settings"] = mapOf("startLanguage" to startLanguage)
        val p = promise()
        module.setCustomConfig(jsMap("chatPanel" to panel), p)
        verify { p.resolve(null) }
    }

    // ---------- filter values ----------

    @Test
    fun setCustomConfig_appliesConfigFilterValues() {
        setCustomConfig(filterValues = listOf("customer-x"))
        assertEquals(listOf("customer-x"), ChatBackend.filterValues)
    }

    @Test
    fun explicitJsFilterValues_winOverConfig_untilSetToNull() {
        setCustomConfig(filterValues = listOf("from-config"))
        module.setFilterValues(jsArray("from-js"))
        assertEquals(listOf("from-js"), ChatBackend.filterValues)

        // A changed config does not override explicit JS values
        setCustomConfig(filterValues = listOf("from-config-2"))
        assertEquals(listOf("from-js"), ChatBackend.filterValues)

        // null falls back to the (current) config value
        module.setFilterValues(null)
        assertEquals(listOf("from-config-2"), ChatBackend.filterValues)

        // ...and later config changes apply again
        setCustomConfig(filterValues = listOf("from-config-3"))
        assertEquals(listOf("from-config-3"), ChatBackend.filterValues)
    }

    @Test
    fun setFilterValuesNull_withoutConfig_clearsFilter() {
        module.setFilterValues(jsArray("a"))
        module.setFilterValues(null)
        assertNull(ChatBackend.filterValues)
    }

    @Test
    fun explicitEmptyJsFilterValues_areExplicit_notAFallback() {
        setCustomConfig(filterValues = listOf("from-config"))
        module.setFilterValues(jsArray())
        assertEquals(emptyList<String>(), ChatBackend.filterValues)
    }

    @Test
    fun setCustomConfig_onlyAppliesFilterValuesWhenTheyChanged() {
        setCustomConfig(filterValues = listOf("market-a"))
        // The user picks a filter in the native chat panel
        ChatBackend.filterValues = listOf("picked-in-panel")

        // Unchanged config (e.g. re-sent on re-render) keeps the user's pick
        setCustomConfig(filterValues = listOf("market-a"))
        assertEquals(listOf("picked-in-panel"), ChatBackend.filterValues)

        // A changed config (switching market) applies
        setCustomConfig(filterValues = listOf("market-b"))
        assertEquals(listOf("market-b"), ChatBackend.filterValues)

        // Removing the config value is also a change
        setCustomConfig(filterValues = null)
        assertNull(ChatBackend.filterValues)
    }

    @Test
    fun start_filterValuesOption_countsAsExplicitJsValue() {
        setCustomConfig(filterValues = listOf("from-config"))
        module.start(jsMap("filterValues" to listOf("from-start")), promise())
        assertEquals(listOf("from-start"), ChatBackend.filterValues)

        setCustomConfig(filterValues = listOf("from-config-2"))
        assertEquals(listOf("from-start"), ChatBackend.filterValues)

        // start({filterValues: null}) is an explicit reset to the config value
        module.start(jsMap("filterValues" to null), promise())
        assertEquals(listOf("from-config-2"), ChatBackend.filterValues)
    }

    @Test
    fun start_withoutFilterValues_fillsInConfigValuesWhenNoneAreSet() {
        ChatBackend.customConfig = configWithFilterValues(listOf("from-config"))
        module.start(null, promise())
        assertEquals(listOf("from-config"), ChatBackend.filterValues)
    }

    @Test
    fun start_withoutFilterValues_keepsExplicitJsValues() {
        module.setFilterValues(jsArray("from-js"))
        ChatBackend.customConfig = configWithFilterValues(listOf("from-config"))
        module.start(jsMap(), promise())
        assertEquals(listOf("from-js"), ChatBackend.filterValues)
    }

    // ---------- headless start / resume language ----------

    @Test
    fun start_languageFallsBackToConfigStartLanguage() {
        setCustomConfig(startLanguage = "nb-NO")
        module.start(null, promise())
        module.start(jsMap("skill" to "billing"), promise())
        module.start(jsMap("language" to null), promise())

        assertEquals(listOf("nb-NO", "nb-NO", "nb-NO"), starts.map { it?.language })
        assertEquals("billing", starts[1]?.skill)
    }

    @Test
    fun start_explicitLanguageWins() {
        setCustomConfig(startLanguage = "nb-NO")
        module.start(jsMap("language" to "en-US"), promise())
        assertEquals("en-US", starts.single()?.language)
    }

    @Test
    fun start_withoutOptionsOrConfig_sendsNoCommand() {
        module.start(null, promise())
        assertEquals(listOf<CommandStart?>(null), starts)
    }

    @Test
    fun resume_languageFallsBackToConfigStartLanguage_explicitWins() {
        setCustomConfig(startLanguage = "nb-NO")
        module.resume(null, promise())
        module.resume(jsMap("conversationId" to "conv-1"), promise())
        module.resume(jsMap("language" to "sv-SE"), promise())

        assertEquals(listOf("nb-NO", "nb-NO", "sv-SE"), resumes.map { it?.language })
        assertEquals("conv-1", resumes[1]?.conversationId)
    }

    @Test
    fun resume_withoutOptionsOrConfig_sendsNoCommand() {
        module.resume(null, promise())
        assertEquals(listOf<CommandResume?>(null), resumes)
    }

    /** An SDK config set directly on ChatBackend (bypassing setCustomConfig's own filter logic). */
    private fun configWithFilterValues(values: List<String>) =
        ChatConfig(chatPanel = ChatPanel(header = Header(filters = Filters(filterValues = values))))

    // ---------- human-chat polling controls ----------

    @Test
    fun pollingControls_delegateToChatBackend() {
        every { ChatBackend.startPolling() } just runs
        every { ChatBackend.stopPolling() } just runs
        every { ChatBackend.suspendPolling() } just runs
        module.startPolling()
        module.stopPolling()
        module.suspendPolling()
        verify(exactly = 1) { ChatBackend.startPolling() }
        verify(exactly = 1) { ChatBackend.stopPolling() }
        verify(exactly = 1) { ChatBackend.suspendPolling() }
    }

    @Test
    fun allowPolling_inHumanChat_liftsSuspensionAndRestartsPolling() {
        every { ChatBackend.isInHumanChat } returns true
        every { ChatBackend.allowPolling() } just runs
        every { ChatBackend.startPolling() } just runs
        module.allowPolling()
        verify(exactly = 1) { ChatBackend.allowPolling() }
        verify(exactly = 1) { ChatBackend.startPolling() }
    }

    @Test
    fun allowPolling_withVirtualAgent_onlyLiftsSuspension() {
        every { ChatBackend.isInHumanChat } returns false
        every { ChatBackend.allowPolling() } just runs
        every { ChatBackend.startPolling() } just runs
        module.allowPolling()
        verify(exactly = 1) { ChatBackend.allowPolling() }
        verify(exactly = 0) { ChatBackend.startPolling() }
    }

    @Test
    fun isInHumanChat_resolvesBackendState() {
        every { ChatBackend.isInHumanChat } returns true
        val p = promise()
        module.isInHumanChat(p)
        verify { p.resolve(true) }
    }
}
