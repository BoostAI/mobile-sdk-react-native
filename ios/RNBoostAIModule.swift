//
//  RNBoostAIModule.swift
//  BoostAI React Native
//
//  Native module (loaded through the TurboModule interop layer) wrapping the BoostAI iOS SDK.
//

import Foundation
import React
import BoostAI

@objc(RNBoostAIModule)
class RNBoostAIModule: RCTEventEmitter {

    static let eventMessageReceived = "BoostAI:onMessageReceived"
    static let eventConfigReceived = "BoostAI:onConfigReceived"
    static let eventBackendEvent = "BoostAI:onBackendEvent"
    static let eventError = "BoostAI:onError"
    static let eventUIEvent = "BoostAI:onUIEvent"

    override static func requiresMainQueueSetup() -> Bool {
        return true
    }

    override func supportedEvents() -> [String]! {
        return [
            RNBoostAIModule.eventMessageReceived,
            RNBoostAIModule.eventConfigReceived,
            RNBoostAIModule.eventBackendEvent,
            RNBoostAIModule.eventError,
            RNBoostAIModule.eventUIEvent,
        ]
    }

    /// Custom config set from JS via `setCustomConfig`. iOS applies custom config per-view
    /// (ChatViewController / AgentAvatarView), so it is stored here and read by the view managers
    /// and `openChatModal`.
    static var sharedCustomConfig: ChatConfig?

    /// Filter values set explicitly from JS (`setFilterValues` / `start({filterValues})`). They take
    /// precedence over `chatPanel.header.filters.filterValues` from the custom config.
    private static var explicitFilterValues: [String]?

    /// Only touched on the main queue.
    private var observationTokens: [ObservationToken] = []

    // MARK: - Event emission
    //
    // RCTEventEmitter calls startObserving/stopObserving as JS `NativeEventEmitter` subscriptions
    // come and go (via the inherited `addListener`/`removeListeners` exports), and stopObserving
    // again from `invalidate` on reload. SDK observers are only registered while JS is listening.

    override func startObserving() {
        DispatchQueue.main.async { self.registerObservers() }
    }

    override func stopObserving() {
        DispatchQueue.main.async { self.cancelObservers() }
    }

    private func registerObservers() {
        guard observationTokens.isEmpty else { return }
        let backend = ChatBackend.shared

        observationTokens.append(backend.addMessageObserver(self) { [weak self] message, error in
            if let error = error {
                self?.emitError(error)
            } else if let message = message {
                self?.sendEvent(withName: RNBoostAIModule.eventMessageReceived,
                                body: ["message": RNBoostAIMessageConverter.messageToDictionary(message)])
            }
        })

        observationTokens.append(backend.addConfigObserver(self) { [weak self] config, error in
            if let error = error {
                self?.emitError(error)
            } else if let config = config {
                self?.emitConfig(config)
            }
        })

        // SDK 1.3 delivers `detail` already unwrapped ([String: Any], [Any], String, number, …).
        observationTokens.append(backend.addEventObserver(self) { [weak self] type, detail in
            var body: [String: Any] = ["type": type]
            if let detail = detail {
                body["detail"] = RNBoostAIMessageConverter.jsonSafe(detail)
            }
            self?.sendEvent(withName: RNBoostAIModule.eventBackendEvent, body: body)
        })

        observationTokens.append(BoostUIEvents.shared.addEventObserver(self) { [weak self] event, detail in
            var body: [String: Any] = ["event": event.rawValue]
            if let detail = detail {
                body["detail"] = RNBoostAIMessageConverter.jsonSafe(detail)
            }
            self?.sendEvent(withName: RNBoostAIModule.eventUIEvent, body: body)
        })
    }

    private func cancelObservers() {
        observationTokens.forEach { $0.cancel() }
        observationTokens.removeAll()
    }

    private func emitConfig(_ config: ChatConfig) {
        sendEvent(withName: RNBoostAIModule.eventConfigReceived,
                  body: ["config": RNBoostAIConfigConverter.configToDictionary(config)])
    }

    /// SDK errors reach the observer without the command that caused them (that command's promise
    /// is rejected with its own code), so they carry a generic code. The iOS SDK never exposes the
    /// raw response body of a failed request, so `body` is never set on iOS.
    private func emitError(_ error: Error) {
        sendEvent(withName: RNBoostAIModule.eventError,
                  body: ["error": RNBoostAIModule.message(for: error), "code": "BACKEND_ERROR"])
    }

    /// Human-readable message for an SDK/transport error. `SDKError.serverUnavailable` has no
    /// description of its own.
    static func message(for error: Error) -> String {
        if let description = (error as? LocalizedError)?.errorDescription {
            return description
        }
        let nsError = error as NSError
        if nsError.domain.hasSuffix("SDKError") {
            return "Chat service is currently unavailable"
        }
        return error.localizedDescription
    }

    // MARK: - Promise helpers

    /// Standard completion for SDK commands that answer with an `APIMessage`.
    private func messageCompletion(_ code: String,
                                   _ resolve: @escaping RCTPromiseResolveBlock,
                                   _ reject: @escaping RCTPromiseRejectBlock) -> (APIMessage?, Error?) -> Void {
        return { message, error in
            if let error = error {
                reject(code, RNBoostAIModule.message(for: error), error)
            } else if let message = message {
                resolve(RNBoostAIMessageConverter.messageToDictionary(message))
            } else {
                reject(code, "No response", nil)
            }
        }
    }

    // MARK: - Initialization & Configuration

    @objc
    func initialize(_ domain: String,
                    resolve: @escaping RCTPromiseResolveBlock,
                    reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            let backend = ChatBackend.shared
            if backend.domain != domain {
                // `onReady` returns any cached config without checking which domain it came from, and
                // the conversation/VAN state belongs to the previous bot as well. Start clean.
                if !backend.domain.isEmpty {
                    backend.stopPolling()
                    backend.resetConversationState()
                    backend.config = nil
                    backend.vanId = nil
                    backend.chatStatus = .virtual_agent
                    backend.poll = false
                    backend.isBlocked = false
                }
                backend.domain = domain
            }

            let isFreshFetch = backend.config == nil
            backend.onReady { config, error in
                DispatchQueue.main.async {
                    if let error = error {
                        reject("INIT_ERROR", RNBoostAIModule.message(for: error), error)
                    } else if let config = config {
                        resolve(RNBoostAIConfigConverter.configToDictionary(config))
                        // The iOS SDK only notifies config observers on VAN changes; Android also
                        // publishes the initial fetch, so mirror that here.
                        if isFreshFetch && !self.observationTokens.isEmpty {
                            self.emitConfig(config)
                        }
                    } else {
                        reject("INIT_ERROR", "No config received", nil)
                    }
                }
            }
        }
    }

    @objc
    func setCustomConfig(_ configDict: [String: Any],
                         resolve: @escaping RCTPromiseResolveBlock,
                         reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            do {
                let config = try RNBoostAIConfigConverter.chatConfig(from: configDict)
                let previousFilterValues = RNBoostAIModule.sharedCustomConfig?.chatPanel?.header?.filters?.filterValues
                RNBoostAIModule.sharedCustomConfig = config

                // The SDK only copies config filter values into `ChatBackend.filterValues` while that
                // is still nil, and `send()` then stamps them on every command. A second
                // setCustomConfig with different filter values (e.g. switching market) would
                // otherwise be ignored for the rest of the session. Apply the change here, unless JS
                // pinned explicit values with setFilterValues.
                let newFilterValues = config.chatPanel?.header?.filters?.filterValues
                if RNBoostAIModule.explicitFilterValues == nil && newFilterValues != previousFilterValues {
                    ChatBackend.shared.filterValues = newFilterValues
                }
                resolve(NSNull())
            } catch {
                reject("CONFIG_ERROR", "Failed to parse custom config: \(error.localizedDescription)", error)
            }
        }
    }

    @objc
    func getConfig(_ resolve: @escaping RCTPromiseResolveBlock,
                   reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            resolve(RNBoostAIConfigConverter.configToDictionary(ChatBackend.shared.config))
        }
    }

    @objc
    func setLanguageCode(_ languageCode: String) {
        DispatchQueue.main.async { ChatBackend.shared.languageCode = languageCode }
    }

    @objc
    func setUserToken(_ userToken: String?) {
        DispatchQueue.main.async { ChatBackend.shared.userToken = userToken }
    }

    @objc
    func setConversationId(_ conversationId: String?) {
        DispatchQueue.main.async { ChatBackend.shared.conversationId = conversationId }
    }

    @objc
    func getConversationId(_ resolve: @escaping RCTPromiseResolveBlock,
                           reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async { resolve(ChatBackend.shared.conversationId ?? NSNull()) }
    }

    @objc
    func setCertificatePinningEnabled(_ enabled: Bool) {
        DispatchQueue.main.async { ChatBackend.shared.isCertificatePinningEnabled = enabled }
    }

    @objc
    func registerFont(_ name: String, resourceId: NSNumber) {
        // Not applicable on iOS — fonts are supplied through the chat config.
    }

    // MARK: - Backend properties

    @objc
    func setCustomPayload(_ payload: [String: Any]?) {
        DispatchQueue.main.async {
            ChatBackend.shared.customPayload = payload.map { AnyCodable($0) }
        }
    }

    /// `nil` removes the explicit override; the custom config's filter values (if any) apply again.
    @objc
    func setFilterValues(_ values: [String]?) {
        DispatchQueue.main.async { RNBoostAIModule.applyExplicitFilterValues(values) }
    }

    private static func applyExplicitFilterValues(_ values: [String]?) {
        explicitFilterValues = values
        ChatBackend.shared.filterValues = values ?? sharedCustomConfig?.chatPanel?.header?.filters?.filterValues
    }

    @objc
    func setReference(_ reference: String) {
        DispatchQueue.main.async { ChatBackend.shared.reference = reference }
    }

    @objc
    func setVanId(_ vanId: NSNumber) {
        DispatchQueue.main.async { ChatBackend.shared.vanId = vanId.intValue }
    }

    @objc
    func setSkill(_ skill: String?) {
        DispatchQueue.main.async { ChatBackend.shared.skill = skill }
    }

    @objc
    func setPollInterval(_ intervalMs: NSNumber) {
        // JS passes milliseconds; iOS pollInterval is a TimeInterval (seconds).
        DispatchQueue.main.async { ChatBackend.shared.pollInterval = intervalMs.doubleValue / 1000.0 }
    }

    @objc
    func setClean(_ clean: Bool) {
        DispatchQueue.main.async { ChatBackend.shared.clean = clean }
    }

    @objc
    func setAllowDeleteConversation(_ allow: Bool) {
        DispatchQueue.main.async { ChatBackend.shared.allowDeleteConversation = allow }
    }

    @objc
    func setAllowAutomaticResetConversationState(_ allow: Bool) {
        DispatchQueue.main.async { ChatBackend.shared.allowAutomaticResetConversationState = allow }
    }

    @objc
    func setMaxInputChars(_ maxChars: NSNumber) {
        DispatchQueue.main.async { ChatBackend.shared.maxInputChars = maxChars.intValue }
    }

    @objc
    func setPrivacyPolicyUrl(_ url: String) {
        DispatchQueue.main.async { ChatBackend.shared.privacyPolicyUrl = url }
    }

    @objc
    func setAcceptLanguageHeader(_ header: String?) {
        DispatchQueue.main.async { ChatBackend.shared.acceptLanguageHeader = header }
    }

    // MARK: - Secure chat

    @objc
    func loginEvent(_ userToken: String,
                    resolve: @escaping RCTPromiseResolveBlock,
                    reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.loginEvent(userToken: userToken,
                                          completion: self.messageCompletion("LOGIN_EVENT_ERROR", resolve, reject))
        }
    }

    // MARK: - Conversation Control

    @objc
    func start(_ options: [String: Any]?,
               resolve: @escaping RCTPromiseResolveBlock,
               reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            let opt = options ?? [:]
            // `send()` replaces a command's filter values with `ChatBackend.filterValues`, so they
            // must be persisted on the backend (as Android does) rather than put on the command.
            if opt.keys.contains("filterValues") {
                RNBoostAIModule.applyExplicitFilterValues(opt["filterValues"] as? [String])
            }
            ChatBackend.shared.start(message: self.buildCommandStart(opt),
                                     completion: self.messageCompletion("START_ERROR", resolve, reject))
        }
    }

    @objc
    func stop(_ resolve: @escaping RCTPromiseResolveBlock,
              reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.stop(message: nil, completion: self.messageCompletion("STOP_ERROR", resolve, reject))
        }
    }

    @objc
    func resume(_ options: [String: Any]?,
                resolve: @escaping RCTPromiseResolveBlock,
                reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            let backend = ChatBackend.shared
            let opt = options ?? [:]
            // `CommandResume` has no public initializer and `ChatBackend.resume(message: nil)` sends
            // no conversation_id, so build the command ourselves. This applies the same defaults as
            // `ChatBackend.resume` plus the `clean` default `send()` only applies to CommandResume.
            // The response goes through `send()` → `post()` exactly like the SDK's own RESUME
            // (state update, message log, observers, emitEvent handling).
            let userToken = opt["userToken"] as? String ?? backend.userToken
            // The stored conversation id only fills in for unauthenticated resumes: the user token
            // takes precedence (same rule as the Android SDK's `resume`).
            let conversationId = opt["conversationId"] as? String
                ?? (userToken == nil ? backend.conversationId : nil)
            let command = RNBoostAIResumeCommand(
                filterValues: backend.filterValues,
                conversationId: conversationId,
                userToken: userToken,
                language: opt["language"] as? String
                    ?? RNBoostAIModule.sharedCustomConfig?.chatPanel?.settings?.startLanguage,
                clean: backend.clean,
                skill: opt["skill"] as? String ?? backend.skill,
                skipWelcomeMessage: opt["skipWelcomeMessage"] as? Bool ?? false,
                customPayload: RNBoostAIModule.anyCodable(opt["customPayload"]) ?? backend.customPayload
            )
            backend.send(command, completion: self.messageCompletion("RESUME_ERROR", resolve, reject))
        }
    }

    @objc
    func delete(_ resolve: @escaping RCTPromiseResolveBlock,
                reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.delete(message: nil, completion: self.messageCompletion("DELETE_ERROR", resolve, reject))
        }
    }

    @objc
    func resetConversation() {
        DispatchQueue.main.async {
            // Match the SDK's own reset (also clears userToken, reference, lastResponse).
            ChatBackend.shared.resetConversationState()
        }
    }

    /// Build the START command from the JS options. `language` falls back to the custom config's
    /// `settings.startLanguage` — the native chat panel sends that on START, so a headless `start()`
    /// would otherwise begin the conversation in a different language than the panel would.
    /// The SDK fills in userToken/skill/customPayload/language/clean/preferredClientLanguages.
    private func buildCommandStart(_ opt: [String: Any]) -> CommandStart {
        return CommandStart(
            userToken: opt["userToken"] as? String,
            language: opt["language"] as? String
                ?? RNBoostAIModule.sharedCustomConfig?.chatPanel?.settings?.startLanguage,
            contextTopicIntentId: opt["contextIntentId"] as? Int,
            triggerAction: opt["triggerAction"] as? Int,
            authTriggerAction: opt["authTriggerAction"] as? Int,
            skill: opt["skill"] as? String,
            clean: opt["clean"] as? Bool,
            customPayload: RNBoostAIModule.anyCodable(opt["customPayload"]),
            preferredClientLanguages: opt["preferredClientLanguages"] as? [String],
            skipWelcomeMessage: opt["skipWelcomeMessage"] as? Bool
        )
    }

    /// JS `null` arrives as NSNull; treat it as "not set".
    private static func anyCodable(_ value: Any?) -> AnyCodable? {
        guard let value = value, !(value is NSNull) else { return nil }
        return AnyCodable(value)
    }

    // MARK: - Messaging

    @objc
    func sendMessage(_ text: String,
                     resolve: @escaping RCTPromiseResolveBlock,
                     reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.message(value: text, completion: self.messageCompletion("SEND_ERROR", resolve, reject))
        }
    }

    @objc
    func actionButton(_ buttonId: String,
                      resolve: @escaping RCTPromiseResolveBlock,
                      reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.actionButton(id: buttonId, completion: self.messageCompletion("ACTION_ERROR", resolve, reject))
        }
    }

    @objc
    func urlButton(_ buttonId: String,
                   resolve: @escaping RCTPromiseResolveBlock,
                   reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.urlButton(id: buttonId) { _, error in
                if let error = error {
                    reject("URL_ERROR", RNBoostAIModule.message(for: error), error)
                } else {
                    resolve(NSNull())
                }
            }
        }
    }

    @objc
    func triggerAction(_ actionId: String,
                       resolve: @escaping RCTPromiseResolveBlock,
                       reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.triggerAction(id: actionId, completion: self.messageCompletion("TRIGGER_ERROR", resolve, reject))
        }
    }

    @objc
    func sendSmartReply(_ value: String,
                        resolve: @escaping RCTPromiseResolveBlock,
                        reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.smartReply(value: value, completion: self.messageCompletion("SMART_REPLY_ERROR", resolve, reject))
        }
    }

    @objc
    func sendHumanChatMessage(_ value: String,
                              resolve: @escaping RCTPromiseResolveBlock,
                              reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.humanChatPost(value: value, completion: self.messageCompletion("HUMAN_CHAT_ERROR", resolve, reject))
        }
    }

    /// `clientTyping(value:)` already sends TYPING (throttled, human-chat only); resolve its
    /// `ClientTyping` result like Android does.
    @objc
    func clientTyping(_ value: String,
                      resolve: @escaping RCTPromiseResolveBlock,
                      reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            let typing = ChatBackend.shared.clientTyping(value: value)
            resolve(["length": typing.length, "maxLength": typing.maxLength])
        }
    }

    // MARK: - Feedback

    @objc
    func sendFeedback(_ messageId: String,
                      value: NSNumber,
                      resolve: @escaping RCTPromiseResolveBlock,
                      reject: @escaping RCTPromiseRejectBlock) {
        let feedbackValue: FeedbackValue
        switch value.doubleValue {
        case 1: feedbackValue = .positive
        case -1: feedbackValue = .negative
        case 0: feedbackValue = .removePositive
        case -2: feedbackValue = .removeNegative
        default:
            reject("FEEDBACK_ERROR", "Invalid feedback value: \(value) (expected 1, -1, 0 or -2)", nil)
            return
        }
        DispatchQueue.main.async {
            ChatBackend.shared.feedback(id: messageId, value: feedbackValue,
                                        completion: self.messageCompletion("FEEDBACK_ERROR", resolve, reject))
        }
    }

    @objc
    func sendConversationFeedback(_ rating: NSNumber,
                                  text: String?,
                                  resolve: @escaping RCTPromiseResolveBlock,
                                  reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.conversationFeedback(rating: rating.intValue, text: text,
                                                    completion: self.messageCompletion("CONVERSATION_FEEDBACK_ERROR", resolve, reject))
        }
    }

    // MARK: - Human Chat

    @objc
    func poll(_ resolve: @escaping RCTPromiseResolveBlock,
              reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.poll(message: nil, completion: self.messageCompletion("POLL_ERROR", resolve, reject))
        }
    }

    @objc
    func pollStop(_ resolve: @escaping RCTPromiseResolveBlock,
                  reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.pollStop(message: nil, completion: self.messageCompletion("POLL_STOP_ERROR", resolve, reject))
        }
    }

    // MARK: - Files

    @objc
    func sendFiles(_ filesArray: [[String: Any]],
                   message: String?,
                   resolve: @escaping RCTPromiseResolveBlock,
                   reject: @escaping RCTPromiseRejectBlock) {
        // The SDK's `uploadFilesToAPI` is internal, so there is no public way to upload from here.
        reject("NOT_IMPLEMENTED", "File upload not yet implemented for iOS", nil)
    }

    // MARK: - Download

    @objc
    func downloadConversation(_ userToken: String?,
                              resolve: @escaping RCTPromiseResolveBlock,
                              reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.download(userToken: userToken,
                                        completion: self.messageCompletion("DOWNLOAD_ERROR", resolve, reject))
        }
    }

    // MARK: - State

    @objc
    func getMessages(_ resolve: @escaping RCTPromiseResolveBlock,
                     reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            resolve(ChatBackend.shared.messages.map { RNBoostAIMessageConverter.messageToDictionary($0) })
        }
    }

    // MARK: - UI

    @objc
    func openChatModal(_ customConfig: [String: Any]?) {
        DispatchQueue.main.async {
            // Prefer a per-call config, otherwise the global one set via setCustomConfig.
            var config = RNBoostAIModule.sharedCustomConfig
            if let customConfig = customConfig {
                do {
                    config = try RNBoostAIConfigConverter.chatConfig(from: customConfig)
                } catch {
                    // Void method: surface the problem in the device log and to JS error listeners.
                    let message = "openChatModal: invalid customConfig, using the config from setCustomConfig instead (\(error))"
                    NSLog("[BoostAI] %@", message)
                    if !self.observationTokens.isEmpty {
                        self.sendEvent(withName: RNBoostAIModule.eventError,
                                       body: ["error": message, "code": "CONFIG_ERROR"])
                    }
                }
            }

            guard let presenter = RCTPresentedViewController() else {
                NSLog("[BoostAI] openChatModal: no view controller to present from")
                return
            }

            let chatVC = ChatViewController(backend: ChatBackend.shared, customConfig: config)
            let navVC = UINavigationController(rootViewController: chatVC)
            navVC.modalPresentationStyle = .fullScreen

            // Unlike the floating avatar, ChatViewController does not publish chatPanelOpened when
            // presented by the host, so publish it once the panel is actually on screen.
            presenter.present(navVC, animated: true) {
                BoostUIEvents.shared.publishEvent(event: .chatPanelOpened)
            }
        }
    }
}

/// RESUME command with every field the SDK's (non-constructible) `CommandResume` encodes,
/// using the same wire keys.
private struct RNBoostAIResumeCommand: ConversationProtocol {
    var command = Command.RESUME
    var filterValues: [String]?
    var conversationId: String?
    var userToken: String?
    var language: String?
    var clean: Bool?
    var skill: String?
    var skipWelcomeMessage: Bool
    var customPayload: AnyCodable?

    init(filterValues: [String]?, conversationId: String?, userToken: String?, language: String?,
         clean: Bool?, skill: String?, skipWelcomeMessage: Bool, customPayload: AnyCodable?) {
        self.filterValues = filterValues
        self.conversationId = conversationId
        self.userToken = userToken
        self.language = language
        self.clean = clean
        self.skill = skill
        self.skipWelcomeMessage = skipWelcomeMessage
        self.customPayload = customPayload
    }

    private enum CodingKeys: String, CodingKey {
        case command
        case filterValues = "filter_values"
        case conversationId = "conversation_id"
        case userToken = "user_token"
        case language
        case clean
        case skill
        case skipWelcomeMessage = "skip_welcome_message"
        case customPayload = "custom_payload"
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(command, forKey: .command)
        try container.encodeIfPresent(filterValues, forKey: .filterValues)
        try container.encodeIfPresent(conversationId, forKey: .conversationId)
        try container.encodeIfPresent(userToken, forKey: .userToken)
        try container.encodeIfPresent(language, forKey: .language)
        try container.encodeIfPresent(clean, forKey: .clean)
        try container.encodeIfPresent(skill, forKey: .skill)
        try container.encode(skipWelcomeMessage, forKey: .skipWelcomeMessage)
        try container.encodeIfPresent(customPayload, forKey: .customPayload)
    }
}
