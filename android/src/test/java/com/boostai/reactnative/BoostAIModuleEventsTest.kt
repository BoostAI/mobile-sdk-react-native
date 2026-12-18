// Robolectric: BoostAIModule creates Handler(Looper.getMainLooper()). The ReactApplicationContext and the JS
// RCTDeviceEventEmitter are MockK mocks; Arguments.createMap/createArray are stubbed (testutil/BridgeFixtures.kt).
// Constructs the real module (codegen NativeBoostAISpec is on the test classpath) and drives the observer
// callbacks directly.
//
// Contract:
//   - event names match the JS NativeEventEmitter names;
//   - UI events use the camelCase TS `BoostAIEvent` names (the SDK enum constants) and are forwarded by
//     the module itself (so modal/avatar users get them too), with JSON-shaped details;
//   - backend events have no `detail` key when the SDK passes none;
//   - an `externalLinkClicked` the SDK publishes for a link setUrlHandling intercepted is dropped
//     (onUrlIntercepted reports it), as on iOS;
//   - URL handling is JS state: a new module starts without it, invalidate resets its own;
//   - onError always carries a non-empty `error` and `code: "BACKEND_ERROR"` (same as iOS), plus `body`
//     for SDKSerializationException.
package com.boostai.reactnative

import com.boostai.reactnative.events.EventEmitter
import com.boostai.reactnative.panels.UrlHandling
import com.boostai.reactnative.panels.UrlHandlingConfig
import com.boostai.reactnative.testutil.stubArgumentsWithJavaOnly
import com.boostai.reactnative.testutil.toPlain
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.modules.core.DeviceEventManagerModule.RCTDeviceEventEmitter
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.ChatBackend.Objects.ChatConfig
import no.boostai.sdk.ChatBackend.Objects.Response.APIMessage
import no.boostai.sdk.ChatBackend.Objects.Response.SDKSerializationException
import no.boostai.sdk.UI.Events.BoostUIEvents
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BoostAIModuleEventsTest {

    private val emitted = mutableListOf<Pair<String, Map<String, Any?>?>>()
    private lateinit var context: ReactApplicationContext
    private lateinit var module: BoostAIModule

    @Before
    fun setUp() {
        stubArgumentsWithJavaOnly()
        val jsEmitter = mockk<RCTDeviceEventEmitter>()
        every { jsEmitter.emit(any(), any()) } answers {
            emitted += firstArg<String>() to (secondArg<Any?>() as ReadableMap?)?.toPlain()
        }
        context = mockk(relaxed = true)
        every { context.hasActiveReactInstance() } returns true
        every { context.getJSModule(RCTDeviceEventEmitter::class.java) } returns jsEmitter
        module = BoostAIModule(context)
    }

    @After
    fun tearDown() {
        module.invalidate() // unregisters from ChatBackend / BoostUIEvents singletons
        unmockkAll()
    }

    private fun single(eventName: String): Map<String, Any?> {
        val matching = emitted.filter { it.first == eventName }
        assertEquals("events named $eventName: $emitted", 1, matching.size)
        return matching.single().second!!
    }

    @Test
    fun eventNames_matchJsContract() {
        assertEquals("BoostAI:onMessageReceived", EventEmitter.EVENT_MESSAGE_RECEIVED)
        assertEquals("BoostAI:onConfigReceived", EventEmitter.EVENT_CONFIG_RECEIVED)
        assertEquals("BoostAI:onBackendEvent", EventEmitter.EVENT_BACKEND_EVENT)
        assertEquals("BoostAI:onError", EventEmitter.EVENT_ERROR)
        assertEquals("BoostAI:onUIEvent", EventEmitter.EVENT_UI_EVENT)
    }

    /** Pure check: the module emits `event.name`, so the SDK enum must equal the TS union exactly. */
    @Test
    fun sdkUiEventNames_areExactlyTheTsBoostAIEventUnion() {
        assertEquals(TS_BOOST_AI_EVENTS, BoostUIEvents.Event.values().map { it.name }.toSet())
    }

    @Test
    fun uiEvent_isForwardedWithCamelCaseName_andShapedDetail() {
        BoostUIEvents.notifyObservers(BoostUIEvents.Event.filterValuesChanged, listOf("customer-x"))
        assertEquals(
            mapOf("event" to "filterValuesChanged", "detail" to listOf("customer-x")),
            single(EventEmitter.EVENT_UI_EVENT),
        )
    }

    @Test
    fun uiEvent_mapDetail_isForwardedAsObject() {
        BoostUIEvents.notifyObservers(BoostUIEvents.Event.actionLinkClicked, mapOf("id" to "9761", "count" to 2))
        assertEquals(
            mapOf("event" to "actionLinkClicked", "detail" to mapOf("id" to "9761", "count" to 2.0)),
            single(EventEmitter.EVENT_UI_EVENT),
        )
    }

    @Test
    fun uiEvent_notForwardedAfterInvalidate() {
        module.invalidate()
        BoostUIEvents.notifyObservers(BoostUIEvents.Event.chatPanelClosed, null)
        assertTrue(emitted.none { it.first == EventEmitter.EVENT_UI_EVENT })
    }

    @Test
    fun noEventsEmitted_withoutActiveReactInstance() {
        every { context.hasActiveReactInstance() } returns false
        BoostUIEvents.notifyObservers(BoostUIEvents.Event.chatPanelOpened, null)
        module.onMessageReceived(ChatBackend, APIMessage(postedId = 1))
        assertTrue(emitted.isEmpty())
    }

    @Test
    fun uiEvent_withoutDetail_hasNoDetailKey() {
        BoostUIEvents.notifyObservers(BoostUIEvents.Event.chatPanelOpened, null)
        assertEquals(mapOf("event" to "chatPanelOpened"), single(EventEmitter.EVENT_UI_EVENT))
    }

    @Test
    fun backendEvent_forwardsTypeAndDetailShape() {
        module.onBackendEventReceived(ChatBackend, "setFilterValues", Json.parseToJsonElement("""{"filterValue":"customer-x","n":2}"""))
        module.onBackendEventReceived(ChatBackend, "noDetail", null)
        module.onBackendEventReceived(ChatBackend, "jsonNullDetail", JsonNull)

        val events = emitted.filter { it.first == EventEmitter.EVENT_BACKEND_EVENT }.map { it.second }
        assertEquals(
            listOf(
                mapOf("type" to "setFilterValues", "detail" to mapOf("filterValue" to "customer-x", "n" to 2.0)),
                // No `detail` key at all when there is none (same as iOS)
                mapOf("type" to "noDetail"),
                mapOf("type" to "jsonNullDetail"),
            ),
            events,
        )
    }

    @Test
    fun externalLinkClicked_forALinkInterceptedInTheSameTap_isNotForwarded() {
        val owner = Any()
        UrlHandling.postToMainLoop = {} // keep the tap's interception for the whole test
        try {
            UrlHandling.set(UrlHandlingConfig.fromMap(mapOf("interceptPatterns" to listOf("vg\\.no"))), owner)
            // What the SDK's link button does: ask the delegate, then publish externalLinkClicked
            UrlHandling.shouldOpen("https://vg.no/")
            BoostUIEvents.notifyObservers(BoostUIEvents.Event.externalLinkClicked, "https://vg.no/")
            // A link that was opened is still reported
            BoostUIEvents.notifyObservers(BoostUIEvents.Event.externalLinkClicked, "https://boost.ai/")

            assertEquals(listOf(mapOf("url" to "https://vg.no/")), emitted.filter { it.first == EventEmitter.EVENT_URL_INTERCEPTED }.map { it.second })
            assertEquals(
                mapOf("event" to "externalLinkClicked", "detail" to "https://boost.ai/"),
                single(EventEmitter.EVENT_UI_EVENT),
            )
        } finally {
            UrlHandling.set(null, null)
            UrlHandling.postToMainLoop = { task -> android.os.Handler(android.os.Looper.getMainLooper()).post(task) }
        }
    }

    @Test
    fun reload_resetsTheUrlHandlingItsRuntimeSet() {
        module.setUrlHandling(com.boostai.reactnative.testutil.jsMap("interceptPatterns" to listOf("vg\\.no")))
        assertFalse(UrlHandling.shouldOpen("https://vg.no/"))
        module.invalidate()
        assertTrue(UrlHandling.shouldOpen("https://vg.no/"))
    }

    @Test
    fun newModule_startsWithoutUrlHandling() {
        UrlHandling.set(UrlHandlingConfig.fromMap(mapOf("interceptPatterns" to listOf("vg\\.no"))), Any())
        BoostAIModule(context).invalidate()
        assertTrue(UrlHandling.shouldOpen("https://vg.no/"))
    }

    @Test
    fun messageAndConfig_areWrappedUnderTheirTsKeys() {
        module.onMessageReceived(ChatBackend, APIMessage(postedId = 7))
        module.onConfigReceived(ChatBackend, ChatConfig())
        assertEquals(mapOf("message" to mapOf("postedId" to 7.0)), single(EventEmitter.EVENT_MESSAGE_RECEIVED))
        assertEquals(mapOf("config" to emptyMap<String, Any?>()), single(EventEmitter.EVENT_CONFIG_RECEIVED))
    }

    @Test
    fun onError_serializationFailure_carriesBody_andMessageIsNeverEmpty() {
        module.onFailure(ChatBackend, SDKSerializationException(body = "<html>502 Bad Gateway</html>"))
        module.onFailure(ChatBackend, IllegalStateException())

        val errors = emitted.filter { it.first == EventEmitter.EVENT_ERROR }.map { it.second!! }
        assertEquals("Unexpected response from the server", errors[0]["error"])
        assertEquals("<html>502 Bad Gateway</html>", errors[0]["body"])
        assertEquals("IllegalStateException", errors[1]["error"])
        assertFalse(errors[1].containsKey("body"))
        assertTrue(errors.all { (it["error"] as String).isNotBlank() })
    }

    @Test
    fun onError_hasMachineReadableCode_sameAsIos() {
        module.onFailure(ChatBackend, IllegalStateException("boom"))
        assertEquals(mapOf("error" to "boom", "code" to "BACKEND_ERROR"), single(EventEmitter.EVENT_ERROR))
    }

    companion object {
        /** src/types/Events.ts `BoostAIEvent`. */
        val TS_BOOST_AI_EVENTS = setOf(
            "chatPanelOpened", "chatPanelClosed", "chatPanelMinimized", "conversationIdChanged",
            "conversationReferenceChanged", "messageSent", "menuOpened", "menuClosed", "privacyPolicyOpened",
            "conversationDownloaded", "conversationDeleted", "positiveMessageFeedbackGiven",
            "negativeMessageFeedbackGiven", "positiveConversationFeedbackGiven", "negativeConversationFeedbackGiven",
            "conversationFeedbackTextGiven", "actionLinkClicked", "externalLinkClicked", "filterValuesChanged",
        )
    }
}
