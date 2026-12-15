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
        let data = try JSONSerialization.data(withJSONObject: normalized)
        return try JSONDecoder().decode(ChatConfig.self, from: data)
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

    private static func stylingToDictionary(_ styling: Styling) -> [String: Any] {
        var dict: [String: Any] = [:]

        if let primaryColor = styling.primaryColor {
            dict["primaryColor"] = colorToHex(primaryColor)
        }
        if let contrastColor = styling.contrastColor {
            dict["contrastColor"] = colorToHex(contrastColor)
        }
        if let bgColor = styling.panelBackgroundColor {
            dict["panelBackgroundColor"] = colorToHex(bgColor)
        }

        if let chatBubbles = styling.chatBubbles {
            var bubblesDict: [String: Any] = [:]
            if let userBg = chatBubbles.userBackgroundColor {
                bubblesDict["userBackgroundColor"] = colorToHex(userBg)
            }
            if let userText = chatBubbles.userTextColor {
                bubblesDict["userTextColor"] = colorToHex(userText)
            }
            if let vaBg = chatBubbles.vaBackgroundColor {
                bubblesDict["vaBackgroundColor"] = colorToHex(vaBg)
            }
            if let vaText = chatBubbles.vaTextColor {
                bubblesDict["vaTextColor"] = colorToHex(vaText)
            }
            dict["chatBubbles"] = bubblesDict
        }

        if let buttons = styling.buttons {
            var buttonsDict: [String: Any] = [:]
            if let bg = buttons.backgroundColor {
                buttonsDict["backgroundColor"] = colorToHex(bg)
            }
            if let text = buttons.textColor {
                buttonsDict["textColor"] = colorToHex(text)
            }
            dict["buttons"] = buttonsDict
        }

        if let composer = styling.composer {
            var composerDict: [String: Any] = [:]
            if let hide = composer.hide {
                composerDict["hide"] = hide
            }
            if let sendBtn = composer.sendButtonColor {
                composerDict["sendButtonColor"] = colorToHex(sendBtn)
            }
            if let textareaBg = composer.textareaBackgroundColor {
                composerDict["textareaBackgroundColor"] = colorToHex(textareaBg)
            }
            if let textareaText = composer.textareaTextColor {
                composerDict["textareaTextColor"] = colorToHex(textareaText)
            }
            dict["composer"] = composerDict
        }

        return dict
    }

    private static func settingsToDictionary(_ settings: Settings) -> [String: Any] {
        var dict: [String: Any] = [:]

        if let conversationId = settings.conversationId {
            dict["conversationId"] = conversationId
        }
        if let userToken = settings.userToken {
            dict["userToken"] = userToken
        }
        if let startLanguage = settings.startLanguage {
            dict["startLanguage"] = startLanguage
        }
        if let skill = settings.skill {
            dict["skill"] = skill
        }
        if let url = settings.fileUploadServiceEndpointUrl {
            dict["fileUploadServiceEndpointUrl"] = url
        }
        if let seconds = settings.fileExpirationSeconds {
            dict["fileExpirationSeconds"] = seconds
        }
        if let remember = settings.rememberConversation {
            dict["rememberConversation"] = remember
        }
        if let duration = settings.rememberConversationExpirationDuration {
            dict["rememberConversationExpirationDuration"] = duration
        }
        if let requestFeedback = settings.requestFeedback {
            dict["requestFeedback"] = requestFeedback
        }
        if let startTriggerActionId = settings.startTriggerActionId {
            dict["startTriggerActionId"] = startTriggerActionId
        }
        if let triggerActionOnResume = settings.triggerActionOnResume {
            dict["triggerActionOnResume"] = triggerActionOnResume
        }
        if let skipWelcomeMessage = settings.skipWelcomeMessage {
            dict["skipWelcomeMessage"] = skipWelcomeMessage
        }
        if let aiLabel = settings.aiGeneratedContentLabelEnabled {
            dict["aiGeneratedContentLabelEnabled"] = aiLabel
        }
        if let customPayload = settings.customPayload {
            dict["customPayload"] = customPayload.value
        }

        return dict
    }

    private static func colorToHex(_ color: UIColor) -> String {
        var r: CGFloat = 0
        var g: CGFloat = 0
        var b: CGFloat = 0
        var a: CGFloat = 0

        color.getRed(&r, green: &g, blue: &b, alpha: &a)

        return String(format: "#%02X%02X%02X%02X",
                     Int(a * 255),
                     Int(r * 255),
                     Int(g * 255),
                     Int(b * 255))
    }
}
