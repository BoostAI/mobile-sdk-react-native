// Plain JVM. Arguments.createMap/createArray and android.util.Log are stubbed (testutil/BridgeFixtures.kt);
// inputs are built with jsMap(), which mimics ReadableNativeMap (numbers are Doubles, toHashMap() is deep).
//
// Covers ConfigConverter.toKotlinConfig(ReadableMap?) / toWritableMap(ChatConfig?) / registerFont against
// the SDK 1.3.2 types in no.boostai.sdk.ChatBackend.Objects (ChatConfig = ConfigV3, ...).
//
// Contract:
//   - customer regression: chatPanel.header.filters.filterValues + settings.startLanguage land in the
//     SDK ChatConfig;
//   - getConfig -> setCustomConfig round-trip is lossless for every supported key (src/types/Config.ts);
//   - explicit JS `null` == missing key (no throw);
//   - whole numbers in customPayload reach the SDK as JSON integers, fractions as doubles;
//   - colours are CSS order (#RRGGBB / #RRGGBBAA) on input and read-back; an invalid colour is dropped
//     with a warning and does not reject the rest of the config;
//   - output keys are camelCase everywhere.
// Documented current behaviour (not necessarily desired): unknown enum strings (pace/avatarShape/variant)
//   are dropped silently, matching is case-insensitive; fractional numbers for int fields are truncated.
package com.boostai.reactnative.converters

import com.boostai.reactnative.testutil.CAMEL_CASE
import com.boostai.reactnative.testutil.at
import com.boostai.reactnative.testutil.jsMap
import com.boostai.reactnative.testutil.keyPaths
import com.boostai.reactnative.testutil.stubAndroidLog
import com.boostai.reactnative.testutil.stubArgumentsWithJavaOnly
import com.boostai.reactnative.testutil.toPlain
import com.facebook.react.bridge.ReadableType
import io.mockk.unmockkAll
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import no.boostai.sdk.ChatBackend.Objects.AvatarShape
import no.boostai.sdk.ChatBackend.Objects.ButtonType
import no.boostai.sdk.ChatBackend.Objects.ChatConfig
import no.boostai.sdk.ChatBackend.Objects.ChatPanel
import no.boostai.sdk.ChatBackend.Objects.ConversationPace
import no.boostai.sdk.ChatBackend.Objects.Filter
import no.boostai.sdk.ChatBackend.Objects.Filters
import no.boostai.sdk.ChatBackend.Objects.Header
import no.boostai.sdk.ChatBackend.Objects.Messages
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ConfigConverterTest {

    private lateinit var logs: MutableList<String>

    @Before
    fun setUp() {
        stubArgumentsWithJavaOnly()
        logs = stubAndroidLog()
        // Fonts cross the bridge by registered name (ConfigConverter keeps a global registry).
        ConfigConverter.registerFont("BrandSans", BRAND_SANS)
        ConfigConverter.registerFont("BrandSerif", BRAND_SERIF)
    }

    @After
    fun tearDown() = unmockkAll()

    private fun decode(vararg entries: Pair<String, Any?>): ChatConfig = ConfigConverter.toKotlinConfig(jsMap(*entries))!!

    private fun roundTrip(config: ChatConfig) = ConfigConverter.toWritableMap(config).toPlain()

    /** What JS gets from getConfig() and hands back to setCustomConfig(): output -> JS -> input. */
    private fun throughJs(config: ChatConfig): ChatConfig = ConfigConverter.toKotlinConfig(jsMap(roundTrip(config)))!!

    // ---------- regression: per-market filterValues + startLanguage via customConfig ----------

    @Test
    fun customerScenario_filterValuesAndStartLanguage_landInSdkFields() {
        val config = decode(
            "chatPanel" to mapOf(
                "header" to mapOf("filters" to mapOf("filterValues" to listOf("customer-x"))),
                "settings" to mapOf("startLanguage" to "nb-NO"),
            )
        )

        assertEquals(listOf("customer-x"), config.chatPanel?.header?.filters?.filterValues)
        assertEquals("nb-NO", config.chatPanel?.settings?.startLanguage)
        assertNull(config.messages)

        val out = roundTrip(config)
        assertEquals(listOf("customer-x"), out.at("chatPanel", "header", "filters", "filterValues"))
        assertEquals("nb-NO", out.at("chatPanel", "settings", "startLanguage"))
    }

    // ---------- lossless round-trip ----------

    @Test
    fun roundTrip_chatPanel_everySupportedKey_isLossless() {
        val input = jsMap("chatPanel" to FULL_CHAT_PANEL)
        val config = ConfigConverter.toKotlinConfig(input)!!

        assertEquals(input.toPlain(), roundTrip(config))

        // SDK-side types: JS doubles became SDK Ints, enums parsed, colours parsed.
        val settings = config.chatPanel!!.settings!!
        assertEquals(86_400, settings.fileExpirationSeconds)
        assertEquals(Int.MAX_VALUE, settings.contextTopicIntentId)
        assertEquals(3001, settings.authStartTriggerActionId)
        assertEquals(42, settings.startTriggerActionId)
        val styling = config.chatPanel!!.styling!!
        assertEquals(ConversationPace.FAST, styling.pace)
        assertEquals(AvatarShape.SQUARED, styling.avatarShape)
        assertEquals(ButtonType.BULLET, styling.buttons?.variant)
        assertEquals(0xFF112233.toInt(), styling.primaryColor)
        assertEquals(0x80000000.toInt(), styling.chatBubbles?.typingBackgroundColor)
        assertEquals(BRAND_SANS, styling.fonts?.bodyFont)
        assertEquals(
            listOf(Filter(1, "Privat", listOf("private")), Filter(2, "Bedrift", emptyList())),
            config.chatPanel!!.header!!.filters!!.options,
        )

        // customPayload reaches the SDK with integers as integers (iOS JSONSerialization parity).
        val payload = settings.customPayload!!.jsonObject
        assertEquals("5", payload["count"]!!.jsonPrimitive.content)
        assertEquals("1.5", payload["score"]!!.jsonPrimitive.content)
        assertEquals("1", payload["nested"]!!.jsonObject["list"]!!.jsonArray[0].jsonPrimitive.content)
        assertEquals("12345678901", payload["bigId"]!!.jsonPrimitive.content)
        assertTrue(logs.isEmpty())
    }

    @Test
    fun getConfigThenSetCustomConfig_isLossless_onSdkObjects() {
        val config = ConfigConverter.toKotlinConfig(jsMap("chatPanel" to FULL_CHAT_PANEL))!!
            .copy(messages = mapOf("nb-NO" to Messages(retry = "Prøv igjen"), "en-US" to Messages()))
        assertEquals(config, throughJs(config))
        // And a second pass is stable.
        assertEquals(config, throughJs(throughJs(config)))
    }

    // ---------- nulls & empties ----------

    @Test
    fun nullAndEmptyInputs() {
        assertNull(ConfigConverter.toKotlinConfig(null))
        val empty = ConfigConverter.toKotlinConfig(jsMap())!!
        assertNull(empty.messages)
        assertNull(empty.chatPanel)
        assertTrue(roundTrip(empty).isEmpty())
        assertTrue(ConfigConverter.toWritableMap(null).toPlain().isEmpty())
    }

    // CONTRACT (fixed on the working tree, crashed at b0c99a8): explicit null == key absent.
    @Test
    fun explicitNulls_areTreatedAsAbsent_notCrashes() {
        val config = decode(
            "messages" to null,
            "chatPanel" to mapOf(
                "header" to mapOf("title" to null, "hideMenuButton" to null, "filters" to mapOf("filterValues" to null, "options" to null)),
                "styling" to mapOf("primaryColor" to null, "pace" to null, "chatBubbles" to null, "hideAvatar" to null),
                "settings" to mapOf(
                    "contextTopicIntentId" to null, "fileExpirationSeconds" to null, "skipWelcomeMessage" to null,
                    "startLanguage" to null, "customPayload" to null,
                ),
            ),
        )
        val panel = config.chatPanel!!
        assertNull(config.messages)
        assertNull(panel.header!!.filters!!.filterValues)
        assertNull(panel.header!!.filters!!.options)
        assertNull(panel.styling!!.primaryColor)
        assertNull(panel.settings!!.contextTopicIntentId)
        assertNull(panel.settings!!.skipWelcomeMessage)
        assertNull(panel.settings!!.customPayload)
        assertNull(panel.settings!!.startLanguage)
        assertTrue("null colours must not warn: $logs", logs.isEmpty())

        // Null fields come back as ABSENT keys (not null values); empty containers remain.
        assertEquals(
            mapOf(
                "chatPanel" to mapOf(
                    "header" to mapOf("filters" to emptyMap<String, Any?>()),
                    "styling" to emptyMap<String, Any?>(),
                    "settings" to emptyMap<String, Any?>(),
                )
            ),
            roundTrip(config),
        )
    }

    @Test
    fun filterValues_emptyArrayIsPreserved_andDistinctFromNull() {
        val empty = decode("chatPanel" to mapOf("header" to mapOf("filters" to mapOf("filterValues" to emptyList<String>()))))
        assertEquals(emptyList<String>(), empty.chatPanel!!.header!!.filters!!.filterValues)
        assertEquals(emptyList<Any?>(), roundTrip(empty).at("chatPanel", "header", "filters", "filterValues"))

        val missing = decode("chatPanel" to mapOf("header" to mapOf("filters" to emptyMap<String, Any?>())))
        assertNull(missing.chatPanel!!.header!!.filters!!.filterValues)
        assertEquals(emptyMap<String, Any?>(), roundTrip(missing).at("chatPanel", "header", "filters"))
    }

    // ---------- messages ----------

    @Test
    fun messagesOutput_perLanguage_hasExactlyTheTsKeys_includingNewOnes() {
        val config = ChatConfig(
            messages = mapOf(
                "nb-NO" to Messages(
                    composePlaceholder = "Skriv her",
                    chatServiceUnavailable = "Tjenesten er utilgjengelig",
                    retry = "Prøv igjen",
                    generatedByAiDisclaimer = "Generert av KI",
                )
            )
        )
        val nb = roundTrip(config).at("messages", "nb-NO") as Map<*, *>

        assertEquals(TS_MESSAGE_KEYS, nb.keys) // camelCase, never the SDK's dotted serial names
        assertEquals("Skriv her", nb["composePlaceholder"])
        assertEquals("Tjenesten er utilgjengelig", nb["chatServiceUnavailable"])
        assertEquals("Prøv igjen", nb["retry"])
        assertEquals("Generert av KI", nb["generatedByAiDisclaimer"])
        assertEquals("Back", nb["back"]) // SDK default fills keys JS never sent
    }

    @Test
    fun messagesInput_perLanguage_roundTrips() {
        val nb = TS_MESSAGE_KEYS.associateWith { "nb:$it" }
        val config = decode("messages" to mapOf("nb-NO" to nb, "en-US" to mapOf("retry" to "Try again")))

        val sdkNb = config.messages!!["nb-NO"]!!
        assertEquals("nb:chatServiceUnavailable", sdkNb.chatServiceUnavailable)
        assertEquals("nb:retry", sdkNb.retry)
        assertEquals("nb:generatedByAiDisclaimer", sdkNb.generatedByAiDisclaimer)
        assertEquals("Try again", config.messages!!["en-US"]!!.retry)

        val out = roundTrip(config)
        assertEquals(nb, out.at("messages", "nb-NO"))
        // Partial language: keys JS sent survive; the rest are SDK defaults (all TS keys present).
        assertEquals("Try again", out.at("messages", "en-US", "retry"))
        assertEquals(TS_MESSAGE_KEYS, (out.at("messages", "en-US") as Map<*, *>).keys)
    }

    @Test
    fun messagesInput_nonObjectLanguageValues_areSkipped() {
        val config = decode("messages" to mapOf("nb-NO" to mapOf("retry" to "Prøv igjen"), "en-US" to "oops", "sv-SE" to null))
        assertEquals(setOf("nb-NO"), config.messages!!.keys)
    }

    // ---------- filter options ----------

    @Test
    fun filterOptionsOutput_shape() {
        val config = ChatConfig(
            chatPanel = ChatPanel(header = Header(filters = Filters(options = listOf(Filter(7, "Bedrift", listOf("b2b", "sme"))))))
        )
        assertEquals(
            listOf(mapOf("id" to 7.0, "title" to "Bedrift", "values" to listOf("b2b", "sme"))),
            roundTrip(config).at("chatPanel", "header", "filters", "options"),
        )
    }

    @Test
    fun filterOptionsInput_roundTrip() {
        val options = listOf(
            mapOf("id" to 1, "title" to "Privat", "values" to listOf("private")),
            mapOf("id" to 2, "title" to "Bedrift", "values" to emptyList<String>()),
        )
        val config = decode("chatPanel" to mapOf("header" to mapOf("filters" to mapOf("options" to options))))
        assertEquals(
            listOf(Filter(1, "Privat", listOf("private")), Filter(2, "Bedrift", emptyList())),
            config.chatPanel!!.header!!.filters!!.options,
        )
        assertEquals(jsMap("o" to options).toPlain()["o"], roundTrip(config).at("chatPanel", "header", "filters", "options"))
    }

    @Test
    fun filterOptionsInput_nonObjectEntriesAreSkipped_missingIdThrows() {
        val config = decode("chatPanel" to mapOf("header" to mapOf("filters" to mapOf("options" to listOf("x", null, mapOf("id" to 3))))))
        assertEquals(listOf(Filter(3, "", emptyList())), config.chatPanel!!.header!!.filters!!.options)

        val error = runCatching {
            decode("chatPanel" to mapOf("header" to mapOf("filters" to mapOf("options" to listOf(mapOf("title" to "No id"))))))
        }.exceptionOrNull()
        assertTrue("expected IllegalArgumentException, got $error", error is IllegalArgumentException)
    }

    // ---------- key naming ----------

    @Test
    fun outputKeys_areCamelCase_everywhere() {
        val config = ConfigConverter.toKotlinConfig(jsMap("chatPanel" to FULL_CHAT_PANEL))!!
            .copy(messages = mapOf("nb-NO" to Messages()))
        val out = roundTrip(config)
        val offenders = out.keyPaths(opaque = setOf("customPayload"), userKeyed = setOf("messages"))
            .filterNot { (_, key) -> CAMEL_CASE.matches(key) }
        assertTrue("non-camelCase keys: $offenders", offenders.isEmpty())
    }

    // ---------- colours ----------

    @Test
    fun colours_cssOrder_onInputAndReadBack() {
        val config = decode(
            "chatPanel" to mapOf(
                "styling" to mapOf(
                    "primaryColor" to "#FF5733",
                    "contrastColor" to "#11223380",
                    "panelBackgroundColor" to "#fff",
                    "chatBubbles" to mapOf("typingBackgroundColor" to "#0008"),
                )
            )
        )
        val styling = config.chatPanel!!.styling!!
        assertEquals(0xFFFF5733.toInt(), styling.primaryColor)
        assertEquals(0x80112233.toInt(), styling.contrastColor)
        assertEquals(0xFFFFFFFF.toInt(), styling.panelBackgroundColor)
        assertEquals(0x88000000.toInt(), styling.chatBubbles!!.typingBackgroundColor)

        val out = roundTrip(config)
        assertEquals("#FF5733", out.at("chatPanel", "styling", "primaryColor"))
        assertEquals("#11223380", out.at("chatPanel", "styling", "contrastColor"))
        assertEquals("#FFFFFF", out.at("chatPanel", "styling", "panelBackgroundColor"))
        assertEquals("#00000088", out.at("chatPanel", "styling", "chatBubbles", "typingBackgroundColor"))
    }

    // An unparseable colour (rgb(), typo, Android #AARRGGBB-looking junk) is dropped with a warning;
    // it must not reject setCustomConfig or stop openChatModal from opening.
    @Test
    fun colours_invalid_areDroppedWithWarning_restOfConfigApplies() {
        val config = decode(
            "chatPanel" to mapOf(
                "styling" to mapOf(
                    "primaryColor" to "rgb(0,0,0)",
                    "contrastColor" to "#FFFFFF",
                    "buttons" to mapOf("textColor" to "#12345"),
                ),
                "settings" to mapOf("startLanguage" to "nb-NO"),
            )
        )
        val styling = config.chatPanel!!.styling!!
        assertNull(styling.primaryColor)
        assertNull(styling.buttons!!.textColor)
        assertEquals(0xFFFFFFFF.toInt(), styling.contrastColor)
        assertEquals("nb-NO", config.chatPanel!!.settings!!.startLanguage)
        assertEquals(2, logs.size)
        assertTrue(logs.any { it.contains("rgb(0,0,0)") })
        assertTrue(logs.any { it.contains("#12345") })

        val out = roundTrip(config)
        assertEquals(mapOf("contrastColor" to "#FFFFFF", "buttons" to emptyMap<String, Any?>()), out.at("chatPanel", "styling"))
    }

    // ---------- registerFontName (res/font lookup by name) ----------

    @Test
    fun registerFontName_found_registersTheResourceForConfigFonts() {
        val lookups = mutableListOf<String>()
        val registered = ConfigConverter.registerFontName("Brand", "inter_regular") { lookups += it; INTER }
        assertTrue(registered)
        assertEquals(listOf("inter_regular"), lookups)
        assertEquals(INTER, ConfigConverter.getFontResource("Brand"))
        val config = decode("chatPanel" to mapOf("styling" to mapOf("fonts" to mapOf("bodyFont" to "Brand"))))
        assertEquals(INTER, config.chatPanel!!.styling!!.fonts!!.bodyFont)
        assertTrue(logs.isEmpty())
    }

    @Test
    fun registerFontName_notFound_warnsAndKeepsThePreviousFont() {
        ConfigConverter.registerFont("Fallback", BRAND_SERIF)
        val registered = ConfigConverter.registerFontName("Fallback", "no_such_font") { 0 }
        assertFalse(registered)
        assertEquals(BRAND_SERIF, ConfigConverter.getFontResource("Fallback"))
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("no_such_font"))

        assertFalse(ConfigConverter.registerFontName("Unset", "missing") { 0 })
        assertNull(ConfigConverter.getFontResource("Unset"))
    }

    @Test
    fun registerFontName_blankName_isNotLookedUp() {
        assertFalse(ConfigConverter.registerFontName("Blank", " ") { error("must not be looked up") })
        assertNull(ConfigConverter.getFontResource("Blank"))
    }

    @Test
    fun configFont_unregisteredName_warnsAndKeepsTheDefault_likeIos() {
        val config = decode("chatPanel" to mapOf("styling" to mapOf("fonts" to mapOf(
            "bodyFont" to "BrandSans",
            "headlineFont" to "NotRegistered",
            "footnoteFont" to " ",
        ))))
        val fonts = config.chatPanel!!.styling!!.fonts!!
        assertEquals(BRAND_SANS, fonts.bodyFont)
        assertNull(fonts.headlineFont)
        assertNull(fonts.footnoteFont)
        assertNull(fonts.menuItemFont)
        // One warning, naming the key and the value; blank and absent names are not warned about
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("fonts.headlineFont"))
        assertTrue(logs.single().contains("\"NotRegistered\""))
    }

    // ---------- enums & numbers ----------

    @Test
    fun enums_unknownAreDropped_knownAreCaseInsensitive() {
        val config = decode("chatPanel" to mapOf("styling" to mapOf("pace" to "ludicrous", "avatarShape" to "SQUARED", "buttons" to mapOf("variant" to "Bullet"))))
        val styling = config.chatPanel!!.styling!!
        assertNull(styling.pace)
        assertEquals(AvatarShape.SQUARED, styling.avatarShape)
        assertEquals(ButtonType.BULLET, styling.buttons!!.variant)
        val out = roundTrip(config)
        assertNull(out.at("chatPanel", "styling", "pace"))
        assertEquals("squared", out.at("chatPanel", "styling", "avatarShape"))
        assertEquals("bullet", out.at("chatPanel", "styling", "buttons", "variant"))
    }

    @Test
    fun intFields_areNumbersInOutput_fractionsTruncatedOnInput() {
        val config = decode("chatPanel" to mapOf("settings" to mapOf("fileExpirationSeconds" to 3600, "startTriggerActionId" to 1.9)))
        assertEquals(3600, config.chatPanel!!.settings!!.fileExpirationSeconds)
        assertEquals(1, config.chatPanel!!.settings!!.startTriggerActionId) // CURRENT: silent truncation

        val settings = ConfigConverter.toWritableMap(config).getMap("chatPanel")!!.getMap("settings")!!
        assertEquals(ReadableType.Number, settings.getType("fileExpirationSeconds"))
        assertEquals(3600.0, settings.getDouble("fileExpirationSeconds"), 0.0)
        assertEquals(1.0, settings.getDouble("startTriggerActionId"), 0.0)
    }

    companion object {
        private const val BRAND_SANS = 0x7f090001
        private const val BRAND_SERIF = 0x7f090002
        private const val INTER = 0x7f090003

        /** src/types/Config.ts `Messages`. */
        val TS_MESSAGE_KEYS = setOf(
            "back", "closeWindow", "composeCharactersUsed", "composePlaceholder", "deleteConversation",
            "downloadConversation", "feedbackPlaceholder", "feedbackPrompt", "feedbackThumbsDown", "feedbackThumbsUp",
            "filterSelect", "headerText", "loggedIn", "messageThumbsDown", "messageThumbsUp", "minimizeWindow",
            "openMenu", "opensInNewTab", "privacyPolicy", "submitFeedback", "submitMessage", "textTooLong",
            "uploadFile", "uploadFileError", "uploadFileProgress", "uploadFileSuccess", "chatServiceUnavailable",
            "retry", "generatedByAiDisclaimer",
        )

        /**
         * Every key of src/types/Config.ts `ChatPanel`. Colours are given in the canonical JS format
         * (#RRGGBB, or #RRGGBBAA when translucent; uppercase) so the round-trip can be compared
         * string-for-string.
         */
        val FULL_CHAT_PANEL: Map<String, Any?> = mapOf(
            "header" to mapOf(
                "title" to "Kundeservice",
                "hideMinimizeButton" to true,
                "hideMenuButton" to false,
                "filters" to mapOf(
                    "filterValues" to listOf("customer-x", "premium"),
                    "options" to listOf(
                        mapOf("id" to 1, "title" to "Privat", "values" to listOf("private")),
                        mapOf("id" to 2, "title" to "Bedrift", "values" to emptyList<String>()),
                    ),
                ),
            ),
            "styling" to mapOf(
                "pace" to "fast",
                "avatarShape" to "squared",
                "hideAvatar" to false,
                "primaryColor" to "#112233",
                "contrastColor" to "#FFFFFF",
                "panelBackgroundColor" to "#F5F5F5",
                "secureChatBannerBackgroundColor" to "#003366",
                "secureChatBannerTextColor" to "#FFFFFE",
                "chatBubbles" to mapOf(
                    "userBackgroundColor" to "#0055AA",
                    "userTextColor" to "#FFFFFF",
                    "vaBackgroundColor" to "#EEEEEE",
                    "vaTextColor" to "#111111",
                    "typingDotColor" to "#999999",
                    "typingBackgroundColor" to "#00000080",
                ),
                "buttons" to mapOf(
                    "backgroundColor" to "#0055AA",
                    "focusBackgroundColor" to "#003377",
                    "focusTextColor" to "#FFFF00",
                    "textColor" to "#FFFFFF",
                    "multiline" to true,
                    "variant" to "bullet",
                ),
                "composer" to mapOf(
                    "hide" to false,
                    "composeLengthColor" to "#010101",
                    "fileUploadButtonColor" to "#020202",
                    "frameBackgroundColor" to "#030303",
                    "sendButtonColor" to "#040404",
                    "sendButtonDisabledColor" to "#050505",
                    "textareaBackgroundColor" to "#060606",
                    "textareaBorderColor" to "#070707",
                    "textareaFocusBorderColor" to "#080808",
                    "textareaFocusOutlineColor" to "#090909",
                    "textareaTextColor" to "#0A0A0A",
                    "textareaPlaceholderTextColor" to "#0B0B0B",
                    "topBorderColor" to "#0C0C0C",
                    "topBorderFocusColor" to "#0D0D0D",
                ),
                "messageFeedback" to mapOf("hide" to false, "outlineColor" to "#0E0E0E", "selectedColor" to "#0F0F0F"),
                "fonts" to mapOf(
                    "bodyFont" to "BrandSans",
                    "headlineFont" to "BrandSerif",
                    "footnoteFont" to "BrandSans",
                    "menuItemFont" to "BrandSerif",
                ),
            ),
            "settings" to mapOf(
                "authStartTriggerActionId" to 3001,
                "contextTopicIntentId" to Int.MAX_VALUE,
                "conversationId" to "conv-123",
                "customPayload" to mapOf(
                    "tenant" to "customer-x",
                    "count" to 5,
                    "score" to 1.5,
                    "bigId" to 12_345_678_901L,
                    "nothing" to null,
                    "nested" to mapOf("flag" to true, "list" to listOf(1, "a", null)),
                ),
                "fileUploadServiceEndpointUrl" to "https://upload.example.com",
                "fileExpirationSeconds" to 86_400,
                "messageFeedbackOnFirstAction" to true,
                "rememberConversation" to true,
                "rememberConversationExpirationDuration" to "1h",
                "removeRememberedConversationOnChatPanelClose" to false,
                "requestFeedback" to false,
                "showLinkClickAsChatBubble" to true,
                "skill" to "billing",
                "startLanguage" to "nb-NO",
                "startNewConversationOnResumeFailure" to true,
                "startTriggerActionId" to 42,
                "triggerActionOnResume" to false,
                "userToken" to "user-token-placeholder",
                "skipWelcomeMessage" to true,
                "aiGeneratedContentLabelEnabled" to true,
            ),
        )
    }
}
