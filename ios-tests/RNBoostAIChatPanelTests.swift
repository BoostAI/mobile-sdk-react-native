//
//  RNBoostAIChatPanelTests.swift
//  boostai-react-native Unit Tests
//
//  `startPanelConversation` with several waiting panels (RNBoostAIChatPanels.startWaitingPanels):
//  exactly one START/RESUME goes out, and the released panels show the conversation with input
//  enabled. Runs against `ChatBackend.shared` with the chat endpoint answered by a URLProtocol stub,
//  so nothing leaves the machine.
//

import UIKit
import XCTest
import BoostAI
@testable import boostai_react_native

/// Answers every request with `responseJSON` and records the `command` of each request body.
private final class ChatStubProtocol: URLProtocol {
    static var commands: [String] = []
    static var responseJSON = ""
    private static let lock = NSLock()

    static func reset(response: String) {
        lock.lock(); defer { lock.unlock() }
        commands = []
        responseJSON = response
    }

    static var recorded: [String] {
        lock.lock(); defer { lock.unlock() }
        return commands
    }

    override class func canInit(with request: URLRequest) -> Bool {
        return request.url?.host == "chat-stub.invalid"
    }

    override class func canonicalRequest(for request: URLRequest) -> URLRequest {
        return request
    }

    override func startLoading() {
        let body = request.httpBody ?? request.httpBodyStream.map(Self.read) ?? Data()
        let command = (try? JSONSerialization.jsonObject(with: body) as? [String: Any])?["command"] as? String
        Self.lock.lock()
        Self.commands.append(command ?? "?")
        let json = Self.responseJSON
        Self.lock.unlock()

        let response = HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: "HTTP/1.1",
                                       headerFields: ["Content-Type": "application/json"])!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(json.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}

    private static func read(_ stream: InputStream) -> Data {
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buffer = [UInt8](repeating: 0, count: 4096)
        while stream.hasBytesAvailable {
            let count = stream.read(&buffer, maxLength: buffer.count)
            guard count > 0 else { break }
            data.append(buffer, count: count)
        }
        return data
    }
}

final class RNBoostAIChatPanelTests: XCTestCase {

    private let backend = ChatBackend.shared
    private var savedDomain = ""
    private var savedConfig: ChatConfig?

    private static func responseJSON(id: String, text: String) -> String {
        #"{ "conversation": { "id": "conv-1", "reference": "ref", "state": { "chat_status": "virtual_agent", "allow_delete_conversation": true } }, "response": { "id": "\#(id)", "source": "bot", "language": "en-US", "date_created": "2026-12-16T10:00:00.000", "elements": [ { "type": "text", "payload": { "text": "\#(text)" } } ] } }"#
    }

    override func setUpWithError() throws {
        try super.setUpWithError()
        URLProtocol.registerClass(ChatStubProtocol.self)
        savedDomain = backend.domain
        savedConfig = backend.config
        backend.domain = "chat-stub.invalid"
        // `onReady` answers from the cached config, so no config request is made.
        backend.config = try decodeServerConfig("{}")
        RNBoostAIModule.resetConversationState()
    }

    override func tearDown() {
        URLProtocol.unregisterClass(ChatStubProtocol.self)
        RNBoostAIModule.resetConversationState()
        backend.domain = savedDomain
        backend.config = savedConfig
        super.tearDown()
    }

    private func waitingPanel() -> RNBoostAIChatViewController {
        let panel = RNBoostAIChatViewController(customConfig: nil, isEmbedded: true, isDialog: false,
                                                startConversationOnLoad: false)
        panel.loadViewIfNeeded()  // registers it as waiting
        XCTAssertTrue(panel.isWaitingForStart)
        XCTAssertTrue(panel.isBlocked, "SDK default until a conversation is attached")
        return panel
    }

    private func waitUntil(_ description: String, timeout: TimeInterval = 5, _ condition: @escaping () -> Bool) {
        let done = expectation(description: description)
        func poll() {
            if condition() {
                done.fulfill()
            } else {
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.02, execute: poll)
            }
        }
        poll()
        wait(for: [done], timeout: timeout)
    }

    // MARK: - withoutUserToken

    func testWithoutUserTokenClearsTheTokenOnlyForTheBody() {
        backend.userToken = "secret"
        var seen: String? = "unset"
        RNBoostAIChatPanels.withoutUserToken(backend) { seen = backend.userToken }
        XCTAssertNil(seen)
        XCTAssertEqual(backend.userToken, "secret")

        backend.userToken = nil
        RNBoostAIChatPanels.withoutUserToken(backend) {}
        XCTAssertNil(backend.userToken, "a missing token stays missing")
    }

    // MARK: - startWaitingPanels

    func testNewConversationOneStartAndEveryPanelShowsIt() {
        ChatStubProtocol.reset(response: Self.responseJSON(id: "1", text: "Welcome"))
        let panels = [waitingPanel(), waitingPanel()]

        XCTAssertTrue(RNBoostAIChatPanels.startWaitingPanels(userToken: nil, customPayload: nil))

        waitUntil("both panels show the welcome") {
            panels.allSatisfy { $0.responses.map(\.id) == ["1"] }
        }
        XCTAssertEqual(ChatStubProtocol.recorded, ["START"], "exactly one command")
        for panel in panels {
            XCTAssertFalse(panel.isBlocked, "input enabled")
            XCTAssertFalse(panel.isWaitingForStart)
        }
        XCTAssertFalse(RNBoostAIChatPanels.startWaitingPanels(userToken: nil, customPayload: nil),
                       "nothing left waiting")
    }

    func testExistingConversationWithUserTokenOneResumeAndNoExtraCommandForReleasedPanels() throws {
        // Messages exist and a user token is set: the started panel sends RESUME. The released panel
        // must replay the existing messages without a second RESUME (the SDK's
        // `startOrResumeConversation` would send one while a token is set).
        backend.messages = [try decodeAPIMessage(Self.responseJSON(id: "1", text: "Earlier"))]
        ChatStubProtocol.reset(response: Self.responseJSON(id: "2", text: "Resumed"))
        let panels = [waitingPanel(), waitingPanel()]

        XCTAssertTrue(RNBoostAIChatPanels.startWaitingPanels(userToken: "token", customPayload: nil))

        waitUntil("both panels show the resumed conversation") {
            panels.allSatisfy { $0.responses.map(\.id) == ["1", "2"] }
        }
        XCTAssertEqual(ChatStubProtocol.recorded, ["RESUME"], "exactly one command")
        XCTAssertEqual(backend.userToken, "token", "token restored after attaching")
        for panel in panels {
            XCTAssertFalse(panel.isBlocked, "input enabled")
        }
    }

    func testReleasedPanelKeepsWaitingWhileTheStartFails() {
        // An error response is not a message: a released panel must not attach to an empty backend.
        ChatStubProtocol.reset(response: "not json")
        let panels = [waitingPanel(), waitingPanel()]

        XCTAssertTrue(RNBoostAIChatPanels.startWaitingPanels(userToken: nil, customPayload: nil))
        waitUntil("the START was answered") { ChatStubProtocol.recorded == ["START"] }
        // Let the error reach the observers.
        let settled = expectation(description: "settled")
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { settled.fulfill() }
        wait(for: [settled], timeout: 2)

        XCTAssertTrue(backend.messages.isEmpty)
        XCTAssertEqual(panels.filter { $0.isBlocked }.count, 1, "the released panel is still blocked")

        // A later conversation (e.g. a retry) still reaches it.
        ChatStubProtocol.reset(response: Self.responseJSON(id: "1", text: "Welcome"))
        backend.start()
        waitUntil("both panels show the welcome") {
            panels.allSatisfy { $0.responses.map(\.id) == ["1"] }
        }
        XCTAssertTrue(panels.allSatisfy { !$0.isBlocked })
    }
}
