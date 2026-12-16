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
    static let eventUrlIntercepted = "BoostAI:onUrlIntercepted"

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
            RNBoostAIModule.eventUrlIntercepted,
        ]
    }

    /// Set by the React Native instance (bridgeless) when the module is created: the element
    /// renderer creates its Fabric surfaces with it.
    @objc
    func setSurfacePresenter(_ surfacePresenter: RCTSurfacePresenterStub?) {
        RNBoostAIElementRenderer.shared.surfacePresenter = surfacePresenter
    }

    /// The element renderer and URL handling are JS state: a reload clears them, unless the new
    /// runtime already set its own.
    override func invalidate() {
        super.invalidate()
        DispatchQueue.main.async {
            RNBoostAIElementRenderer.shared.clearIfOwned(by: self)
            RNBoostAIUrlHandler.shared.resetIfOwned(by: self)
        }
    }

    /// Custom config set from JS via `setCustomConfig`. iOS applies custom config per-view
    /// (ChatViewController / AgentAvatarView), so it is stored here and read by the view managers
    /// and `openChatModal`.
    static var sharedCustomConfig: ChatConfig?

    /// Filter values set explicitly from JS (`setFilterValues` / `start({filterValues})`). They take
    /// precedence over `chatPanel.header.filters.filterValues` from the custom config. JS state: a
    /// new module (JS reload) starts without it, like Android's per-module flag. Main queue only.
    private(set) static var explicitFilterValues: [String]?

    override init() {
        super.init()
        // Queued before anything the new runtime calls, so it cannot undo a setFilterValues from it.
        DispatchQueue.main.async {
            RNBoostAIModule.explicitFilterValues = nil
        }
    }

    /// Only touched on the main queue.
    private var observationTokens: [ObservationToken] = []

    // MARK: - Event emission
    //
    // RCTEventEmitter calls startObserving/stopObserving as JS `NativeEventEmitter` subscriptions
    // come and go (via the inherited `addListener`/`removeListeners` exports), and stopObserving
    // again from `invalidate` on reload. SDK observers are only registered while JS is listening.

    /// Whether JS listens (main queue only). URL interception events are sent only then.
    private var hasListeners = false

    override func startObserving() {
        DispatchQueue.main.async {
            self.hasListeners = true
            self.registerObservers()
        }
    }

    override func stopObserving() {
        DispatchQueue.main.async {
            self.hasListeners = false
            self.cancelObservers()
        }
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
                    RNBoostAIModule.resetConversationState()
                    backend.config = nil
                    backend.vanId = nil
                }
                backend.domain = domain
            }

            let isFreshFetch = backend.config == nil
            backend.onReady { config, error in
                DispatchQueue.main.async {
                    if let error = error {
                        reject("INIT_ERROR", RNBoostAIModule.message(for: error), error)
                    } else if let superseded = RNBoostAIModule.supersededInitializeMessage(domain, current: backend.domain) {
                        // Like Android. The SDK stored this fetch's config regardless (`getConfig`
                        // sets `config`); keep the current domain's.
                        if config != nil {
                            backend.config = RNBoostAIModule.initializedConfig(for: backend.domain)
                        }
                        reject("INIT_ERROR", superseded, nil)
                    } else if let config = config {
                        // Undoes a superseded fetch's config that landed after this one.
                        backend.config = config
                        RNBoostAIModule.lastInitialized = (domain, config)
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

    /// The config the latest `initialize` resolved with. Main queue only.
    private static var lastInitialized: (domain: String, config: ChatConfig)?

    /// The current domain's config from `initialize`, `nil` while its fetch is still running (that
    /// fetch sets it).
    private static func initializedConfig(for domain: String) -> ChatConfig? {
        guard let last = lastInitialized, last.domain == domain else { return nil }
        return last.config
    }

    /// The rejection message for an `initialize(domain)` whose config arrived after another
    /// `initialize` switched to `current`; `nil` when it is still the current one. Same message as
    /// Android.
    static func supersededInitializeMessage(_ domain: String, current: String) -> String? {
        guard domain != current else { return nil }
        return "initialize('\(domain)') was superseded by initialize('\(current)')"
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

    /// No-op on iOS (Android maps `name` to an `R.font` resource). iOS config fonts are PostScript
    /// names of fonts the app bundles (`UIAppFonts`), resolved by `RNBoostAIConfigConverter`.
    @objc
    func registerFont(_ name: String, resourceId: NSNumber) {
    }

    /// `BoostAI.registerFont(name, { ios })`: `name` in `chatPanel.styling.fonts` resolves to the
    /// PostScript name `fontName`. Applies to configs set from now on (like Android).
    @objc
    func registerFontName(_ name: String, fontName: String) {
        DispatchQueue.main.async { RNBoostAIConfigConverter.registerFontAlias(name, fontName: fontName) }
    }

    /// `BoostAI.setElementRenderer` / `clearElementRenderer` (null).
    @objc
    func setElementRenderer(_ config: [String: Any]?) {
        DispatchQueue.main.async {
            guard let dict = config else {
                RNBoostAIElementRenderer.shared.set(nil, owner: self)
                return
            }
            guard let parsed = RNBoostAIElementRendererConfig(dictionary: dict) else {
                NSLog("[BoostAI] setElementRenderer: no componentName, ignoring %@", String(describing: dict))
                return
            }
            RNBoostAIElementRenderer.shared.set(parsed, owner: self)
        }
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
    func deleteConversation(_ resolve: @escaping RCTPromiseResolveBlock,
                            reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async {
            ChatBackend.shared.delete(message: nil, completion: self.messageCompletion("DELETE_ERROR", resolve, reject))
        }
    }

    /// Full conversation reset, matching Android SDK 1.3.2 `resetConversationState()`: the iOS SDK's
    /// version only clears messages, ids, userToken and lastResponse, so a reset during human chat
    /// would keep polling (POLLs without a conversation id) and keep reporting human-chat state.
    static func resetConversationState() {
        let backend = ChatBackend.shared
        backend.stopPolling()
        setPollingSuspended(false)
        backend.resetConversationState()
        backend.chatStatus = .virtual_agent
        backend.poll = false
        backend.pollValue = nil
        backend.isBlocked = false
    }

    @objc
    func resetConversation() {
        DispatchQueue.main.async {
            RNBoostAIModule.resetConversationState()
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

    // Polling controls. The iOS SDK only has startPolling/stopPolling; suspend/allow follow the
    // Android SDK 1.3.2 semantics (`pollingSuspended`) and are implemented here.

    /// Main queue only. Set by `suspendPolling`, cleared by `allowPolling`, `startPolling`, a
    /// conversation reset, and a chat panel becoming visible (the Android chat UI lifts the
    /// suspension on resume as well).
    private static var pollingSuspended = false
    private static var pollingGuardTokens: [ObservationToken] = []

    /// Like Android: clears a suspension, then starts the timer.
    @objc
    func startPolling() {
        DispatchQueue.main.async {
            RNBoostAIModule.setPollingSuspended(false)
            ChatBackend.shared.startPolling()
        }
    }

    /// Stops the timer only. The next human-chat response from the server starts it again (SDK
    /// behaviour on both platforms).
    @objc
    func stopPolling() {
        DispatchQueue.main.async { ChatBackend.shared.stopPolling() }
    }

    /// Stops the timer and keeps it stopped until `allowPolling`/`startPolling`.
    @objc
    func suspendPolling() {
        DispatchQueue.main.async {
            RNBoostAIModule.setPollingSuspended(true)
            ChatBackend.shared.stopPolling()
        }
    }

    /// Lifts the suspension and, like the SDK chat panel when it becomes visible, restarts polling
    /// right away if the conversation is in human chat.
    @objc
    func allowPolling() {
        DispatchQueue.main.async {
            RNBoostAIModule.setPollingSuspended(false)
            if RNBoostAIModule.isInHumanChat(ChatBackend.shared) {
                ChatBackend.shared.startPolling()
            }
        }
    }

    @objc
    func isInHumanChat(_ resolve: @escaping RCTPromiseResolveBlock,
                       reject: @escaping RCTPromiseRejectBlock) {
        DispatchQueue.main.async { resolve(RNBoostAIModule.isInHumanChat(ChatBackend.shared)) }
    }

    static func isInHumanChat(_ backend: ChatBackend) -> Bool {
        return isInHumanChat(chatStatus: backend.chatStatus, poll: backend.poll, lastResponse: backend.lastResponse)
    }

    /// Android SDK 1.3.2 `ChatBackend.isInHumanChat`: the merged (sticky) `poll` flag for the two
    /// human statuses; for a status the SDK does not recognise only the last response's own `poll`
    /// (the sticky flag may be residue from a finished human chat); never for the virtual agent.
    /// The iOS SDK decodes an unknown status as `virtual_agent` and keeps the previous `chatStatus`,
    /// so "unrecognised" is read from the last response's `isChatStatusRecognized`.
    static func isInHumanChat(chatStatus: ChatStatus, poll: Bool, lastResponse: APIMessage?) -> Bool {
        if let state = lastResponse?.conversation?.state, !state.isChatStatusRecognized {
            return state.poll == true
        }
        switch chatStatus {
        case .in_human_chat_queue, .assigned_to_human:
            return poll
        case .virtual_agent:
            return false
        }
    }

    /// The iOS SDK restarts the poll timer from inside its own response handling (`handleApiMessage`
    /// calls `startPolling()` for every human-chat response with `poll: true`), which a wrapper
    /// cannot intercept. While suspended, a message observer therefore stops the timer again after
    /// each response: `handleApiMessage` runs before the observers are notified, and the SDK's
    /// start/stop both hop to the main queue, so this stop always lands after the SDK's start.
    /// The window is one main-queue hop, far shorter than the poll interval, so no POLL is sent.
    ///
    /// A chat panel opening (avatar, `openChatModal`) lifts the suspension: its `viewWillAppear`
    /// restarts polling when in human chat, and the Android chat UI lifts a suspension on resume too.
    private static func setPollingSuspended(_ suspended: Bool) {
        pollingSuspended = suspended
        if suspended, pollingGuardTokens.isEmpty {
            let backend = ChatBackend.shared
            pollingGuardTokens.append(backend.addMessageObserver(backend) { message, _ in
                guard message != nil else { return }
                DispatchQueue.main.async {
                    if RNBoostAIModule.pollingSuspended { ChatBackend.shared.stopPolling() }
                }
            })
            pollingGuardTokens.append(BoostUIEvents.shared.addEventObserver(backend) { event, _ in
                if event == .chatPanelOpened { RNBoostAIModule.chatPanelBecameVisible() }
            })
        } else if !suspended {
            pollingGuardTokens.forEach { $0.cancel() }
            pollingGuardTokens.removeAll()
        }
    }

    /// A chat panel became visible (also called by the embedded `BoostAIChatView`, which publishes no
    /// `chatPanelOpened`).
    static func chatPanelBecameVisible() {
        DispatchQueue.main.async { setPollingSuspended(false) }
    }

    /// Main queue only. Whether `suspendPolling` is in effect.
    static var isPollingSuspended: Bool {
        return pollingSuspended
    }

    enum PollingAfterPanelGone: Equatable {
        /// No wrapper chat panel left on screen: `suspendPolling`.
        case suspend
        /// Another panel is on screen: `allowPolling` (lift a suspension) ...
        case allow
        /// ... and restart the timer, since the conversation is in human chat.
        case allowAndRestart
    }

    /// What happens to human-chat polling when an embedded chat is closed or unmounted. Same rule as
    /// the Android wrapper (the removed fragment's `onPause` suspends polling; `onFragmentRemoved`
    /// hands it back to a chat view still on screen). Minimize is not a "gone": polling carries on.
    static func pollingAfterChatPanelGone(anotherPanelVisible: Bool, inHumanChat: Bool) -> PollingAfterPanelGone {
        guard anotherPanelVisible else { return .suspend }
        return inHumanChat ? .allowAndRestart : .allow
    }

    /// The same for a presented panel (`openChatModal`, avatar) that was dismissed; `nil` (leave
    /// polling alone) when it was minimized.
    static func pollingAfterPresentedPanelDismissed(minimized: Bool, anotherPanelVisible: Bool,
                                                    inHumanChat: Bool) -> PollingAfterPanelGone? {
        guard !minimized else { return nil }
        return pollingAfterChatPanelGone(anotherPanelVisible: anotherPanelVisible, inHumanChat: inHumanChat)
    }

    /// A presented panel was dismissed (see `RNBoostAIChatViewController.viewDidDisappear`). Main
    /// queue only.
    static func presentedPanelDismissed(minimized: Bool, anotherPanelVisible: Bool) {
        apply(pollingAfterPresentedPanelDismissed(minimized: minimized, anotherPanelVisible: anotherPanelVisible,
                                                  inHumanChat: isInHumanChat(ChatBackend.shared)))
    }

    /// An embedded chat was closed or unmounted. Suspend (not just stop: the iOS SDK restarts the
    /// timer from every human-chat response, e.g. one in flight) unless another wrapper chat panel
    /// is on screen. Main queue only.
    static func chatPanelGone(anotherPanelVisible: Bool) {
        apply(pollingAfterChatPanelGone(anotherPanelVisible: anotherPanelVisible,
                                        inHumanChat: isInHumanChat(ChatBackend.shared)))
    }

    private static func apply(_ polling: PollingAfterPanelGone?) {
        let backend = ChatBackend.shared
        switch polling {
        case .suspend:
            setPollingSuspended(true)
            backend.stopPolling()
        case .allow:
            setPollingSuspended(false)
        case .allowAndRestart:
            setPollingSuspended(false)
            backend.startPolling()
        case nil:
            break
        }
    }

    // MARK: - Files

    /// Upload local files to the file-upload service, then post them as a FILES message.
    ///
    /// The upload mirrors SDK 1.3.5 `ChatBackend.uploadFilesToAPI`, which is internal (see
    /// `RNBoostAIFileUpload`). Error codes match Android: `FILE_ERROR` (bad input, no endpoint, no
    /// files, unreadable file), `FILE_UPLOAD_ERROR` (upload failed), `FILE_SEND_ERROR` (FILES post
    /// failed). Like the SDK, a transport failure of the upload is also published as `onError`.
    @objc
    func sendFiles(_ filesArray: [Any],
                   message: String?,
                   resolve: @escaping RCTPromiseResolveBlock,
                   reject: @escaping RCTPromiseRejectBlock) {
        let promise = RNBoostAISettleOnce(resolve: resolve, reject: reject)
        DispatchQueue.main.async {
            let backend = ChatBackend.shared
            let customSettings = RNBoostAIModule.sharedCustomConfig?.chatPanel?.settings
            let serverSettings = backend.config?.chatPanel?.settings
            // Same fallback order as Android: the headless bridge may not have the endpoint set
            // yet (the SDK chat panel normally copies it from the config).
            let endpoint = [backend.fileUploadServiceEndpointUrl,
                            serverSettings?.fileUploadServiceEndpointUrl,
                            customSettings?.fileUploadServiceEndpointUrl]
                .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .first { !$0.isEmpty }
            guard let endpoint = endpoint, let endpointURL = URL(string: endpoint) else {
                promise.reject("FILE_ERROR", "No file upload endpoint configured (fileUploadServiceEndpointUrl)")
                return
            }
            guard !filesArray.isEmpty else {
                promise.reject("FILE_ERROR", "No files provided")
                return
            }
            let inputs: [RNBoostAIFileUpload.Input]
            do {
                inputs = try filesArray.enumerated().map { try RNBoostAIFileUpload.input(from: $1, index: $0) }
            } catch {
                promise.reject("FILE_ERROR", RNBoostAIModule.message(for: error), error)
                return
            }
            backend.fileUploadServiceEndpointUrl = endpoint
            let fileExpirationSeconds = serverSettings?.fileExpirationSeconds ?? customSettings?.fileExpirationSeconds
            let pinning = backend.isCertificatePinningEnabled

            DispatchQueue.global(qos: .userInitiated).async {
                let parts: [RNBoostAIFileUpload.Part]
                do {
                    parts = try inputs.map {
                        RNBoostAIFileUpload.Part(fileName: $0.fileName, mimeType: $0.mimeType,
                                                 data: try Data(contentsOf: $0.url))
                    }
                } catch {
                    promise.reject("FILE_ERROR", "Cannot read file: \(RNBoostAIModule.message(for: error))", error)
                    return
                }
                let request = RNBoostAIFileUpload.request(endpoint: endpointURL,
                                                          fileExpirationSeconds: fileExpirationSeconds,
                                                          parts: parts)
                RNBoostAIFileUpload.upload(request, pinning: pinning) { [weak self] data, response, error in
                    if let error = error {
                        DispatchQueue.main.async {
                            if let self = self, !self.observationTokens.isEmpty { self.emitError(error) }
                        }
                        promise.reject("FILE_UPLOAD_ERROR", RNBoostAIModule.message(for: error), error)
                        return
                    }
                    guard let files = RNBoostAIFileUpload.uploadedFiles(from: data) else {
                        let status = (response as? HTTPURLResponse)?.statusCode
                        promise.reject("FILE_UPLOAD_ERROR", RNBoostAIFileUpload.noFilesMessage(statusCode: status))
                        return
                    }
                    DispatchQueue.main.async {
                        guard !promise.isSettled else { return }
                        ChatBackend.shared.sendFiles(files: files, message: message) { apiMessage, error in
                            if let error = error {
                                promise.reject("FILE_SEND_ERROR", RNBoostAIModule.message(for: error), error)
                            } else if let apiMessage = apiMessage {
                                promise.resolve(RNBoostAIMessageConverter.messageToDictionary(apiMessage))
                            } else {
                                promise.reject("FILE_SEND_ERROR", "No response")
                            }
                        }
                    }
                }
            }
        }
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

    /// `options`: `isDialog` (default true: full screen with close and minimize; false: a sheet the
    /// user swipes down to close, without close/minimize) and `startConversationOnLoad` (default true).
    @objc
    func openChatModal(_ customConfig: [String: Any]?, options: [String: Any]?) {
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

            let isDialog = options?["isDialog"] as? Bool ?? true
            // A presented ChatViewController publishes no chatPanelOpened itself; present() does,
            // once the panel is on screen.
            RNBoostAIChatPanels.present(from: presenter,
                                        customConfig: config,
                                        isDialog: isDialog,
                                        startConversationOnLoad: options?["startConversationOnLoad"] as? Bool ?? true,
                                        presentationStyle: isDialog ? .fullScreen : .pageSheet)
        }
    }

    /// Start the conversation in open panels waiting for it (`startConversationOnLoad: false`),
    /// with the given user token / custom payload. No-op when none is waiting.
    @objc
    func startPanelConversation(_ options: [String: Any]?) {
        DispatchQueue.main.async {
            let userToken = options?["userToken"] as? String
            let customPayload = RNBoostAIModule.anyCodable(options?["customPayload"])
            RNBoostAIChatPanels.startWaitingPanels(userToken: userToken, customPayload: customPayload)
        }
    }

    /// `BoostAI.setUrlHandling`; null restores the SDK default (in-app browser, nothing intercepted).
    @objc
    func setUrlHandling(_ config: [String: Any]?) {
        DispatchQueue.main.async {
            let handler = RNBoostAIUrlHandler.shared
            handler.set(config.map { RNBoostAIUrlHandlingConfig(dictionary: $0) }, owner: self)
            handler.onIntercept = { [weak self] url in
                guard let self = self, self.hasListeners else { return }
                self.sendEvent(withName: RNBoostAIModule.eventUrlIntercepted, body: ["url": url])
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

/// Settles an RN promise at most once, from any thread. Later calls are ignored.
final class RNBoostAISettleOnce {
    private let lock = NSLock()
    private var resolveBlock: RCTPromiseResolveBlock?
    private var rejectBlock: RCTPromiseRejectBlock?

    init(resolve: @escaping RCTPromiseResolveBlock, reject: @escaping RCTPromiseRejectBlock) {
        resolveBlock = resolve
        rejectBlock = reject
    }

    var isSettled: Bool {
        lock.lock()
        defer { lock.unlock() }
        return resolveBlock == nil
    }

    func resolve(_ value: Any?) {
        take()?.resolve(value)
    }

    func reject(_ code: String, _ message: String, _ error: Error? = nil) {
        take()?.reject(code, message, error)
    }

    private func take() -> (resolve: RCTPromiseResolveBlock, reject: RCTPromiseRejectBlock)? {
        lock.lock()
        defer { lock.unlock() }
        guard let resolve = resolveBlock, let reject = rejectBlock else { return nil }
        resolveBlock = nil
        rejectBlock = nil
        return (resolve, reject)
    }
}
