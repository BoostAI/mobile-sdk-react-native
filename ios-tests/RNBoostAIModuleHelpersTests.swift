//
//  RNBoostAIModuleHelpersTests.swift
//  boostai-react-native Unit Tests
//
//  Covers:
//    RNBoostAIMessageConverter.jsonSafe(_: Any) -> Any        (backend/UI event `detail`, customPayload)
//    RNBoostAIModule.message(for: Error) -> String             (promise rejection / onError message)
//    RNBoostAIModule.sendFeedback(_:value:resolve:reject:)     (rejection of unmapped values)
//    RNBoostAIModule.isInHumanChat(chatStatus:poll:lastResponse:) (isInHumanChat / allowPolling)
//    RNBoostAIModule.pollingAfterChatPanelGone(...)           (embedded chat closed / unmounted)
//    RNBoostAIModule.pollingAfterPresentedPanelDismissed(...)  (modal / avatar chat closed or minimized)
//    RNBoostAIModule.supersededInitializeMessage(_:current:)   (initialize overtaken by another)
//    RNBoostAIModule.resetConversationState()                  (resetConversation, domain switch)
//    RNBoostAIModule init                                      (JS reload clears explicit filter values)
//    UI event names: emitted as `BoostUIEvents.Event.rawValue` (RNBoostAIModule.registerObservers), so
//    the SDK raw values ARE the JS event names.
//

import UIKit
import XCTest
import BoostAI
@testable import boostai_react_native

/// Stand-in for the SDK's internal `SDKError` (same cases that matter): `message(for:)` recognises it
/// by the NSError domain suffix when it has no description of its own.
private enum SDKError: LocalizedError {
    case tooLong(String)
    case serverUnavailable

    var errorDescription: String? {
        switch self {
        case let .tooLong(message): return message
        case .serverUnavailable: return nil
        }
    }
}

final class RNBoostAIModuleHelpersTests: XCTestCase {

    // MARK: - UI event names

    /// `BoostAIEvent` in src/types/Events.ts.
    private static let jsEventNames: Set<String> = [
        "chatPanelOpened", "chatPanelClosed", "chatPanelMinimized", "conversationIdChanged",
        "conversationReferenceChanged", "messageSent", "menuOpened", "menuClosed", "privacyPolicyOpened",
        "conversationDownloaded", "conversationDeleted", "positiveMessageFeedbackGiven",
        "negativeMessageFeedbackGiven", "positiveConversationFeedbackGiven",
        "negativeConversationFeedbackGiven", "conversationFeedbackTextGiven", "actionLinkClicked",
        "externalLinkClicked", "filterValuesChanged",
    ]

    private static let sdkEvents: [BoostUIEvents.Event] = [
        .chatPanelOpened, .chatPanelClosed, .chatPanelMinimized, .conversationIdChanged, .messageSent,
        .menuOpened, .menuClosed, .privacyPolicyOpened, .conversationDownloaded, .conversationDeleted,
        .positiveMessageFeedbackGiven, .negativeMessageFeedbackGiven, .positiveConversationFeedbackGiven,
        .negativeConversationFeedbackGiven, .conversationFeedbackTextGiven, .actionLinkClicked,
        .externalLinkClicked, .conversationReferenceChanged, .filterValuesChanged,
    ]

    /// Exhaustive on purpose: a new SDK case fails to compile here. Add it to `sdkEvents` and to the
    /// TS `BoostAIEvent` union.
    private static func exhaustivenessGuard(_ event: BoostUIEvents.Event) {
        switch event {
        case .chatPanelOpened, .chatPanelClosed, .chatPanelMinimized, .conversationIdChanged,
             .messageSent, .menuOpened, .menuClosed, .privacyPolicyOpened, .conversationDownloaded,
             .conversationDeleted, .positiveMessageFeedbackGiven, .negativeMessageFeedbackGiven,
             .positiveConversationFeedbackGiven, .negativeConversationFeedbackGiven,
             .conversationFeedbackTextGiven, .actionLinkClicked, .externalLinkClicked,
             .conversationReferenceChanged, .filterValuesChanged:
            break
        }
    }

    func testSDKEventRawValuesMatchTSUnion() {
        Self.sdkEvents.forEach(Self.exhaustivenessGuard)
        XCTAssertEqual(Set(Self.sdkEvents.map(\.rawValue)), Self.jsEventNames,
                       "emitted names are SDK raw values and must equal the camelCase TS union")
    }

    func testEventNamesExposedToJS() {
        let module = RNBoostAIModule()
        XCTAssertEqual(module.supportedEvents(), [
            "BoostAI:onMessageReceived", "BoostAI:onConfigReceived", "BoostAI:onBackendEvent",
            "BoostAI:onError", "BoostAI:onUIEvent", "BoostAI:onUrlIntercepted",
        ])
    }

    // MARK: - Error messages

    func testMessageForNSErrorUsesLocalizedDescription() {
        let error = NSError(domain: NSURLErrorDomain, code: -1009,
                            userInfo: [NSLocalizedDescriptionKey: "The Internet connection appears to be offline."])
        XCTAssertEqual(RNBoostAIModule.message(for: error), "The Internet connection appears to be offline.")
    }

    func testMessageForSDKErrors() {
        XCTAssertEqual(RNBoostAIModule.message(for: SDKError.tooLong("Max 110 characters")), "Max 110 characters")
        XCTAssertEqual(RNBoostAIModule.message(for: SDKError.serverUnavailable), "Chat service is currently unavailable",
                       "serverUnavailable has no description of its own and must not surface a generic Cocoa message")
    }

    // MARK: - sendFeedback mapping (1 / -1 / 0 / -2)

    func testSendFeedbackRejectsUnmappedValues() {
        // Valid values (1, -1, 0, -2) go to the network; only the synchronous rejection path is unit-testable.
        let module = RNBoostAIModule()
        for value in [NSNumber(value: 2), NSNumber(value: 5), NSNumber(value: -3), NSNumber(value: 0.5)] {
            var rejection: (code: String?, message: String?)?
            module.sendFeedback("msg-1", value: value,
                                resolve: { _ in XCTFail("resolved for \(value)") },
                                reject: { code, message, _ in rejection = (code, message) })
            XCTAssertEqual(rejection?.code, "FEEDBACK_ERROR", "\(value)")
            XCTAssertEqual(rejection?.message, "Invalid feedback value: \(value) (expected 1, -1, 0 or -2)")
        }
    }

    // MARK: - jsonSafe (event detail / customPayload)

    func testJsonSafePassesJSONValuesThroughWithKinds() {
        let input: [String: Any] = ["id": 7, "ratio": 0.25, "on": true, "list": ["a", 1, false], "none": NSNull(),
                                    "nested": ["deep": ["x": 1.5]]]
        assertJSONEqual(RNBoostAIMessageConverter.jsonSafe(input), input)
    }

    func testJsonSafeTopLevelValues() {
        // `detail` is not always a dictionary: filterValuesChanged sends [String], some events a string.
        assertJSONEqual(RNBoostAIMessageConverter.jsonSafe(["private", "business"]), ["private", "business"])
        XCTAssertEqual(RNBoostAIMessageConverter.jsonSafe("conv-1") as? String, "conv-1")
        XCTAssertEqual(numberKind(RNBoostAIMessageConverter.jsonSafe(42)), .integer)
        XCTAssertEqual(numberKind(RNBoostAIMessageConverter.jsonSafe(true)), .bool)
        XCTAssertEqual(RNBoostAIMessageConverter.jsonSafe(URL(string: "https://example.com/a?b=1")!) as? String,
                       "https://example.com/a?b=1")
    }

    func testJsonSafeConvertsNonJSONValues() {
        let date = Date(timeIntervalSince1970: 1_796_120_130.123)
        let input: [String: Any] = [
            "url": URL(string: "https://example.com/x")!,
            "date": date,
            "codable": AnyCodable(["n": 1, "list": [AnyCodable("a")]]),
            "void": () as Any,
            "other": CGPoint(x: 1, y: 2),
        ]
        let out = RNBoostAIMessageConverter.jsonSafe(input) as? [String: Any]
        XCTAssertEqual(out?["url"] as? String, "https://example.com/x")
        XCTAssertEqual(out?["date"] as? String, "2026-12-01T10:15:30.123Z")
        assertJSONEqual(out?["codable"], ["n": 1, "list": ["a"]] as [String: Any], path: "codable")
        XCTAssertTrue(out?["void"] is NSNull)
        XCTAssertTrue(out?["other"] is String)
        XCTAssertTrue(JSONSerialization.isValidJSONObject(out ?? [:]), "bridge payload must be JSON-serialisable")
    }

    // MARK: - isInHumanChat (Android SDK 1.3.2 definition)

    private func lastResponse(status: String, poll: Bool?) throws -> APIMessage {
        let pollField = poll.map { #", "poll": \#($0)"# } ?? ""
        return try decodeAPIMessage(#"{ "conversation": { "state": { "chat_status": "\#(status)"\#(pollField) } } }"#)
    }

    func testIsInHumanChatForKnownStatusesUsesTheStickyPollFlag() throws {
        let assigned = try lastResponse(status: "assigned_to_human", poll: nil)
        XCTAssertTrue(RNBoostAIModule.isInHumanChat(chatStatus: .assigned_to_human, poll: true, lastResponse: assigned),
                      "the server omits poll on some responses; the merged flag still counts")
        XCTAssertTrue(RNBoostAIModule.isInHumanChat(chatStatus: .in_human_chat_queue, poll: true, lastResponse: nil))
        XCTAssertFalse(RNBoostAIModule.isInHumanChat(chatStatus: .assigned_to_human, poll: false, lastResponse: assigned))
        XCTAssertFalse(RNBoostAIModule.isInHumanChat(chatStatus: .in_human_chat_queue, poll: false, lastResponse: nil))
    }

    func testIsInHumanChatIsFalseForTheVirtualAgent() throws {
        XCTAssertFalse(RNBoostAIModule.isInHumanChat(chatStatus: .virtual_agent, poll: true, lastResponse: nil))
        let va = try lastResponse(status: "virtual_agent", poll: true)
        XCTAssertFalse(RNBoostAIModule.isInHumanChat(chatStatus: .virtual_agent, poll: true, lastResponse: va))
    }

    func testIsInHumanChatForUnrecognisedStatusUsesOnlyTheLastResponsesPoll() throws {
        // The iOS SDK keeps the previous chatStatus for an unknown one, so the backend may still say
        // assigned_to_human with a stale sticky poll flag.
        let unknownPolling = try lastResponse(status: "transferring_to_bot", poll: true)
        XCTAssertFalse(unknownPolling.conversation!.state.isChatStatusRecognized)
        XCTAssertTrue(RNBoostAIModule.isInHumanChat(chatStatus: .virtual_agent, poll: false, lastResponse: unknownPolling))
        let unknownNotPolling = try lastResponse(status: "transferring_to_bot", poll: false)
        XCTAssertFalse(RNBoostAIModule.isInHumanChat(chatStatus: .assigned_to_human, poll: true, lastResponse: unknownNotPolling))
        let unknownNoPoll = try lastResponse(status: "transferring_to_bot", poll: nil)
        XCTAssertFalse(RNBoostAIModule.isInHumanChat(chatStatus: .assigned_to_human, poll: true, lastResponse: unknownNoPoll))
    }

    // Not unit-testable yet: `emitError` builds `["error", "code"]` inline (TS `ErrorEvent.body` is
    // never set on iOS). Extract a pure `errorEventBody(_:) -> [String: Any]` to test it here.

    // MARK: - Polling after an embedded chat goes away

    /// Android: the removed fragment suspends polling; a chat view still on screen gets it back.
    func testPollingAfterChatPanelGone() {
        XCTAssertEqual(RNBoostAIModule.pollingAfterChatPanelGone(anotherPanelVisible: false, inHumanChat: false), .suspend)
        XCTAssertEqual(RNBoostAIModule.pollingAfterChatPanelGone(anotherPanelVisible: false, inHumanChat: true), .suspend)
        XCTAssertEqual(RNBoostAIModule.pollingAfterChatPanelGone(anotherPanelVisible: true, inHumanChat: false), .allow)
        XCTAssertEqual(RNBoostAIModule.pollingAfterChatPanelGone(anotherPanelVisible: true, inHumanChat: true), .allowAndRestart)
    }

    /// A presented panel (`openChatModal`, avatar) dismissed: the embedded-close rule; minimize
    /// leaves polling alone.
    func testPollingAfterPresentedPanelDismissed() {
        for another in [false, true] {
            for human in [false, true] {
                XCTAssertNil(RNBoostAIModule.pollingAfterPresentedPanelDismissed(minimized: true, anotherPanelVisible: another,
                                                                                 inHumanChat: human),
                             "minimize keeps polling (another: \(another), human: \(human))")
                XCTAssertEqual(RNBoostAIModule.pollingAfterPresentedPanelDismissed(minimized: false, anotherPanelVisible: another,
                                                                                   inHumanChat: human),
                               RNBoostAIModule.pollingAfterChatPanelGone(anotherPanelVisible: another, inHumanChat: human))
            }
        }
        XCTAssertEqual(RNBoostAIModule.pollingAfterPresentedPanelDismissed(minimized: false, anotherPanelVisible: false,
                                                                           inHumanChat: true), .suspend)
        XCTAssertEqual(RNBoostAIModule.pollingAfterPresentedPanelDismissed(minimized: false, anotherPanelVisible: true,
                                                                           inHumanChat: true), .allowAndRestart)
    }

    // MARK: - initialize superseded

    /// Same message as Android's `BoostAIModule.initialize`.
    func testSupersededInitializeMessage() {
        XCTAssertNil(RNBoostAIModule.supersededInitializeMessage("a.boost.ai", current: "a.boost.ai"))
        XCTAssertEqual(RNBoostAIModule.supersededInitializeMessage("a.boost.ai", current: "b.boost.ai"),
                       "initialize('a.boost.ai') was superseded by initialize('b.boost.ai')")
    }

    // MARK: - Conversation reset

    /// Android SDK 1.3.2 `resetConversationState()`: the conversation AND the human-chat/poll state.
    func testResetConversationStateLeavesHumanChat() throws {
        let backend = ChatBackend.shared
        let saved = (backend.chatStatus, backend.poll, backend.pollValue, backend.isBlocked)
        defer { (backend.chatStatus, backend.poll, backend.pollValue, backend.isBlocked) = saved }

        backend.messages = [try decodeAPIMessage(#"{ "conversation": { "id": "c", "state": { "chat_status": "assigned_to_human", "poll": true } } }"#)]
        backend.conversationId = "c"
        backend.userToken = "token"
        backend.chatStatus = .assigned_to_human
        backend.poll = true
        backend.pollValue = "42"
        backend.isBlocked = true
        XCTAssertTrue(RNBoostAIModule.isInHumanChat(backend))

        RNBoostAIModule.resetConversationState()

        XCTAssertFalse(RNBoostAIModule.isInHumanChat(backend))
        XCTAssertEqual(backend.chatStatus, .virtual_agent)
        XCTAssertFalse(backend.poll)
        XCTAssertNil(backend.pollValue)
        XCTAssertFalse(backend.isBlocked)
        XCTAssertTrue(backend.messages.isEmpty)
        XCTAssertNil(backend.conversationId)
        XCTAssertNil(backend.userToken)
        XCTAssertNil(backend.lastResponse)
    }

    // MARK: - JS reload

    private func drainMainQueue() {
        let drained = expectation(description: "main queue drained")
        DispatchQueue.main.async { drained.fulfill() }
        wait(for: [drained], timeout: 2)
    }

    /// The explicit-filter flag is JS state (Android keeps it per module instance): a new module, as
    /// created by a JS reload, must not inherit it, or config filter values would stay ignored.
    func testNewModuleClearsExplicitFilterValues() {
        let backend = ChatBackend.shared
        let savedFilterValues = backend.filterValues
        defer { backend.filterValues = savedFilterValues }

        let module = RNBoostAIModule()
        drainMainQueue()
        module.setFilterValues(["explicit"])
        drainMainQueue()
        XCTAssertEqual(RNBoostAIModule.explicitFilterValues, ["explicit"])

        _ = RNBoostAIModule()
        drainMainQueue()
        XCTAssertNil(RNBoostAIModule.explicitFilterValues)
        XCTAssertEqual(backend.filterValues, ["explicit"], "the backend keeps the values until the next config change")
    }
}
