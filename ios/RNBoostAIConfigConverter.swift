//
//  RNBoostAIConfigConverter.swift
//  BoostAI React Native
//
//  Converts ChatConfig to Dictionary for JavaScript
//

import Foundation
import BoostAI

class RNBoostAIConfigConverter {

    /// camelCase (JS / TS `Messages`) → the SDK's dot-separated decode keys. Keys not listed here
    /// (`back`, `chatServiceUnavailable`, `retry`) either need no change or aren't decodable.
    private static let messageKeyToSerial: [String: String] = [
        "closeWindow": "close.window",
        "composeCharactersUsed": "compose.characters.used",
        "composePlaceholder": "compose.placeholder",
        "deleteConversation": "delete.conversation",
        "downloadConversation": "download.conversation",
        "feedbackPlaceholder": "feedback.placeholder",
        "feedbackPrompt": "feedback.prompt",
        "feedbackThumbsDown": "feedback.thumbs.down",
        "feedbackThumbsUp": "feedback.thumbs.up",
        "filterSelect": "filter.select",
        "headerText": "header.text",
        "loggedIn": "logged.in",
        "messageThumbsDown": "message.thumbs.down",
        "messageThumbsUp": "message.thumbs.up",
        "minimizeWindow": "minimize.window",
        "openMenu": "open.menu",
        "opensInNewTab": "opens.in.new.tab",
        "privacyPolicy": "privacy.policy",
        "submitFeedback": "submit.feedback",
        "submitMessage": "submit.message",
        "textTooLong": "text.too.long",
        "uploadFile": "upload.file",
        "uploadFileError": "upload.file.error",
        "uploadFileProgress": "upload.file.progress",
        "uploadFileSuccess": "upload.file.success",
        "generatedByAiDisclaimer": "generated.by.ai.disclaimer",
    ]

    /// Decode a JS config dict into a `ChatConfig`. The SDK's `Messages` decodes from dot-separated
    /// keys while JS sends camelCase, so the `messages` sub-dicts are rewritten before decoding
    /// (chatPanel/styling/settings already use camelCase CodingKeys and decode as-is).
    /// Invalid colours are dropped with a warning instead of failing the whole config.
    /// `styling.fonts` is not decodable by the SDK (UIFont is set programmatically only), so it is
    /// built here from font PostScript names (see `fonts(from:)`).
    static func chatConfig(from dict: [String: Any]) throws -> ChatConfig {
        var normalized = dict
        if let messages = dict["messages"] as? [String: Any] {
            var fixedMessages: [String: Any] = [:]
            for (lang, value) in messages {
                if let langDict = value as? [String: Any] {
                    var fixed: [String: Any] = [:]
                    for (k, v) in langDict {
                        fixed[messageKeyToSerial[k] ?? k] = v
                    }
                    fixedMessages[lang] = fixed
                } else {
                    fixedMessages[lang] = value
                }
            }
            normalized["messages"] = fixedMessages
        }
        if let chatPanel = normalized["chatPanel"] as? [String: Any] {
            normalized["chatPanel"] = normalizeEnums(dropInvalidColors(chatPanel, path: "chatPanel"))
        }

        let data = try JSONSerialization.data(withJSONObject: normalized)
        var config = try JSONDecoder().decode(ChatConfig.self, from: data)

        // `chatServiceUnavailable` and `retry` have no CodingKeys in the SDK's `Messages`, but the
        // properties are mutable, so apply them after decoding to keep the round-trip lossless.
        if let messages = dict["messages"] as? [String: Any] {
            for (lang, value) in messages {
                guard let langDict = value as? [String: Any],
                      var decoded = config.messages?.languages[lang] else { continue }
                if let text = langDict["chatServiceUnavailable"] as? String {
                    decoded.chatServiceUnavailable = text
                }
                if let text = langDict["retry"] as? String {
                    decoded.retry = text
                }
                config.messages?.languages[lang] = decoded
            }
        }

        if let fontsDict = dig(dict, "chatPanel", "styling", "fonts") as? [String: Any],
           let fonts = fonts(from: fontsDict) {
            config.chatPanel?.styling?.fonts = fonts
        }
        return config
    }

    private static func dig(_ dict: [String: Any], _ path: String...) -> Any? {
        return path.reduce(dict as Any?) { node, key in (node as? [String: Any])?[key] }
    }

    // MARK: - Fonts

    /// JS font key → the SDK's default font for that text style (`ChatConfig.Defaults.Styling.Fonts`).
    /// A custom font is used at the default's point size.
    static let fontDefaults: [(key: String, defaultFont: UIFont, keyPath: WritableKeyPath<Fonts, UIFont?>)] = [
        ("bodyFont", ChatConfig.Defaults.Styling.Fonts.bodyFont, \.bodyFont),
        ("headlineFont", ChatConfig.Defaults.Styling.Fonts.headlineFont, \.headlineFont),
        ("footnoteFont", ChatConfig.Defaults.Styling.Fonts.footnoteFont, \.footnoteFont),
        ("menuItemFont", ChatConfig.Defaults.Styling.Fonts.menuItemFont, \.menuItemFont),
    ]

    /// Names registered with `BoostAI.registerFont(name, { ios })` → PostScript name. Main queue only.
    private(set) static var fontAliases: [String: String] = [:]

    static func registerFontAlias(_ name: String, fontName: String) {
        fontAliases[name] = fontName
    }

    /// A registered font name resolves to its PostScript name; anything else is used as a
    /// PostScript name directly.
    static func resolveFontName(_ name: String, aliases: [String: String] = fontAliases) -> String {
        return aliases[name] ?? name
    }

    /// `styling.fonts` values are names registered with `registerFont` or font PostScript names
    /// (e.g. `HelveticaNeue-Bold`). A name that does not resolve to an installed font keeps the SDK
    /// default and logs a warning. Nil when no font resolved.
    static func fonts(from dict: [String: Any], aliases: [String: String] = fontAliases) -> Fonts? {
        var fonts = Fonts()
        var any = false
        for entry in fontDefaults {
            guard let value = dict[entry.key], !(value is NSNull) else { continue }
            guard let name = value as? String,
                  let font = UIFont(name: resolveFontName(name, aliases: aliases), size: entry.defaultFont.pointSize) else {
                NSLog("[BoostAI] Ignoring chatPanel.styling.fonts.%@ = %@: no installed font with that PostScript name; using the default font",
                      entry.key, String(describing: value))
                continue
            }
            fonts[keyPath: entry.keyPath] = font
            any = true
        }
        return any ? fonts : nil
    }

    /// Read-back: each set font's PostScript name.
    static func fontsToDictionary(_ fonts: Fonts) -> [String: Any] {
        var dict: [String: Any] = [:]
        for entry in fontDefaults {
            if let font = fonts[keyPath: entry.keyPath] {
                dict[entry.key] = font.fontName
            }
        }
        return dict
    }

    private static let colorPattern = try! NSRegularExpression(pattern: "^#([0-9A-Fa-f]{3,4}|[0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")

    /// A CSS hex colour the SDK can read: `#RRGGBB` / `#RRGGBBAA`, with the `#RGB` / `#RGBA`
    /// shorthands expanded (`#F00` → `#FF0000`), like the Android wrapper's `ColorConverter`. Nil for
    /// anything else.
    static func normalizedColor(_ value: Any) -> String? {
        guard let string = value as? String,
              colorPattern.firstMatch(in: string, range: NSRange(string.startIndex..., in: string)) != nil else {
            return nil
        }
        let digits = string.dropFirst()
        guard digits.count <= 4 else { return string }
        return "#" + digits.map { "\($0)\($0)" }.joined()
    }

    /// Free-form subtrees that carry customer data rather than SDK styling; never filtered.
    private static let opaqueKeys: Set<String> = ["customPayload"]

    /// Recursively expand shorthand `*Color` entries and remove the ones the SDK's parser can't read
    /// (it only takes `#RRGGBB` / `#RRGGBBAA`).
    private static func dropInvalidColors(_ dict: [String: Any], path: String) -> [String: Any] {
        var result: [String: Any] = [:]
        for (key, value) in dict {
            if opaqueKeys.contains(key) {
                result[key] = value
            } else if let nested = value as? [String: Any] {
                result[key] = dropInvalidColors(nested, path: "\(path).\(key)")
            } else if key.hasSuffix("Color") && !(value is NSNull) {
                if let color = normalizedColor(value) {
                    result[key] = color
                } else {
                    NSLog("[BoostAI] Ignoring invalid colour %@ = %@ (expected #RRGGBB or #RRGGBBAA)",
                          "\(path).\(key)", String(describing: value))
                }
            } else {
                result[key] = value
            }
        }
        return result
    }

    // MARK: - Enums

    /// The config's enum fields (paths below `chatPanel`) and the SDK's raw values. The SDK's
    /// decoders are case-sensitive and turn an unknown value into a fixed fallback (`normal`,
    /// `rounded`, `button`), which would override the server config. Android matches
    /// case-insensitively and treats an unknown value as unset (SDK default / server config), so
    /// values are lower-cased here and unknown ones are removed.
    static let enumFields: [(path: [String], allowed: Set<String>)] = [
        (["styling", "pace"], ["glacial", "slower", "slow", "normal", "fast", "faster", "supersonic"]),
        (["styling", "avatarShape"], ["rounded", "squared"]),
        (["styling", "buttons", "variant"], ["button", "bullet"]),
    ]

    /// `chatPanel` with its enum values lower-cased; unknown or non-string values are removed with a
    /// warning.
    static func normalizeEnums(_ chatPanel: [String: Any]) -> [String: Any] {
        var result = chatPanel
        for field in enumFields {
            result = normalizingEnum(in: result, path: field.path[...], allowed: field.allowed,
                                     fullPath: "chatPanel." + field.path.joined(separator: "."))
        }
        return result
    }

    private static func normalizingEnum(in dict: [String: Any], path: ArraySlice<String>,
                                        allowed: Set<String>, fullPath: String) -> [String: Any] {
        guard let key = path.first, let value = dict[key], !(value is NSNull) else { return dict }
        var result = dict
        if path.count > 1 {
            if let nested = value as? [String: Any] {
                result[key] = normalizingEnum(in: nested, path: path.dropFirst(), allowed: allowed, fullPath: fullPath)
            }
        } else if let string = value as? String, allowed.contains(string.lowercased()) {
            result[key] = string.lowercased()
        } else {
            NSLog("[BoostAI] Ignoring unknown value %@ = %@ (expected one of %@); using the default",
                  fullPath, String(describing: value), allowed.sorted().joined(separator: ", "))
            result.removeValue(forKey: key)
        }
        return result
    }

    static func configToDictionary(_ config: ChatConfig?) -> [String: Any] {
        guard let config = config else { return [:] }

        var dict: [String: Any] = [:]

        if let languages = config.messages {
            // Languages contains a dictionary of Messages by language code
            dict["messages"] = languages.languages.mapValues { languageToDictionary($0) }
        }

        if let chatPanel = config.chatPanel {
            dict["chatPanel"] = chatPanelToDictionary(chatPanel)
        }

        return dict
    }

    private static func languageToDictionary(_ messages: Messages) -> [String: Any] {
        // camelCase keys to match the TS `Messages` type (and the Android converter).
        return [
            "back": messages.back,
            "closeWindow": messages.closeWindow,
            "composeCharactersUsed": messages.composeCharactersUsed,
            "composePlaceholder": messages.composePlaceholder,
            "deleteConversation": messages.deleteConversation,
            "downloadConversation": messages.downloadConversation,
            "feedbackPlaceholder": messages.feedbackPlaceholder,
            "feedbackPrompt": messages.feedbackPrompt,
            "feedbackThumbsDown": messages.feedbackThumbsDown,
            "feedbackThumbsUp": messages.feedbackThumbsUp,
            "filterSelect": messages.filterSelect,
            "headerText": messages.headerText,
            "loggedIn": messages.loggedIn,
            "messageThumbsDown": messages.messageThumbsDown,
            "messageThumbsUp": messages.messageThumbsUp,
            "minimizeWindow": messages.minimizeWindow,
            "openMenu": messages.openMenu,
            "opensInNewTab": messages.opensInNewTab,
            "privacyPolicy": messages.privacyPolicy,
            "submitFeedback": messages.submitFeedback,
            "submitMessage": messages.submitMessage,
            "textTooLong": messages.textTooLong,
            "uploadFile": messages.uploadFile,
            "uploadFileError": messages.uploadFileError,
            "uploadFileProgress": messages.uploadFileProgress,
            "uploadFileSuccess": messages.uploadFileSuccess,
            "chatServiceUnavailable": messages.chatServiceUnavailable,
            "retry": messages.retry,
            "generatedByAiDisclaimer": messages.generatedByAiDisclaimer
        ]
    }

    private static func chatPanelToDictionary(_ chatPanel: ChatPanel) -> [String: Any] {
        var dict: [String: Any] = [:]

        if let header = chatPanel.header {
            dict["header"] = headerToDictionary(header)
        }

        if let styling = chatPanel.styling {
            dict["styling"] = stylingToDictionary(styling)
        }

        if let settings = chatPanel.settings {
            dict["settings"] = settingsToDictionary(settings)
        }

        return dict
    }

    private static func headerToDictionary(_ header: Header) -> [String: Any] {
        var dict: [String: Any] = [:]

        if let filters = header.filters {
            var filtersDict: [String: Any] = [:]
            if let filterValues = filters.filterValues {
                filtersDict["filterValues"] = filterValues
            }
            if let options = filters.options {
                filtersDict["options"] = options.map { ["id": $0.id, "title": $0.title, "values": $0.values] as [String: Any] }
            }
            dict["filters"] = filtersDict
        }
        if let title = header.title {
            dict["title"] = title
        }
        if let hideMinimize = header.hideMinimizeButton {
            dict["hideMinimizeButton"] = hideMinimize
        }
        if let hideMenu = header.hideMenuButton {
            dict["hideMenuButton"] = hideMenu
        }

        return dict
    }

    /// `panelScrollbarStyle` is not representable in the JSON config (the SDK sets it
    /// programmatically only), so it is not read back. Fonts are read back as PostScript names.
    private static func stylingToDictionary(_ styling: Styling) -> [String: Any] {
        var dict: [String: Any] = [:]

        if let fonts = styling.fonts {
            let fontsDict = fontsToDictionary(fonts)
            if !fontsDict.isEmpty {
                dict["fonts"] = fontsDict
            }
        }

        if let pace = styling.pace {
            dict["pace"] = pace.rawValue
        }
        if let avatarShape = styling.avatarShape {
            dict["avatarShape"] = avatarShape.rawValue
        }
        if let hideAvatar = styling.hideAvatar {
            dict["hideAvatar"] = hideAvatar
        }
        putColor(&dict, "primaryColor", styling.primaryColor)
        putColor(&dict, "contrastColor", styling.contrastColor)
        putColor(&dict, "panelBackgroundColor", styling.panelBackgroundColor)
        putColor(&dict, "secureChatBannerBackgroundColor", styling.secureChatBannerBackgroundColor)
        putColor(&dict, "secureChatBannerTextColor", styling.secureChatBannerTextColor)
        // iOS-only (not in the Android SDK); still round-trips through setCustomConfig on iOS.
        putColor(&dict, "secureChatBannerShadowColor", styling.secureChatBannerShadowColor)

        if let chatBubbles = styling.chatBubbles {
            var bubbles: [String: Any] = [:]
            putColor(&bubbles, "userBackgroundColor", chatBubbles.userBackgroundColor)
            putColor(&bubbles, "userTextColor", chatBubbles.userTextColor)
            putColor(&bubbles, "vaBackgroundColor", chatBubbles.vaBackgroundColor)
            putColor(&bubbles, "vaTextColor", chatBubbles.vaTextColor)
            putColor(&bubbles, "typingDotColor", chatBubbles.typingDotColor)
            putColor(&bubbles, "typingBackgroundColor", chatBubbles.typingBackgroundColor)
            dict["chatBubbles"] = bubbles
        }

        if let buttons = styling.buttons {
            var buttonsDict: [String: Any] = [:]
            putColor(&buttonsDict, "backgroundColor", buttons.backgroundColor)
            putColor(&buttonsDict, "textColor", buttons.textColor)
            if let multiline = buttons.multiline {
                buttonsDict["multiline"] = multiline
            }
            if let variant = buttons.variant {
                buttonsDict["variant"] = variant.rawValue
            }
            dict["buttons"] = buttonsDict
        }

        if let composer = styling.composer {
            var composerDict: [String: Any] = [:]
            if let hide = composer.hide {
                composerDict["hide"] = hide
            }
            putColor(&composerDict, "composeLengthColor", composer.composeLengthColor)
            putColor(&composerDict, "fileUploadButtonColor", composer.fileUploadButtonColor)
            putColor(&composerDict, "frameBackgroundColor", composer.frameBackgroundColor)
            putColor(&composerDict, "sendButtonColor", composer.sendButtonColor)
            putColor(&composerDict, "sendButtonDisabledColor", composer.sendButtonDisabledColor)
            putColor(&composerDict, "textareaFocusBorderColor", composer.textareaFocusBorderColor)
            putColor(&composerDict, "textareaFocusOutlineColor", composer.textareaFocusOutlineColor)
            putColor(&composerDict, "textareaBorderColor", composer.textareaBorderColor)
            putColor(&composerDict, "textareaBackgroundColor", composer.textareaBackgroundColor)
            putColor(&composerDict, "textareaTextColor", composer.textareaTextColor)
            putColor(&composerDict, "textareaPlaceholderTextColor", composer.textareaPlaceholderTextColor)
            putColor(&composerDict, "topBorderColor", composer.topBorderColor)
            putColor(&composerDict, "topBorderFocusColor", composer.topBorderFocusColor)
            dict["composer"] = composerDict
        }

        if let messageFeedback = styling.messageFeedback {
            var feedbackDict: [String: Any] = [:]
            if let hide = messageFeedback.hide {
                feedbackDict["hide"] = hide
            }
            putColor(&feedbackDict, "outlineColor", messageFeedback.outlineColor)
            putColor(&feedbackDict, "selectedColor", messageFeedback.selectedColor)
            dict["messageFeedback"] = feedbackDict
        }

        return dict
    }

    private static func settingsToDictionary(_ settings: Settings) -> [String: Any] {
        var dict: [String: Any] = [:]

        func put(_ key: String, _ value: Any?) {
            if let value = value {
                dict[key] = value
            }
        }

        put("authStartTriggerActionId", settings.authStartTriggerActionId)
        put("contextTopicIntentId", settings.contextTopicIntentId)
        put("conversationId", settings.conversationId)
        put("customPayload", settings.customPayload.map { RNBoostAIMessageConverter.jsonSafe($0) })
        put("fileUploadServiceEndpointUrl", settings.fileUploadServiceEndpointUrl)
        put("fileExpirationSeconds", settings.fileExpirationSeconds)
        put("messageFeedbackOnFirstAction", settings.messageFeedbackOnFirstAction)
        put("rememberConversation", settings.rememberConversation)
        put("rememberConversationExpirationDuration", settings.rememberConversationExpirationDuration)
        put("removeRememberedConversationOnChatPanelClose", settings.removeRememberedConversationOnChatPanelClose)
        put("requestFeedback", settings.requestFeedback)
        put("showLinkClickAsChatBubble", settings.showLinkClickAsChatBubble)
        put("skill", settings.skill)
        put("startLanguage", settings.startLanguage)
        put("startNewConversationOnResumeFailure", settings.startNewConversationOnResumeFailure)
        put("startTriggerActionId", settings.startTriggerActionId)
        put("triggerActionOnResume", settings.triggerActionOnResume)
        put("userToken", settings.userToken)
        put("skipWelcomeMessage", settings.skipWelcomeMessage)
        put("aiGeneratedContentLabelEnabled", settings.aiGeneratedContentLabelEnabled)

        return dict
    }

    private static func putColor(_ dict: inout [String: Any], _ key: String, _ color: UIColor?) {
        if let color = color {
            dict[key] = colorToHex(color)
        }
    }

    /// Hex in the format the SDK's config parser accepts: `#RRGGBB`, or `#RRGGBBAA` when the
    /// color is not opaque (the SDK reads 8 digits as RGBA, unlike Android's ARGB).
    static func colorToHex(_ color: UIColor) -> String {
        var r: CGFloat = 0
        var g: CGFloat = 0
        var b: CGFloat = 0
        var a: CGFloat = 0
        color.getRed(&r, green: &g, blue: &b, alpha: &a)

        func byte(_ component: CGFloat) -> Int {
            return Int((min(max(component, 0), 1) * 255).rounded())
        }

        if byte(a) == 255 {
            return String(format: "#%02X%02X%02X", byte(r), byte(g), byte(b))
        }
        return String(format: "#%02X%02X%02X%02X", byte(r), byte(g), byte(b), byte(a))
    }
}
