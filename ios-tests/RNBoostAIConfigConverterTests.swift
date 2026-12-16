//
//  RNBoostAIConfigConverterTests.swift
//  boostai-react-native Unit Tests
//
//  Covers:
//    RNBoostAIConfigConverter.chatConfig(from: [String: Any]) throws -> ChatConfig   (setCustomConfig)
//    RNBoostAIConfigConverter.configToDictionary(_: ChatConfig?) -> [String: Any]    (getConfig / onConfigReceived)
//    RNBoostAIConfigConverter.colorToHex(_: UIColor) -> String
//  Contract source: src/types/Config.ts.
//

import UIKit
import XCTest
import BoostAI
@testable import boostai_react_native

final class RNBoostAIConfigConverterTests: XCTestCase {

    // MARK: - Fixtures

    /// JS key, SDK `Messages` CodingKey, SDK property. Excludes `chatServiceUnavailable` and `retry`,
    /// which have no CodingKey in SDK 1.3.5 and are applied by the converter after decoding.
    private static let decodableMessageKeys: [(js: String, sdk: String, keyPath: KeyPath<Messages, String>)] = [
        ("back", "back", \.back),
        ("closeWindow", "close.window", \.closeWindow),
        ("composeCharactersUsed", "compose.characters.used", \.composeCharactersUsed),
        ("composePlaceholder", "compose.placeholder", \.composePlaceholder),
        ("deleteConversation", "delete.conversation", \.deleteConversation),
        ("downloadConversation", "download.conversation", \.downloadConversation),
        ("feedbackPlaceholder", "feedback.placeholder", \.feedbackPlaceholder),
        ("feedbackPrompt", "feedback.prompt", \.feedbackPrompt),
        ("feedbackThumbsDown", "feedback.thumbs.down", \.feedbackThumbsDown),
        ("feedbackThumbsUp", "feedback.thumbs.up", \.feedbackThumbsUp),
        ("filterSelect", "filter.select", \.filterSelect),
        ("headerText", "header.text", \.headerText),
        ("loggedIn", "logged.in", \.loggedIn),
        ("messageThumbsDown", "message.thumbs.down", \.messageThumbsDown),
        ("messageThumbsUp", "message.thumbs.up", \.messageThumbsUp),
        ("minimizeWindow", "minimize.window", \.minimizeWindow),
        ("openMenu", "open.menu", \.openMenu),
        ("opensInNewTab", "opens.in.new.tab", \.opensInNewTab),
        ("privacyPolicy", "privacy.policy", \.privacyPolicy),
        ("submitFeedback", "submit.feedback", \.submitFeedback),
        ("submitMessage", "submit.message", \.submitMessage),
        ("textTooLong", "text.too.long", \.textTooLong),
        ("uploadFile", "upload.file", \.uploadFile),
        ("uploadFileError", "upload.file.error", \.uploadFileError),
        ("uploadFileProgress", "upload.file.progress", \.uploadFileProgress),
        ("uploadFileSuccess", "upload.file.success", \.uploadFileSuccess),
        ("generatedByAiDisclaimer", "generated.by.ai.disclaimer", \.generatedByAiDisclaimer),
    ]

    /// Every key of the TS `Messages` type, each with a distinct value.
    private static func allJSMessages(_ prefix: String) -> [String: Any] {
        var messages: [String: Any] = [:]
        for entry in decodableMessageKeys { messages[entry.js] = "\(prefix): \(entry.js)" }
        messages["chatServiceUnavailable"] = "\(prefix): chatServiceUnavailable"
        messages["retry"] = "\(prefix): retry"
        return messages
    }

    private static let header: [String: Any] = [
        "title": "Kundeservice",
        "hideMinimizeButton": true,
        "hideMenuButton": false,
        "filters": [
            "filterValues": ["customer-x"],
            "options": [
                ["id": 1, "title": "Private", "values": ["private"]],
                ["id": 2, "title": "Business", "values": ["business", "sme"]],
            ],
        ],
    ]

    /// Colors are given in the format the converter emits (`#RRGGBB` opaque, `#RRGGBBAA` otherwise), so
    /// string equality is a lossless round-trip. Each color is distinct to catch swapped fields.
    private static let styling: [String: Any] = [
        "pace": "fast",
        "avatarShape": "squared",
        "hideAvatar": false,
        "primaryColor": "#552A55",
        "contrastColor": "#FFFFFF",
        "panelBackgroundColor": "#F2F2F2",
        "secureChatBannerBackgroundColor": "#00000080",
        "secureChatBannerTextColor": "#11223344",
        "secureChatBannerShadowColor": "#55667788",
        "chatBubbles": [
            "userBackgroundColor": "#EDE5ED",
            "userTextColor": "#363636",
            "vaBackgroundColor": "#F3F3F3",
            "vaTextColor": "#373737",
            "typingDotColor": "#AA00AA",
            "typingBackgroundColor": "#EEEEEE80",
        ],
        "buttons": [
            "backgroundColor": "#552A56",
            "textColor": "#FFFFFE",
            "multiline": true,
            "variant": "bullet",
        ],
        "composer": [
            "hide": false,
            "composeLengthColor": "#808080",
            "fileUploadButtonColor": "#552A57",
            "frameBackgroundColor": "#FAFAFA",
            "sendButtonColor": "#552A58",
            "sendButtonDisabledColor": "#CCCCCC",
            "textareaBackgroundColor": "#FFFFFD",
            "textareaBorderColor": "#DDDDDD",
            "textareaFocusBorderColor": "#552A59",
            "textareaFocusOutlineColor": "#552A5A",
            "textareaTextColor": "#363637",
            "textareaPlaceholderTextColor": "#999999",
            "topBorderColor": "#E0E0E0",
            "topBorderFocusColor": "#552A5B",
        ],
        "messageFeedback": [
            "hide": true,
            "outlineColor": "#AAAAAA",
            "selectedColor": "#552A5C",
        ],
    ]

    private static let customPayload: [String: Any] = [
        "orderId": 12345,
        "amount": 99.5,
        "vip": true,
        "tags": ["a", "b"],
        "nested": ["market": "NO", "tier": 2],
    ]

    private static let settings: [String: Any] = [
        "authStartTriggerActionId": 3001,
        "contextTopicIntentId": 4002,
        "conversationId": "conv-abc",
        "customPayload": customPayload,
        "fileUploadServiceEndpointUrl": "https://upload.example.com/files",
        "fileExpirationSeconds": 86400,
        "messageFeedbackOnFirstAction": true,
        "rememberConversation": true,
        "rememberConversationExpirationDuration": "P1D",
        "removeRememberedConversationOnChatPanelClose": false,
        "requestFeedback": false,
        "showLinkClickAsChatBubble": true,
        "skill": "billing",
        "startLanguage": "nb-NO",
        "startNewConversationOnResumeFailure": true,
        "startTriggerActionId": 1234,
        "triggerActionOnResume": false,
        "userToken": "test-user-token",
        "skipWelcomeMessage": true,
        "aiGeneratedContentLabelEnabled": true,
    ]

    /// Every supported key of the TS `ChatConfig`, two languages.
    private static func fullConfig() -> [String: Any] {
        [
            "messages": ["en-US": allJSMessages("en"), "nb-NO": allJSMessages("nb")],
            "chatPanel": ["header": header, "styling": styling, "settings": settings],
        ]
    }

    private func roundTrip(_ dict: [String: Any]) throws -> [String: Any] {
        let config = try RNBoostAIConfigConverter.chatConfig(from: dict)
        return RNBoostAIConfigConverter.configToDictionary(config)
    }

    // MARK: - Messages: camelCase <-> dotted keys

    func testDecodeMapsCamelCaseMessageKeysToSDKFields() throws {
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["messages": ["en-US": Self.allJSMessages("en")]])
        let messages = try XCTUnwrap(config.messages?.languages["en-US"])
        for entry in Self.decodableMessageKeys {
            XCTAssertEqual(messages[keyPath: entry.keyPath], "en: \(entry.js)", entry.js)
        }
    }

    func testDecodeStillAcceptsSDKDottedMessageKeys() throws {
        var dotted: [String: Any] = [:]
        for entry in Self.decodableMessageKeys { dotted[entry.sdk] = "dotted: \(entry.js)" }
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["messages": ["nb-NO": dotted]])
        let messages = try XCTUnwrap(config.messages?.languages["nb-NO"])
        for entry in Self.decodableMessageKeys {
            XCTAssertEqual(messages[keyPath: entry.keyPath], "dotted: \(entry.js)", entry.sdk)
        }
    }

    func testMessagesWithoutSDKCodingKeyAreApplied() throws {
        // `chatServiceUnavailable` and `retry` are in the TS Messages type, but SDK 1.3.5's
        // `Messages.CodingKeys` omits them; the converter assigns them after decoding.
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["messages": ["en-US": [
            "chatServiceUnavailable": "Nede", "retry": "Prøv igjen",
        ]]])
        let messages = try XCTUnwrap(config.messages?.languages["en-US"])
        XCTAssertEqual(messages.chatServiceUnavailable, "Nede")
        XCTAssertEqual(messages.retry, "Prøv igjen")
        XCTAssertEqual(messages.back, "Back", "unspecified keys keep the SDK defaults")
    }

    func testReadBackOfServerConfigEmitsCamelCaseOnly() throws {
        // As the backend delivers it: dot-separated message keys.
        let config = try decodeServerConfig("""
        { "messages": { "en-US": { "close.window": "Close it", "compose.placeholder": "Ask me",
                                   "generated.by.ai.disclaimer": "AI wrote this" } },
          "chatPanel": { "header": { "title": "Bot" } } }
        """)
        let out = RNBoostAIConfigConverter.configToDictionary(config)

        XCTAssertEqual(dig(out, "messages", "en-US", "closeWindow") as? String, "Close it")
        XCTAssertEqual(dig(out, "messages", "en-US", "composePlaceholder") as? String, "Ask me")
        XCTAssertEqual(dig(out, "messages", "en-US", "generatedByAiDisclaimer") as? String, "AI wrote this")
        XCTAssertEqual(allKeys(in: out).filter { $0.contains(".") }, [], "read-back must not leak SDK dotted keys")
    }

    func testReadBackEmitsEveryTSMessagesKey() throws {
        let out = try roundTrip(["messages": ["en-US": ["back": "Tilbake"]]])
        let keys = Set((dig(out, "messages", "en-US") as? [String: Any] ?? [:]).keys)
        XCTAssertEqual(keys, Set(Self.allJSMessages("en").keys), "SDK defaults fill every key; none may be missing or extra")
        XCTAssertEqual(dig(out, "messages", "en-US", "back") as? String, "Tilbake")
    }

    // MARK: - Customer regression (filterValues + startLanguage from the custom config)

    func testFilterValuesAndStartLanguageDecodeFromCustomConfig() throws {
        // The exact shape the Boost customer passed to setCustomConfig. Both values must reach the
        // ChatConfig: the module reads them for headless start()/resume() and ChatBackend.filterValues.
        let dict: [String: Any] = ["chatPanel": [
            "header": ["filters": ["filterValues": ["customer-x"]]],
            "settings": ["startLanguage": "nb-NO"],
        ]]
        let config = try RNBoostAIConfigConverter.chatConfig(from: dict)

        XCTAssertEqual(config.chatPanel?.header?.filters?.filterValues, ["customer-x"])
        XCTAssertNil(config.chatPanel?.header?.filters?.options)
        XCTAssertEqual(config.chatPanel?.settings?.startLanguage, "nb-NO")

        let out = RNBoostAIConfigConverter.configToDictionary(config)
        assertJSONEqual(dig(out, "chatPanel", "header"), ["filters": ["filterValues": ["customer-x"]]] as [String: Any],
                        path: "header")
        assertJSONEqual(dig(out, "chatPanel", "settings"), ["startLanguage": "nb-NO"] as [String: Any], path: "settings")
    }

    func testEmptyFilterValuesStayEmptyNotNil() throws {
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["header": ["filters": ["filterValues": []]]]])
        XCTAssertEqual(config.chatPanel?.header?.filters?.filterValues, [])
        let out = RNBoostAIConfigConverter.configToDictionary(config)
        XCTAssertEqual(dig(out, "chatPanel", "header", "filters", "filterValues") as? [String], [])
    }

    // MARK: - Colors

    func testColorDecodeAcceptsRRGGBBAndRRGGBBAA() throws {
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["styling": [
            "primaryColor": "#336699",
            "contrastColor": "#33669980",
            "panelBackgroundColor": "#aabbcc",
        ]]])
        XCTAssertEqual(rgba(config.chatPanel?.styling?.primaryColor), [0x33, 0x66, 0x99, 0xFF])
        // CSS order: 8 digits are RRGGBBAA (the SDK's parser; Android converts on its side).
        XCTAssertEqual(rgba(config.chatPanel?.styling?.contrastColor), [0x33, 0x66, 0x99, 0x80])
        XCTAssertEqual(rgba(config.chatPanel?.styling?.panelBackgroundColor), [0xAA, 0xBB, 0xCC, 0xFF], "lowercase hex")
    }

    func testInvalidColorsAreDroppedAndTheRestOfTheConfigApplies() throws {
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": [
            "header": ["title": "Still here"],
            "styling": [
                "primaryColor": "red",
                "contrastColor": "#FFFFF",
                "panelBackgroundColor": "#GGGGGG",
                "secureChatBannerBackgroundColor": "336699",
                "secureChatBannerTextColor": "#1234567",
                // A non-string colour would make the SDK's HexColor decoder throw; it must be dropped.
                "secureChatBannerShadowColor": 0x336699,
                "pace": "slow",
                "chatBubbles": ["userBackgroundColor": "rgb(1,2,3)", "userTextColor": "#010203"],
                "composer": ["sendButtonColor": true, "topBorderColor": "#0A0B0C"],
            ],
        ]])
        let styling = try XCTUnwrap(config.chatPanel?.styling)
        XCTAssertNil(styling.primaryColor)
        XCTAssertNil(styling.contrastColor, "5 digits")
        XCTAssertNil(styling.panelBackgroundColor)
        XCTAssertNil(styling.secureChatBannerBackgroundColor, "missing #")
        XCTAssertNil(styling.secureChatBannerTextColor, "7 digits")
        XCTAssertNil(styling.secureChatBannerShadowColor, "number")
        XCTAssertNil(styling.chatBubbles?.userBackgroundColor)
        XCTAssertNil(styling.composer?.sendButtonColor)

        XCTAssertEqual(styling.pace, .slow)
        XCTAssertEqual(rgba(styling.chatBubbles?.userTextColor), [1, 2, 3, 255], "valid sibling in a nested section survives")
        XCTAssertEqual(rgba(styling.composer?.topBorderColor), [10, 11, 12, 255])
        XCTAssertEqual(config.chatPanel?.header?.title, "Still here")

        let out = RNBoostAIConfigConverter.configToDictionary(config)
        assertJSONEqual(dig(out, "chatPanel", "styling"), [
            "pace": "slow",
            "chatBubbles": ["userTextColor": "#010203"],
            "composer": ["topBorderColor": "#0A0B0C"],
        ] as [String: Any], path: "styling")
    }

    func testNullColorIsTreatedAsUnset() throws {
        // JS `null` arrives as NSNull; it is not an invalid colour, just "not set".
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["styling": [
            "primaryColor": NSNull(), "contrastColor": "#000000",
        ]]])
        XCTAssertNil(config.chatPanel?.styling?.primaryColor)
        XCTAssertEqual(rgba(config.chatPanel?.styling?.contrastColor), [0, 0, 0, 255])
    }

    func testColorDroppingDoesNotTouchCustomPayload() throws {
        // Regression: the invalid-colour filter must not touch the free-form `settings.customPayload`
        // (a customer key like `favouriteColor: "blue"` was silently dropped before it reached the bot).
        let payload: [String: Any] = ["favouriteColor": "blue", "plan": "gold"]
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["settings": ["customPayload": payload]]])
        let out = RNBoostAIConfigConverter.configToDictionary(config)
        XCTAssertEqual(dig(out, "chatPanel", "settings", "customPayload", "plan") as? String, "gold")
        assertJSONEqual(dig(out, "chatPanel", "settings", "customPayload"), payload, path: "customPayload")
    }

    func testColorToHexFormat() {
        XCTAssertEqual(RNBoostAIConfigConverter.colorToHex(color("#552A55")!), "#552A55")
        XCTAssertEqual(RNBoostAIConfigConverter.colorToHex(color("#552A55FF")!), "#552A55", "opaque RRGGBBAA collapses to RRGGBB")
        XCTAssertEqual(RNBoostAIConfigConverter.colorToHex(color("#552A5580")!), "#552A5580")
        XCTAssertEqual(RNBoostAIConfigConverter.colorToHex(color("#00000000")!), "#00000000")
        XCTAssertEqual(RNBoostAIConfigConverter.colorToHex(UIColor(white: 1, alpha: 1)), "#FFFFFF", "grayscale color space")
        XCTAssertEqual(RNBoostAIConfigConverter.colorToHex(UIColor(red: 1, green: 0, blue: 0, alpha: 0.5)), "#FF000080")
    }

    func testColorHexRoundTripIsExactForEveryChannelValue() {
        for value in 0...255 {
            let hex = String(format: "#%02X%02X%02X%02X", value, 255 - value, value / 2, value)
            let back = RNBoostAIConfigConverter.colorToHex(color(hex)!)
            XCTAssertEqual(rgba(color(back)), rgba(color(hex)), hex)
        }
    }

    // MARK: - Round-trip: dict -> ChatConfig -> dict

    func testRoundTripHeader() throws {
        let out = try roundTrip(["chatPanel": ["header": Self.header]])
        assertJSONEqual(dig(out, "chatPanel", "header"), Self.header, path: "header")
    }

    func testRoundTripStyling() throws {
        let out = try roundTrip(["chatPanel": ["styling": Self.styling]])
        assertJSONEqual(dig(out, "chatPanel", "styling"), Self.styling, path: "styling")
    }

    func testRoundTripSettingsKeepsNumberKinds() throws {
        let out = try roundTrip(["chatPanel": ["settings": Self.settings]])
        assertJSONEqual(dig(out, "chatPanel", "settings"), Self.settings, path: "settings")
        XCTAssertEqual(numberKind(dig(out, "chatPanel", "settings", "customPayload", "orderId")), .integer)
        XCTAssertEqual(numberKind(dig(out, "chatPanel", "settings", "customPayload", "amount")), .float)
        XCTAssertEqual(numberKind(dig(out, "chatPanel", "settings", "customPayload", "vip")), .bool)
    }

    func testRoundTripMessagesIsLosslessForEveryTSKey() throws {
        let out = try roundTrip(["messages": ["en-US": Self.allJSMessages("en")]])
        assertJSONEqual(dig(out, "messages", "en-US"), Self.allJSMessages("en"), path: "messages.en-US")
    }

    func testRoundTripFullConfigIsLossless() throws {
        let out = try roundTrip(Self.fullConfig())
        assertJSONEqual(out, Self.fullConfig())
        XCTAssertEqual(allKeys(in: out).filter { $0.contains(".") }, [])
    }

    func testGetConfigOutputIsAcceptedBySetCustomConfigLosslessly() throws {
        // `getConfig()` reads back the server config (decoded by the SDK from dotted message keys);
        // `setCustomConfig(await getConfig())` must accept it and change nothing.
        let server = try decodeServerConfig("""
        {
          "messages": {
            "en-US": { "back": "Back", "close.window": "Close", "compose.placeholder": "Type here",
                       "header.text": "Bot", "generated.by.ai.disclaimer": "AI", "upload.file.error": "Failed" },
            "nb-NO": { "back": "Tilbake", "close.window": "Lukk", "logged.in": "Sikker chat" }
          },
          "chatPanel": {
            "header": { "title": "Kundeservice", "hideMinimizeButton": false, "hideMenuButton": true,
                        "filters": { "filterValues": ["private"],
                                     "options": [ { "id": 1, "title": "Private", "values": ["private"] },
                                                  { "id": 2, "title": "Business", "values": ["business"] } ] } },
            "styling": {
              "pace": "normal", "avatarShape": "rounded", "hideAvatar": false,
              "primaryColor": "#552a55", "contrastColor": "#ffffff", "panelBackgroundColor": "#F2F2F280",
              "secureChatBannerBackgroundColor": "#000000", "secureChatBannerTextColor": "#FFFFFF",
              "chatBubbles": { "userBackgroundColor": "#552A55", "userTextColor": "#FFFFFF",
                               "vaBackgroundColor": "#F3F3F3", "vaTextColor": "#363636",
                               "typingDotColor": "#552A55", "typingBackgroundColor": "#F3F3F3" },
              "buttons": { "backgroundColor": "#552A55", "textColor": "#FFFFFF", "variant": "button", "multiline": false },
              "composer": { "hide": false, "composeLengthColor": "#808080", "sendButtonColor": "#552A55",
                            "textareaBorderColor": "#CCCCCC", "topBorderFocusColor": "#552A55" },
              "messageFeedback": { "hide": false, "outlineColor": "#AAAAAA", "selectedColor": "#552A55" }
            },
            "settings": {
              "conversationId": null, "fileExpirationSeconds": 3600, "messageFeedbackOnFirstAction": false,
              "rememberConversation": true, "requestFeedback": true, "showLinkClickAsChatBubble": false,
              "startLanguage": "en-US", "startTriggerActionId": 1001, "skipWelcomeMessage": false,
              "aiGeneratedContentLabelEnabled": true, "customPayload": { "source": "app", "weight": 1.5 }
            }
          }
        }
        """)
        let fromGetConfig = RNBoostAIConfigConverter.configToDictionary(server)
        XCTAssertEqual(dig(fromGetConfig, "chatPanel", "styling", "primaryColor") as? String, "#552A55")
        XCTAssertEqual(dig(fromGetConfig, "chatPanel", "styling", "panelBackgroundColor") as? String, "#F2F2F280")
        XCTAssertEqual(dig(fromGetConfig, "messages", "nb-NO", "loggedIn") as? String, "Sikker chat")
        XCTAssertNil(dig(fromGetConfig, "chatPanel", "settings", "conversationId"), "null stays absent")

        let afterSetCustomConfig = try roundTrip(fromGetConfig)
        assertJSONEqual(afterSetCustomConfig, fromGetConfig)
    }

    // MARK: - Fonts (PostScript names)

    func testFontsDecodeFromPostScriptNamesAtSDKDefaultSizes() throws {
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["styling": [
            "fonts": ["bodyFont": "HelveticaNeue-Bold", "headlineFont": "Georgia-Bold",
                      "footnoteFont": "Courier", "menuItemFont": "HelveticaNeue-Italic"],
            "primaryColor": "#010101",
        ]]])
        let fonts = try XCTUnwrap(config.chatPanel?.styling?.fonts)
        typealias Defaults = ChatConfig.Defaults.Styling.Fonts
        XCTAssertEqual(fonts.bodyFont?.fontName, "HelveticaNeue-Bold")
        XCTAssertEqual(fonts.bodyFont?.pointSize, Defaults.bodyFont.pointSize)
        XCTAssertEqual(fonts.headlineFont?.fontName, "Georgia-Bold")
        XCTAssertEqual(fonts.headlineFont?.pointSize, Defaults.headlineFont.pointSize)
        XCTAssertEqual(fonts.footnoteFont?.fontName, "Courier")
        XCTAssertEqual(fonts.footnoteFont?.pointSize, Defaults.footnoteFont.pointSize)
        XCTAssertEqual(fonts.menuItemFont?.fontName, "HelveticaNeue-Italic")
        XCTAssertEqual(fonts.menuItemFont?.pointSize, Defaults.menuItemFont.pointSize)
        XCTAssertNotEqual(Defaults.footnoteFont.pointSize, Defaults.menuItemFont.pointSize,
                          "sizes come from the matching text style, not one shared size")
        XCTAssertEqual(rgba(config.chatPanel?.styling?.primaryColor), [1, 1, 1, 255], "rest of styling still applies")
    }

    func testUnknownFontNameKeepsSDKDefaultWithoutFailingTheConfig() throws {
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["styling": [
            "fonts": ["bodyFont": "NoSuchFont-Regular", "headlineFont": "HelveticaNeue-Bold",
                      "footnoteFont": 12, "menuItemFont": NSNull()],
        ]]])
        let fonts = try XCTUnwrap(config.chatPanel?.styling?.fonts)
        XCTAssertNil(fonts.bodyFont, "nil = the SDK falls back to ChatConfig.Defaults")
        XCTAssertEqual(fonts.headlineFont?.fontName, "HelveticaNeue-Bold")
        XCTAssertNil(fonts.footnoteFont)
        XCTAssertNil(fonts.menuItemFont)
    }

    func testOnlyUnknownFontsLeaveFontsUnset() throws {
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["styling": [
            "fonts": ["bodyFont": "NoSuchFont-Regular"], "hideAvatar": true,
        ]]])
        XCTAssertNil(config.chatPanel?.styling?.fonts)
        XCTAssertEqual(config.chatPanel?.styling?.hideAvatar, true)
        XCTAssertNil(dig(RNBoostAIConfigConverter.configToDictionary(config), "chatPanel", "styling", "fonts"))
    }

    func testFontsReadBackAsPostScriptNamesAndRoundTrip() throws {
        let fonts: [String: Any] = ["bodyFont": "HelveticaNeue-Bold", "menuItemFont": "Courier"]
        let out = try roundTrip(["chatPanel": ["styling": ["fonts": fonts]]])
        assertJSONEqual(dig(out, "chatPanel", "styling", "fonts"), fonts, path: "fonts")
    }

    func testServerConfigHasNoFonts() throws {
        // The SDK never decodes fonts, so getConfig() on a server config emits no `fonts` key.
        let server = try decodeServerConfig(##"{ "chatPanel": { "styling": { "primaryColor": "#552a55" } } }"##)
        XCTAssertNil(dig(RNBoostAIConfigConverter.configToDictionary(server), "chatPanel", "styling", "fonts"))
    }

    func testButtonFocusColorsAreIgnoredWithoutFailing() throws {
        // SDK 1.3.5 `Buttons` has no focusBackgroundColor/focusTextColor (Android does). iOS cannot
        // honour them; it must at least not reject the config.
        let out = try roundTrip(["chatPanel": ["styling": ["buttons": [
            "backgroundColor": "#552A56", "focusBackgroundColor": "#330033", "focusTextColor": "#FEFEFE",
        ]]]])
        assertJSONEqual(dig(out, "chatPanel", "styling", "buttons"), ["backgroundColor": "#552A56"], path: "buttons")
    }

    // MARK: - Number and type handling

    func testBridgeDoublesDecodeIntoIntFields() throws {
        // The RN bridge can hand over integral JS numbers as doubles. JSONSerialization writes 1234.0 as
        // `1234`, so Int fields must still decode and read back as integers.
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["settings": [
            "startTriggerActionId": NSNumber(value: 1234.0),
            "fileExpirationSeconds": NSNumber(value: 86400.0),
        ]]])
        XCTAssertEqual(config.chatPanel?.settings?.startTriggerActionId, 1234)
        let out = RNBoostAIConfigConverter.configToDictionary(config)
        XCTAssertEqual(numberKind(dig(out, "chatPanel", "settings", "startTriggerActionId")), .integer)
        XCTAssertEqual(numberKind(dig(out, "chatPanel", "settings", "fileExpirationSeconds")), .integer)
    }

    func testWrongValueTypeThrows() {
        // The module turns this into a CONFIG_ERROR rejection.
        XCTAssertThrowsError(try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["settings": [
            "startTriggerActionId": "not-a-number",
        ]]]))
        XCTAssertThrowsError(try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["styling": [
            "hideAvatar": "yes",
        ]]]))
    }

    func testShorthandColorsAreExpanded() throws {
        // Android's ColorConverter accepts the CSS shorthands; the SDK's parser only reads 6/8 digits.
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["styling": [
            "primaryColor": "#F00",
            "contrastColor": "#0f08",
            "chatBubbles": ["userTextColor": "#123"],
        ]]])
        let styling = try XCTUnwrap(config.chatPanel?.styling)
        XCTAssertEqual(rgba(styling.primaryColor), [0xFF, 0x00, 0x00, 0xFF])
        XCTAssertEqual(rgba(styling.contrastColor), [0x00, 0xFF, 0x00, 0x88], "#RGBA, lowercase")
        XCTAssertEqual(rgba(styling.chatBubbles?.userTextColor), [0x11, 0x22, 0x33, 0xFF], "nested section")

        let out = RNBoostAIConfigConverter.configToDictionary(config)
        XCTAssertEqual(dig(out, "chatPanel", "styling", "primaryColor") as? String, "#FF0000", "read back in long form")
        XCTAssertEqual(dig(out, "chatPanel", "styling", "contrastColor") as? String, "#00FF0088")
    }

    func testNormalizedColor() {
        XCTAssertEqual(RNBoostAIConfigConverter.normalizedColor("#abc"), "#aabbcc")
        XCTAssertEqual(RNBoostAIConfigConverter.normalizedColor("#ABCD"), "#AABBCCDD")
        XCTAssertEqual(RNBoostAIConfigConverter.normalizedColor("#A1B2C3"), "#A1B2C3")
        XCTAssertEqual(RNBoostAIConfigConverter.normalizedColor("#A1B2C3D4"), "#A1B2C3D4")
        for invalid: Any in ["#AB", "#ABCDE", "#ABCDEFG", "ABC", "#GGG", "", 0xABC, NSNull()] {
            XCTAssertNil(RNBoostAIConfigConverter.normalizedColor(invalid), String(describing: invalid))
        }
    }

    func testEnumValuesAreCaseInsensitive() throws {
        // Android parses enums with `valueOf(value.uppercase())`; the SDK's decoders are case-sensitive.
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["styling": [
            "pace": "FAST", "avatarShape": "Squared",
            "buttons": ["variant": "BULLET"],
        ]]])
        XCTAssertEqual(config.chatPanel?.styling?.pace, .fast)
        XCTAssertEqual(config.chatPanel?.styling?.avatarShape, .squared)
        XCTAssertEqual(config.chatPanel?.styling?.buttons?.variant, .bullet)
        let out = RNBoostAIConfigConverter.configToDictionary(config)
        XCTAssertEqual(dig(out, "chatPanel", "styling", "pace") as? String, "fast")
        XCTAssertEqual(dig(out, "chatPanel", "styling", "buttons", "variant") as? String, "bullet")
    }

    func testUnknownEnumValuesAreUnset() throws {
        // Like Android (unknown → null): the field is left unset, so the server config / SDK default
        // applies. The SDK's own decoder would set a fixed fallback (.normal/.rounded/.button) that
        // overrides the server config. Non-string values would make the SDK throw; dropped too.
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["styling": [
            "pace": "warp-speed", "avatarShape": "hexagon", "hideAvatar": true,
            "buttons": ["variant": 3, "multiline": true],
        ]]])
        let styling = try XCTUnwrap(config.chatPanel?.styling)
        XCTAssertNil(styling.pace)
        XCTAssertNil(styling.avatarShape)
        XCTAssertNil(styling.buttons?.variant)
        XCTAssertEqual(styling.hideAvatar, true, "siblings survive")
        XCTAssertEqual(styling.buttons?.multiline, true)
    }

    func testNormalizeEnumsLeavesOtherKeysAndNullsAlone() {
        let input: [String: Any] = ["styling": ["pace": NSNull(), "primaryColor": "#FFFFFF"], "header": ["title": "FAST"]]
        assertJSONEqual(RNBoostAIConfigConverter.normalizeEnums(input), input, path: "chatPanel")
        assertJSONEqual(RNBoostAIConfigConverter.normalizeEnums(["styling": "oops"]), ["styling": "oops"], path: "non-dict")
    }

    func testNilAndEmptyConfig() throws {
        XCTAssertTrue(RNBoostAIConfigConverter.configToDictionary(nil).isEmpty)
        XCTAssertTrue(try roundTrip([:]).isEmpty)
    }
}
