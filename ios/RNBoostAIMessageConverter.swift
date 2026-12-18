//
//  RNBoostAIMessageConverter.swift
//  BoostAI React Native
//
//  Converts APIMessage to Dictionary for JavaScript. Keys are camelCase to match the TS `APIMessage`
//  types and the Android converter.
//

import Foundation
import BoostAI

class RNBoostAIMessageConverter {

    private static let dateFormatter: ISO8601DateFormatter = {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return formatter
    }()

    static func messageToDictionary(_ message: APIMessage?) -> [String: Any] {
        guard let message = message else { return [:] }

        var dict: [String: Any] = [:]

        if let conversation = message.conversation {
            dict["conversation"] = conversationToDictionary(conversation)
        }
        if let response = message.response {
            dict["response"] = responseToDictionary(response)
        }
        if let responses = message.responses {
            dict["responses"] = responses.map { responseToDictionary($0) }
        }
        if let smartReplies = message.smartReplies {
            dict["smartReplies"] = smartRepliesToDictionary(smartReplies)
        }
        if let postedId = message.postedId {
            dict["postedId"] = postedId
        }
        if let download = message.download {
            dict["download"] = download
        }

        return dict
    }

    /// Convert an arbitrary value (backend `emitEvent` detail, UI event detail, custom payload) into
    /// something the RN bridge can carry. JSON-compatible values pass through unchanged; anything
    /// else falls back to its description.
    static func jsonSafe(_ value: Any) -> Any {
        switch value {
        case is NSNull:
            return NSNull()
        case is Void:
            return NSNull()
        case let value as AnyCodable:
            return jsonSafe(value.value)
        case let value as String:
            return value
        case let value as NSNumber:
            return value
        case let value as [Any]:
            return value.map(jsonSafe)
        case let value as [String: Any]:
            return value.mapValues(jsonSafe)
        case let value as URL:
            return value.absoluteString
        case let value as Date:
            return dateFormatter.string(from: value)
        default:
            return String(describing: value)
        }
    }

    private static func responseToDictionary(_ response: Response) -> [String: Any] {
        var dict: [String: Any] = [
            "source": response.source.rawValue,
            "language": response.language,
            "elements": response.elements.map { elementToDictionary($0) },
        ]
        // The SDK coerces a missing id to ""; omit it like Android does.
        if !response.id.isEmpty {
            dict["id"] = response.id
        }

        if let avatarUrl = response.avatarUrl {
            dict["avatarUrl"] = avatarUrl
        }
        if let dateCreated = response.dateCreated {
            dict["dateCreated"] = dateFormatter.string(from: dateCreated)
        }
        if let feedback = response.feedback {
            dict["feedback"] = feedback
        }
        if let sourceUrl = response.sourceUrl {
            dict["sourceUrl"] = sourceUrl
        }
        if let linkText = response.linkText {
            dict["linkText"] = linkText
        }
        if let error = response.error {
            dict["error"] = error
        }
        if let vanId = response.vanId {
            dict["vanId"] = vanId
        }

        return dict
    }

    /// Also the `element` prop of custom element renderers (`RNBoostAIElementRenderer`).
    static func elementToDictionary(_ element: Element) -> [String: Any] {
        return [
            "type": element.type.rawValue,
            "payload": payloadToDictionary(element.payload)
        ]
    }

    private static func payloadToDictionary(_ payload: Payload) -> [String: Any] {
        var dict: [String: Any] = [:]

        if let html = payload.html {
            dict["html"] = html
        }
        if let text = payload.text {
            dict["text"] = text
        }
        if let url = payload.url {
            dict["url"] = url
        }
        if let source = payload.source {
            dict["source"] = source
        }
        if let style = payload.style {
            dict["style"] = style
        }
        if let fullScreen = payload.fullScreen {
            dict["fullScreen"] = fullScreen
        }
        if let json = payload.json,
           let jsonObject = try? JSONSerialization.jsonObject(with: json, options: .fragmentsAllowed) {
            dict["json"] = jsonObject
        }
        if let links = payload.links {
            dict["links"] = links.map { linkToDictionary($0) }
        }

        return dict
    }

    private static func linkToDictionary(_ link: Link) -> [String: Any] {
        var dict: [String: Any] = [
            "id": link.id,
            "text": link.text,
            "type": link.type.rawValue
        ]

        if let function = link.function {
            // SDK raw values are "APPROVE"/"DENY"; the TS FunctionType (and Android) use lowercase.
            dict["function"] = function.rawValue.lowercased()
        }
        if let question = link.question {
            dict["question"] = question
        }
        if let url = link.url {
            dict["url"] = url
        }
        if let isAttachment = link.isAttachment {
            dict["isAttachment"] = isAttachment
        }
        if let vanBaseUrl = link.vanBaseUrl {
            dict["vanBaseUrl"] = vanBaseUrl
        }
        if let vanName = link.vanName {
            dict["vanName"] = vanName
        }
        if let vanOrganization = link.vanOrganization {
            dict["vanOrganization"] = vanOrganization
        }

        return dict
    }

    private static func conversationToDictionary(_ conversation: ConversationResult) -> [String: Any] {
        var dict: [String: Any] = [:]

        if let id = conversation.id {
            dict["id"] = id
        }
        if let reference = conversation.reference {
            dict["reference"] = reference
        }
        dict["state"] = stateToDictionary(conversation.state)

        return dict
    }

    private static func stateToDictionary(_ state: ConversationState) -> [String: Any] {
        var dict: [String: Any] = [
            // The SDK substitutes `virtual_agent` for a chat_status it doesn't know.
            "chatStatus": state.isChatStatusRecognized ? state.chatStatus.rawValue : "unknown"
        ]

        if let isBlocked = state.isBlocked {
            dict["isBlocked"] = isBlocked
        }
        if let authenticatedUserId = state.authenticatedUserId {
            dict["authenticatedUserId"] = authenticatedUserId
        }
        if let unauthConversationId = state.unauthConversationId {
            dict["unauthConversationId"] = unauthConversationId
        }
        if let privacyPolicyUrl = state.privacyPolicyUrl {
            dict["privacyPolicyUrl"] = privacyPolicyUrl
        }
        if let allowDelete = state.allowDeleteConversation {
            dict["allowDeleteConversation"] = allowDelete
        }
        if let allowUpload = state.allowHumanChatFileUpload {
            dict["allowHumanChatFileUpload"] = allowUpload
        }
        if let poll = state.poll {
            dict["poll"] = poll
        }
        if let humanTyping = state.humanIsTyping {
            dict["humanIsTyping"] = humanTyping
        }
        if let maxChars = state.maxInputChars {
            dict["maxInputChars"] = maxChars
        }
        if let skill = state.skill {
            dict["skill"] = skill
        }
        if let awaitingFiles = state.awaitingFiles {
            var files: [String: Any] = [:]
            if let acceptedTypes = awaitingFiles.acceptedTypes {
                files["acceptedTypes"] = acceptedTypes
            }
            if let maxNumberOfFiles = awaitingFiles.maxNumberOfFiles {
                files["maxNumberOfFiles"] = maxNumberOfFiles
            }
            dict["awaitingFiles"] = files
        }

        return dict
    }

    private static func smartRepliesToDictionary(_ smartReplies: SmartReply) -> [String: Any] {
        return [
            "importantWords": [
                "original": smartReplies.importantWords.original,
                "processed": smartReplies.importantWords.processed
            ],
            "va": smartReplies.va.map { va in
                [
                    "links": va.links.map { linkToDictionary($0) },
                    "messages": va.messages,
                    "score": va.score,
                    "subTitle": va.subTitle
                ] as [String: Any]
            }
        ]
    }
}
