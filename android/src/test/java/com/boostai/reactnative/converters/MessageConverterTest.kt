// Plain JVM (no Robolectric): SDK response objects are data classes (Parcelable is only an interface
// from the android.jar stub, never invoked). Arguments.createMap/createArray are stubbed.
//
// Covers MessageConverter.toWritableMap(APIMessage?) / toWritableArray(ArrayList<APIMessage>) against
// the SDK 1.3.2 types in no.boostai.sdk.ChatBackend.Objects.Response.
//
// Contract: enum strings incl. 'unknown' (ChatStatus, ElementType, FunctionType); camelCase keys
//   (src/types/Messages.ts); absent keys for null optionals (incl. a null Response.id, same as iOS);
//   empty arrays preserved; numbers stay numbers (Long/Double, never strings); `dateCreated` is
//   ISO-8601 UTC with millis and `Z` (iOS ISO8601DateFormatter [.withInternetDateTime,
//   .withFractionalSeconds]); smartReplies use the `{va, importantWords}` shape.
package com.boostai.reactnative.converters

import com.boostai.reactnative.testutil.CAMEL_CASE
import com.boostai.reactnative.testutil.at
import com.boostai.reactnative.testutil.keyPaths
import com.boostai.reactnative.testutil.stubArgumentsWithJavaOnly
import com.boostai.reactnative.testutil.toPlain
import com.facebook.react.bridge.ReadableType
import io.mockk.unmockkAll
import kotlinx.serialization.json.Json
import no.boostai.sdk.ChatBackend.Objects.Response.APIMessage
import no.boostai.sdk.ChatBackend.Objects.Response.ChatStatus
import no.boostai.sdk.ChatBackend.Objects.Response.ConversationResult
import no.boostai.sdk.ChatBackend.Objects.Response.ConversationState
import no.boostai.sdk.ChatBackend.Objects.Response.ConversationStateFiles
import no.boostai.sdk.ChatBackend.Objects.Response.Element
import no.boostai.sdk.ChatBackend.Objects.Response.ElementType
import no.boostai.sdk.ChatBackend.Objects.Response.FunctionType
import no.boostai.sdk.ChatBackend.Objects.Response.Link
import no.boostai.sdk.ChatBackend.Objects.Response.LinkType
import no.boostai.sdk.ChatBackend.Objects.Response.Payload
import no.boostai.sdk.ChatBackend.Objects.Response.Response
import no.boostai.sdk.ChatBackend.Objects.Response.SmartReply
import no.boostai.sdk.ChatBackend.Objects.Response.SmartReplySmartWords
import no.boostai.sdk.ChatBackend.Objects.Response.SmartReplyVa
import no.boostai.sdk.ChatBackend.Objects.Response.SourceType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.Date
import java.util.TimeZone

class MessageConverterTest {

    @Before
    fun setUp() = stubArgumentsWithJavaOnly()

    @After
    fun tearDown() = unmockkAll()

    // ---------- fixtures ----------

    private fun state(status: ChatStatus = ChatStatus.VIRTUAL_AGENT) = ConversationState(
        chatStatus = status,
        isBlocked = false,
        authenticatedUserId = "auth-user",
        unauthConversationId = "unauth-conv",
        privacyPolicyUrl = "https://example.com/privacy",
        allowDeleteConversation = true,
        allowHumanChatFileUpload = false,
        poll = false,
        humanIsTyping = false,
        maxInputChars = 110,
        skill = "billing",
        awaitingFiles = ConversationStateFiles(acceptedTypes = listOf("image/png"), maxNumberOfFiles = 3),
    )

    private fun link(
        type: LinkType = LinkType.ACTION_LINK,
        function: FunctionType? = FunctionType.APPROVE,
    ) = Link(
        id = "9761",
        text = "Ja",
        type = type,
        function = function,
        question = "Vil du fortsette?",
        url = "https://example.com",
        isAttachment = false,
        vanBaseUrl = "https://van.example.com",
        vanName = "van",
        vanOrganization = "org",
    )

    private fun response(
        id: String? = "r-1",
        elements: List<Element> = listOf(Element(Payload(text = "Hei"), ElementType.TEXT)),
    ) = Response(
        id = id,
        source = SourceType.BOT,
        language = "nb-NO",
        elements = elements,
        avatarUrl = "https://example.com/avatar.png",
        dateCreated = Date.from(Instant.parse("2026-12-15T10:20:30.123Z")),
        feedback = "positive",
        sourceUrl = "https://example.com/src",
        linkText = "Les mer",
        error = "none",
        vanId = 42,
    )

    private fun fullMessage() = APIMessage(
        conversation = ConversationResult(id = "conv-1", reference = "ref-1", state = state()),
        response = response(
            elements = listOf(
                Element(Payload(html = "<p>Hei</p>"), ElementType.HTML),
                Element(Payload(links = arrayListOf(link())), ElementType.LINKS),
                Element(Payload(json = Json.parseToJsonElement("""{"snake_key":1}""")), ElementType.JSON),
                Element(Payload(url = "https://vimeo.com/1", source = "vimeo", fullScreen = true), ElementType.VIDEO),
            )
        ),
        responses = arrayListOf(response(id = "r-0")),
        smartReplies = SmartReply(
            importantWords = SmartReplySmartWords(original = listOf("Faktura"), processed = listOf("faktura")),
            va = listOf(SmartReplyVa(links = listOf(link()), messages = listOf("Hva gjelder det?"), score = 87, subTitle = "Faktura")),
        ),
        postedId = 1675700,
        download = "transcript",
    )

    private fun convert(message: APIMessage?) = MessageConverter.toWritableMap(message).toPlain()

    private fun statusOf(status: ChatStatus) =
        convert(APIMessage(conversation = ConversationResult("c", null, state(status)))).at("conversation", "state", "chatStatus")

    /** The single element of `response.elements` in [out]. */
    private fun firstElement(out: Map<String, Any?>) = (out.at("response", "elements") as List<*>).single() as Map<*, *>

    private fun payloadOf(out: Map<String, Any?>) = firstElement(out)["payload"] as Map<*, *>

    private fun withElement(payload: Payload, type: ElementType) =
        convert(APIMessage(response = response(elements = listOf(Element(payload, type)))))

    private fun elementTypeOf(type: ElementType) = firstElement(withElement(Payload(), type))["type"]

    private fun linkOf(link: Link) =
        (payloadOf(withElement(Payload(links = arrayListOf(link)), ElementType.LINKS))["links"] as List<*>).single() as Map<*, *>

    // ---------- enums → TS string unions (src/types/Messages.ts) ----------

    @Test
    fun chatStatus_mapsEveryValue_includingUnknown() {
        val expected = mapOf(
            ChatStatus.VIRTUAL_AGENT to "virtual_agent",
            ChatStatus.IN_HUMAN_CHAT_QUEUE to "in_human_chat_queue",
            ChatStatus.ASSIGNED_TO_HUMAN to "assigned_to_human",
            ChatStatus.UNKNOWN to "unknown",
        )
        // Fails when the SDK adds a status: decide its TS string before shipping.
        assertEquals(ChatStatus.values().toSet(), expected.keys)
        expected.forEach { (status, ts) -> assertEquals(ts, statusOf(status)) }
    }

    @Test
    fun elementType_mapsEveryValue_toTsElementType() {
        val tsElementType = setOf("text", "html", "image", "video", "json", "links", "unknown")
        val emitted = ElementType.values().map { elementTypeOf(it) }.toSet()
        assertEquals(tsElementType, emitted)
        assertEquals("unknown", elementTypeOf(ElementType.UNKNOWN))
    }

    @Test
    fun linkTypeAndFunction_mapToTsStrings_unknownFunctionIsUnknown() {
        assertEquals("action_link", linkOf(link(LinkType.ACTION_LINK))["type"])
        assertEquals("external_link", linkOf(link(LinkType.EXTERNAL_LINK))["type"])
        assertEquals("approve", linkOf(link(function = FunctionType.APPROVE))["function"])
        assertEquals("deny", linkOf(link(function = FunctionType.DENY))["function"])
        assertEquals("unknown", linkOf(link(function = FunctionType.UNKNOWN))["function"])
        assertFalse(linkOf(link(function = null)).containsKey("function"))
        assertEquals(2, LinkType.values().size) // fails when the SDK adds a link type
    }

    @Test
    fun source_mapsToBot() {
        assertEquals("bot", convert(APIMessage(response = response())).at("response", "source"))
    }

    // ---------- key naming ----------

    @Test
    fun outputKeys_areExactlyTheTsCamelCaseNames() {
        val out = convert(fullMessage())

        assertEquals(setOf("conversation", "response", "responses", "smartReplies", "postedId", "download"), out.keys)
        assertEquals(
            setOf(
                "id", "source", "language", "elements", "avatarUrl", "dateCreated", "feedback",
                "sourceUrl", "linkText", "error", "vanId",
            ),
            (out["response"] as Map<*, *>).keys, // SDK-internal `isTempId` must not leak
        )
        assertEquals(
            setOf(
                "chatStatus", "isBlocked", "authenticatedUserId", "unauthConversationId", "privacyPolicyUrl",
                "allowDeleteConversation", "allowHumanChatFileUpload", "poll", "humanIsTyping",
                "maxInputChars", "skill", "awaitingFiles",
            ),
            (out.at("conversation", "state") as Map<*, *>).keys,
        )
        assertEquals(setOf("acceptedTypes", "maxNumberOfFiles"), (out.at("conversation", "state", "awaitingFiles") as Map<*, *>).keys)
        assertEquals(
            setOf("id", "text", "type", "function", "question", "url", "isAttachment", "vanBaseUrl", "vanName", "vanOrganization"),
            linkOf(link()).keys,
        )

        // Generic guard: no snake_case / dotted key anywhere except inside free-form `json`.
        val offenders = out.keyPaths(opaque = setOf("json")).filterNot { (_, key) -> CAMEL_CASE.matches(key) }
        assertTrue("non-camelCase keys: $offenders", offenders.isEmpty())
    }

    @Test
    fun smartReplies_useNativeShape_vaAndImportantWords() {
        // Same shape iOS emits and src/types/Messages.ts `SmartReply` declares.
        val smart = convert(fullMessage())["smartReplies"] as Map<*, *>
        assertEquals(mapOf("original" to listOf("Faktura"), "processed" to listOf("faktura")), smart["importantWords"])
        val va = (smart["va"] as List<*>).single() as Map<*, *>
        assertEquals(setOf("links", "messages", "score", "subTitle"), va.keys)
        assertEquals(87.0, va["score"])
    }

    // ---------- numbers ----------

    @Test
    fun integerFields_areNumbers_withExactValues() {
        val result = MessageConverter.toWritableMap(fullMessage())
        assertEquals(ReadableType.Number, result.getType("postedId"))
        assertEquals(1675700.0, result.getDouble("postedId"), 0.0)

        val out = result.toPlain()
        assertEquals(42.0, out.at("response", "vanId"))
        assertEquals(110.0, out.at("conversation", "state", "maxInputChars"))
        assertEquals(3.0, out.at("conversation", "state", "awaitingFiles", "maxNumberOfFiles"))
    }

    // ---------- dates ----------

    // ISO-8601 UTC with millisecond precision and 'Z', same as iOS.
    @Test
    fun dateCreated_isIso8601Utc_withMillisAndZ() {
        assertEquals("2026-12-15T10:20:30.123Z", convert(APIMessage(response = response())).at("response", "dateCreated"))
    }

    @Test
    fun dateCreated_isUtc_whateverTheDeviceTimeZone() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati")) // UTC+14
            assertEquals("2026-12-15T10:20:30.123Z", convert(APIMessage(response = response())).at("response", "dateCreated"))
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun dateCreated_zeroPadsMillis() {
        val early = Response(
            id = "r", source = SourceType.BOT, language = "en-US", elements = emptyList(),
            dateCreated = Date.from(Instant.parse("2026-01-02T03:04:05.007Z")),
        )
        assertEquals("2026-01-02T03:04:05.007Z", convert(APIMessage(response = early)).at("response", "dateCreated"))
    }

    // ---------- nulls & empties ----------

    @Test
    fun nullOptionals_areAbsentKeys_notNullsOrStrings() {
        val bare = Response(id = "r", source = SourceType.CLIENT, language = "en-US", elements = emptyList())
        val bareState = ConversationState(chatStatus = ChatStatus.VIRTUAL_AGENT)
        val out = convert(APIMessage(conversation = ConversationResult("c", null, bareState), response = bare))

        assertEquals(setOf("conversation", "response"), out.keys)
        assertEquals(setOf("id", "source", "language", "elements"), (out["response"] as Map<*, *>).keys)
        assertEquals(setOf("chatStatus"), (out.at("conversation", "state") as Map<*, *>).keys)
        assertEquals(setOf("id", "state"), (out["conversation"] as Map<*, *>).keys)
        assertEquals("client", out.at("response", "source"))
    }

    // Decided parity rule: a null Response.id is an ABSENT key on both platforms (iOS omits it too,
    // ios/RNBoostAIMessageConverter.swift). Note src/types/Messages.ts still types it `id: string | null`.
    @Test
    fun nullResponseId_isAbsentKey() {
        val out = MessageConverter.toWritableMap(APIMessage(response = response(id = null))).getMap("response")!!
        assertFalse(out.hasKey("id"))
    }

    @Test
    fun emptyCollections_arePreserved_notDropped() {
        val out = convert(
            APIMessage(
                response = response(elements = listOf(Element(Payload(links = arrayListOf()), ElementType.LINKS))),
                responses = arrayListOf(),
                conversation = ConversationResult(
                    "c", null,
                    ConversationState(chatStatus = ChatStatus.VIRTUAL_AGENT, awaitingFiles = ConversationStateFiles(emptyList(), null)),
                ),
            )
        )
        assertEquals(emptyList<Any?>(), out["responses"])
        assertEquals(emptyList<Any?>(), payloadOf(out)["links"])
        assertEquals(mapOf("acceptedTypes" to emptyList<Any?>()), out.at("conversation", "state", "awaitingFiles"))

        assertEquals(emptyList<Any?>(), convert(APIMessage(response = response(elements = emptyList()))).at("response", "elements"))
    }

    @Test
    fun nullMessage_isEmptyMap_andArrayKeepsOrder() {
        assertTrue(convert(null).isEmpty())
        val array = MessageConverter.toWritableArray(arrayListOf(APIMessage(postedId = 1), APIMessage(postedId = 2))).toPlain()
        assertEquals(listOf(mapOf("postedId" to 1.0), mapOf("postedId" to 2.0)), array)
    }

    // ---------- JSON payloads ----------

    @Test
    fun payloadJsonObject_preservesNestedShapes_andUserKeys() {
        val json = Json.parseToJsonElement(
            """{"template":"carousel","n":3,"pi":3.14,"big":9007199254740991,"flag":true,"none":null,
               "list":[1,"two",{"three":3}],"snake_key":"kept"}"""
        )
        val payload = payloadOf(withElement(Payload(json = json), ElementType.JSON))
        assertEquals(
            mapOf(
                "template" to "carousel", "n" to 3.0, "pi" to 3.14, "big" to 9_007_199_254_740_991.0, "flag" to true,
                "none" to null, "list" to listOf(1.0, "two", mapOf("three" to 3.0)), "snake_key" to "kept",
            ),
            payload["json"],
        )
    }

    // TS `Payload.json?: any`: arrays/primitives pass through unchanged, as on iOS.
    @Test
    fun payloadJsonArray_passesThroughAsArray() {
        val json = Json.parseToJsonElement("""[{"id":1},{"id":2}]""")
        val payload = payloadOf(withElement(Payload(json = json), ElementType.JSON))
        assertEquals(listOf(mapOf("id" to 1.0), mapOf("id" to 2.0)), payload["json"])
    }

    // ---------- element renderer props (ElementRendererProps in src/types/Commands.ts) ----------

    @Test
    fun elementRendererProps_elementHasTheApiMessageShape_withResponseIdAndIsClient() {
        val element = Element(
            Payload(json = Json.parseToJsonElement("""{"type":"order","items":[{"id":1}],"none":null}""")),
            ElementType.JSON,
        )
        val inMessage = firstElement(convert(APIMessage(response = response(elements = listOf(element)))))

        val props = MessageConverter.elementRendererProps(element, "r-7", isClient = false).toPlain()

        assertEquals(setOf("element", "responseId", "isClient"), props.keys)
        assertEquals(inMessage, props["element"])
        assertEquals("r-7", props["responseId"])
        assertEquals(false, props["isClient"])
    }

    @Test
    fun elementRendererProps_missingResponseId_isExplicitNull() {
        val props = MessageConverter.elementRendererProps(
            Element(Payload(text = "Hei"), ElementType.TEXT), null, isClient = true
        ).toPlain()
        assertTrue(props.containsKey("responseId"))
        assertEquals(null, props["responseId"])
        assertEquals(true, props["isClient"])
        assertEquals(mapOf("type" to "text", "payload" to mapOf("text" to "Hei")), props["element"])
    }
}
