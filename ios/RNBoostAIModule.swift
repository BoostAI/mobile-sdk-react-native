//
//  RNBoostAIModule.swift
//  BoostAI React Native
//
//  Main TurboModule implementation in Swift
//

import Foundation
import React
import BoostAI

@objc(RNBoostAIModule)
class RNBoostAIModule: NSObject {

    @objc
    static func moduleName() -> String {
        return "BoostAI"
    }

    @objc
    static func requiresMainQueueSetup() -> Bool {
        return true
    }

    private var bridge: RCTBridge?
    private var observationTokens: [ObservationToken] = []

    /// Custom config set from JS via `setCustomConfig`. iOS applies custom config per-view
    /// (ChatViewController / AgentAvatarView), so it is stored here and read by the view managers
    /// and `openChatModal`.
    static var sharedCustomConfig: ChatConfig?

    @objc
    func setBridge(_ bridge: RCTBridge) {
        self.bridge = bridge
        registerObservers()
    }

    override init() {
        super.init()
    }

    deinit {
        // Clean up observers
        for token in observationTokens {
            token.cancel()
        }
    }

    // MARK: - Observer Registration

    private func registerObservers() {
        // Message Observer
        let messageToken = ChatBackend.shared.addMessageObserver(self) { [weak self] message, error in
            self?.handleMessageReceived(message: message, error: error)
        }
        observationTokens.append(messageToken)

        // Config Observer
        let configToken = ChatBackend.shared.addConfigObserver(self) { [weak self] config, error in
            self?.handleConfigReceived(config: config, error: error)
        }
        observationTokens.append(configToken)

        // Event Observer
        let eventToken = ChatBackend.shared.addEventObserver(self) { [weak self] type, detail in
            self?.handleBackendEvent(type: type, detail: detail)
        }
        observationTokens.append(eventToken)

        // UI Event Observer (chat panel / menu / feedback / link events)
        let uiEventToken = BoostUIEvents.shared.addEventObserver(self) { [weak self] event, detail in
            self?.handleUIEvent(event: event, detail: detail)
        }
        observationTokens.append(uiEventToken)
    }

    private func handleUIEvent(event: BoostUIEvents.Event, detail: Any?) {
        guard let bridge = bridge else { return }
        var body: [String: Any] = ["event": event.rawValue]
        switch detail {
        case let value as String: body["detail"] = value
        case let value as NSNumber: body["detail"] = value
        case .some(let value): body["detail"] = String(describing: value)
        case .none: break
        }
        bridge.eventDispatcher().sendDeviceEvent(withName: "BoostAI:onUIEvent", body: body)
    }

    private func handleMessageReceived(message: APIMessage?, error: Error?) {
        guard let bridge = bridge else { return }

        if let error = error {
            emitError(error: error)
        } else if let message = message {
            let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
            bridge.eventDispatcher().sendDeviceEvent(withName: "BoostAI:onMessageReceived",
                                                     body: ["message": messageDict])
        }
    }

    private func handleConfigReceived(config: ChatConfig?, error: Error?) {
        guard let bridge = bridge else { return }

        if let error = error {
            emitError(error: error)
        } else if let config = config {
            let configDict = RNBoostAIConfigConverter.configToDictionary(config)
            bridge.eventDispatcher().sendDeviceEvent(withName: "BoostAI:onConfigReceived",
                                                     body: ["config": configDict])
        }
    }

    private func handleBackendEvent(type: String, detail: Any?) {
        guard let bridge = bridge else { return }

        var eventDict: [String: Any] = ["type": type]
        if let detail = detail {
            eventDict["detail"] = detail
        }
        bridge.eventDispatcher().sendDeviceEvent(withName: "BoostAI:onBackendEvent", body: eventDict)
    }

    private func emitError(error: Error) {
        guard let bridge = bridge else { return }
        bridge.eventDispatcher().sendDeviceEvent(withName: "BoostAI:onError",
                                                 body: ["error": error.localizedDescription])
    }

    // MARK: - Initialization & Configuration

    @objc
    func initialize(_ domain: String,
                   resolve: @escaping RCTPromiseResolveBlock,
                   reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.domain = domain
            ChatBackend.shared.onReady { config, error in
                if let error = error {
                    reject("INIT_ERROR", error.localizedDescription, error)
                } else if let config = config {
                    let configDict = RNBoostAIConfigConverter.configToDictionary(config)
                    resolve(configDict)
                } else {
                    reject("INIT_ERROR", "No config received", nil)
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
                // ChatConfig is Decodable; the converter handles the camelCase→dot message-key mapping.
                let config = try RNBoostAIConfigConverter.chatConfig(from: configDict)
                RNBoostAIModule.sharedCustomConfig = config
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
            if let config = ChatBackend.shared.config {
                let configDict = RNBoostAIConfigConverter.configToDictionary(config)
                resolve(configDict)
            } else {
                resolve([:])
            }
        }
    }

    @objc
    func setLanguageCode(_ languageCode: String) {
        DispatchQueue.main.async {
            ChatBackend.shared.languageCode = languageCode
        }
    }

    @objc
    func setUserToken(_ userToken: String?) {
        DispatchQueue.main.async {
            ChatBackend.shared.userToken = userToken
        }
    }

    @objc
    func setConversationId(_ conversationId: String?) {
        DispatchQueue.main.async {
            ChatBackend.shared.conversationId = conversationId
        }
    }

    @objc
    func getConversationId(_ resolve: @escaping RCTPromiseResolveBlock,
                          reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            resolve(ChatBackend.shared.conversationId)
        }
    }

    @objc
    func setCertificatePinningEnabled(_ enabled: Bool) {
        DispatchQueue.main.async {
            if #available(iOS 12, *) {
                ChatBackend.shared.isCertificatePinningEnabled = enabled
            }
        }
    }

    @objc
    func registerFont(_ name: String, resourceId: NSNumber) {
        // Not applicable on iOS — fonts are supplied through the chat config.
    }

    // MARK: - Backend properties

    @objc
    func setCustomPayload(_ payload: [String: Any]?) {
        DispatchQueue.main.async {
            ChatBackend.shared.customPayload = payload != nil ? AnyCodable(payload) : nil
        }
    }

    @objc
    func setFilterValues(_ values: [String]) {
        DispatchQueue.main.async { ChatBackend.shared.filterValues = values }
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
            ChatBackend.shared.loginEvent(userToken: userToken) { message, error in
                if let error = error {
                    reject("LOGIN_EVENT_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    resolve(RNBoostAIMessageConverter.messageToDictionary(message))
                } else {
                    reject("LOGIN_EVENT_ERROR", "No response", nil)
                }
            }
        }
    }

    // MARK: - Conversation Control

    @objc
    func start(_ options: [String: Any]?,
              resolve: @escaping RCTPromiseResolveBlock,
              reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.start(message: self.buildCommandStart(options)) { message, error in
                if let error = error {
                    reject("START_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("START_ERROR", "No response", nil)
                }
            }
        }
    }

    @objc
    func stop(_ resolve: @escaping RCTPromiseResolveBlock,
             reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.stop(message: nil) { message, error in
                if let error = error {
                    reject("STOP_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("STOP_ERROR", "No response", nil)
                }
            }
        }
    }

    @objc
    func resume(_ options: [String: Any]?,
               resolve: @escaping RCTPromiseResolveBlock,
               reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.resume(message: nil) { message, error in
                if let error = error {
                    reject("RESUME_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("RESUME_ERROR", "No response", nil)
                }
            }
        }
    }

    @objc
    func delete(_ resolve: @escaping RCTPromiseResolveBlock,
               reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.delete(message: nil) { message, error in
                if let error = error {
                    reject("DELETE_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("DELETE_ERROR", "No response", nil)
                }
            }
        }
    }

    @objc
    func resetConversation() {
        DispatchQueue.main.async {
            // Match the SDK's own reset (also clears userToken, reference, lastResponse).
            ChatBackend.shared.resetConversationState()
        }
    }

    /// Build a `CommandStart` from the JS `start(options)` object, or nil when no options are given.
    /// (Note: iOS `CommandResume` has no public initializer, so `resume` options are not supported.)
    private func buildCommandStart(_ options: [String: Any]?) -> CommandStart? {
        guard let opt = options, !opt.isEmpty else { return nil }
        var customPayload: AnyCodable?
        if let payload = opt["customPayload"] {
            customPayload = AnyCodable(payload)
        }
        return CommandStart(
            userToken: opt["userToken"] as? String,
            language: opt["language"] as? String,
            filterValues: opt["filterValues"] as? [String],
            contextTopicIntentId: opt["contextIntentId"] as? Int,
            triggerAction: opt["triggerAction"] as? Int,
            authTriggerAction: opt["authTriggerAction"] as? Int,
            skill: opt["skill"] as? String,
            clean: opt["clean"] as? Bool,
            clientTimezone: nil,
            customPayload: customPayload,
            preferredClientLanguages: opt["preferredClientLanguages"] as? [String],
            skipWelcomeMessage: opt["skipWelcomeMessage"] as? Bool
        )
    }

    // MARK: - Messaging

    @objc
    func sendMessage(_ text: String,
                    resolve: @escaping RCTPromiseResolveBlock,
                    reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.message(value: text) { message, error in
                if let error = error {
                    reject("SEND_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("SEND_ERROR", "No response", nil)
                }
            }
        }
    }

    @objc
    func actionButton(_ buttonId: String,
                     resolve: @escaping RCTPromiseResolveBlock,
                     reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.actionButton(id: buttonId) { message, error in
                if let error = error {
                    reject("ACTION_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("ACTION_ERROR", "No response", nil)
                }
            }
        }
    }

    @objc
    func urlButton(_ buttonId: String,
                  resolve: @escaping RCTPromiseResolveBlock,
                  reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.urlButton(id: buttonId) { message, error in
                if let error = error {
                    reject("ACTION_ERROR", error.localizedDescription, error)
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
            ChatBackend.shared.triggerAction(id: actionId) { message, error in
                if let error = error {
                    reject("ACTION_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("ACTION_ERROR", "No response", nil)
                }
            }
        }
    }

    @objc
    func sendSmartReply(_ value: String,
                       resolve: @escaping RCTPromiseResolveBlock,
                       reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.smartReply(value: value) { message, error in
                if let error = error {
                    reject("SMART_REPLY_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("SMART_REPLY_ERROR", "No response", nil)
                }
            }
        }
    }

    @objc
    func sendHumanChatMessage(_ value: String,
                             resolve: @escaping RCTPromiseResolveBlock,
                             reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.humanChatPost(value: value) { message, error in
                if let error = error {
                    reject("SEND_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("SEND_ERROR", "No response", nil)
                }
            }
        }
    }

    @objc
    func clientTyping(_ value: String,
                     resolve: @escaping RCTPromiseResolveBlock,
                     reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            _ = ChatBackend.shared.clientTyping(value: value)
            ChatBackend.shared.typing { message, error in
                if let error = error {
                    reject("TYPING_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("TYPING_ERROR", "No response", nil)
                }
            }
        }
    }

    // MARK: - Feedback

    @objc
    func sendFeedback(_ messageId: String,
                     value: NSNumber,
                     resolve: @escaping RCTPromiseResolveBlock,
                     reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            let feedbackValue: FeedbackValue = value.intValue > 0 ? .positive : .negative
            ChatBackend.shared.feedback(id: messageId, value: feedbackValue) { message, error in
                if let error = error {
                    reject("FEEDBACK_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("FEEDBACK_ERROR", "No response", nil)
                }
            }
        }
    }

    @objc
    func sendConversationFeedback(_ rating: NSNumber,
                                  text: String?,
                                  resolve: @escaping RCTPromiseResolveBlock,
                                  reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.conversationFeedback(rating: rating.intValue, text: text) { message, error in
                if let error = error {
                    reject("FEEDBACK_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("FEEDBACK_ERROR", "No response", nil)
                }
            }
        }
    }

    // MARK: - Human Chat

    @objc
    func poll(_ resolve: @escaping RCTPromiseResolveBlock,
             reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.poll(message: nil) { message, error in
                if let error = error {
                    reject("POLL_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("POLL_ERROR", "No response", nil)
                }
            }
        }
    }

    @objc
    func pollStop(_ resolve: @escaping RCTPromiseResolveBlock,
                 reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.pollStop(message: nil) { message, error in
                if let error = error {
                    reject("POLL_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("POLL_ERROR", "No response", nil)
                }
            }
        }
    }

    // MARK: - Files

    @objc
    func sendFiles(_ filesArray: [[String: Any]],
                   message: String?,
                   resolve: @escaping RCTPromiseResolveBlock,
                   reject: @escaping RCTPromiseRejectBlock) {
        reject("NOT_IMPLEMENTED", "File upload not yet implemented for iOS", nil)
    }

    // MARK: - Download

    @objc
    func downloadConversation(_ userToken: String?,
                             resolve: @escaping RCTPromiseResolveBlock,
                             reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.download { message, error in
                if let error = error {
                    reject("DOWNLOAD_ERROR", error.localizedDescription, error)
                } else if let message = message {
                    let messageDict = RNBoostAIMessageConverter.messageToDictionary(message)
                    resolve(messageDict)
                } else {
                    reject("DOWNLOAD_ERROR", "No response", nil)
                }
            }
        }
    }

    // MARK: - State

    @objc
    func getMessages(_ resolve: @escaping RCTPromiseResolveBlock,
                    reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            let messagesArray = ChatBackend.shared.messages.map { message in
                RNBoostAIMessageConverter.messageToDictionary(message)
            }
            resolve(messagesArray)
        }
    }

    // MARK: - UI

    @objc
    func openChatModal(_ customConfig: [String: Any]?) {
        DispatchQueue.main.async(execute: {
            guard let rootVC = UIApplication.shared.windows.first?.rootViewController else { return }

            // Prefer a per-call config, otherwise the global one set via setCustomConfig.
            var config = RNBoostAIModule.sharedCustomConfig
            if let customConfig = customConfig,
               let decoded = try? RNBoostAIConfigConverter.chatConfig(from: customConfig) {
                config = decoded
            }

            let chatVC = ChatViewController(backend: ChatBackend.shared, customConfig: config)

            let navVC = UINavigationController(rootViewController: chatVC)
            navVC.modalPresentationStyle = .fullScreen

            var presentingVC: UIViewController = rootVC
            while let presented = presentingVC.presentedViewController {
                presentingVC = presented
            }
            presentingVC.present(navVC, animated: true)
        })
    }
}
