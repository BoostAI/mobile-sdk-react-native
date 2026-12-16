//
//  RNBoostAIInitializeTests.swift
//  boostai-react-native Unit Tests
//
//  `initialize` overtaken by another `initialize` with a different domain: like Android, the
//  superseded call rejects `INIT_ERROR` "initialize('a') was superseded by initialize('b')", its
//  config is not emitted and does not stay in `ChatBackend.config`; the current call resolves.
//  The config endpoints are answered by a URLProtocol stub, so nothing leaves the machine.
//

import XCTest
import BoostAI
@testable import boostai_react_native

/// Answers `POST https://<host>/api/chat_panel/v2` for `*.init-stub.invalid` with a config whose
/// `fileUploadServiceEndpointUrl` names the host, after `delays[host]` seconds.
private final class ConfigStubProtocol: URLProtocol {
    static var delays: [String: TimeInterval] = [:]
    private static let lock = NSLock()

    static func delay(for host: String) -> TimeInterval {
        lock.lock(); defer { lock.unlock() }
        return delays[host] ?? 0
    }

    override class func canInit(with request: URLRequest) -> Bool {
        return request.url?.host?.hasSuffix(".init-stub.invalid") == true
    }

    override class func canonicalRequest(for request: URLRequest) -> URLRequest {
        return request
    }

    override func startLoading() {
        let url = request.url!
        let host = url.host!
        DispatchQueue.global().asyncAfter(deadline: .now() + Self.delay(for: host)) { [self] in
            let json = #"{ "fileUploadServiceEndpointUrl": "https://\#(host)/upload" }"#
            let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1",
                                           headerFields: ["Content-Type": "application/json"])!
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Data(json.utf8))
            client?.urlProtocolDidFinishLoading(self)
        }
    }

    override func stopLoading() {}
}

final class RNBoostAIInitializeTests: XCTestCase {

    private let backend = ChatBackend.shared
    private var savedDomain = ""
    private var savedConfig: ChatConfig?

    private enum Outcome: Equatable {
        case resolved(endpoint: String?)
        case rejected(code: String?, message: String?)
    }

    override func setUp() {
        super.setUp()
        URLProtocol.registerClass(ConfigStubProtocol.self)
        savedDomain = backend.domain
        savedConfig = backend.config
        RNBoostAIModule.resetConversationState()
        // A domain from an earlier test: the first initialize below is then a domain switch too.
        backend.domain = "previous.init-stub.invalid"
        backend.config = nil
    }

    override func tearDown() {
        URLProtocol.unregisterClass(ConfigStubProtocol.self)
        ConfigStubProtocol.delays = [:]
        RNBoostAIModule.resetConversationState()
        backend.domain = savedDomain
        backend.config = savedConfig
        super.tearDown()
    }

    private func initialize(_ module: RNBoostAIModule, _ domain: String,
                            _ done: XCTestExpectation, into outcome: @escaping (Outcome) -> Void) {
        module.initialize(domain, resolve: { value in
            let settings = ((value as? [String: Any])?["chatPanel"] as? [String: Any])?["settings"] as? [String: Any]
            outcome(.resolved(endpoint: settings?["fileUploadServiceEndpointUrl"] as? String))
            done.fulfill()
        }, reject: { code, message, _ in
            outcome(.rejected(code: code, message: message))
            done.fulfill()
        })
    }

    private func endpoint(_ config: ChatConfig?) -> String? {
        return config?.chatPanel?.settings?.fileUploadServiceEndpointUrl
    }

    /// `delayA`/`delayB`: when each config response arrives.
    private func runTwoInitializes(delayA: TimeInterval, delayB: TimeInterval) -> (a: Outcome?, b: Outcome?) {
        ConfigStubProtocol.delays = ["a.init-stub.invalid": delayA, "b.init-stub.invalid": delayB]
        let module = RNBoostAIModule()
        var a: Outcome?
        var b: Outcome?
        let doneA = expectation(description: "initialize(a) settled")
        let doneB = expectation(description: "initialize(b) settled")
        initialize(module, "a.init-stub.invalid", doneA) { a = $0 }
        initialize(module, "b.init-stub.invalid", doneB) { b = $0 }
        wait(for: [doneA, doneB], timeout: 5)
        // Let a late SDK write of the superseded config land before checking `backend.config`.
        let drained = expectation(description: "main queue drained")
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.1) { drained.fulfill() }
        wait(for: [drained], timeout: 2)
        return (a, b)
    }

    private static let superseded = Outcome.rejected(
        code: "INIT_ERROR",
        message: "initialize('a.init-stub.invalid') was superseded by initialize('b.init-stub.invalid')")
    private static let resolvedB = Outcome.resolved(endpoint: "https://b.init-stub.invalid/upload")

    func testSupersededInitializeRejectsWhenItsConfigArrivesFirst() {
        let (a, b) = runTwoInitializes(delayA: 0, delayB: 0.3)
        XCTAssertEqual(a, Self.superseded)
        XCTAssertEqual(b, Self.resolvedB)
        XCTAssertEqual(backend.domain, "b.init-stub.invalid")
        XCTAssertEqual(endpoint(backend.config), "https://b.init-stub.invalid/upload")
    }

    /// The SDK stores every fetched config, also the superseded one that lands after the current
    /// domain's: it must not stay in `ChatBackend.config`.
    func testSupersededInitializeRejectsWhenItsConfigArrivesLast() {
        let (a, b) = runTwoInitializes(delayA: 0.3, delayB: 0)
        XCTAssertEqual(a, Self.superseded)
        XCTAssertEqual(b, Self.resolvedB)
        XCTAssertEqual(endpoint(backend.config), "https://b.init-stub.invalid/upload",
                       "the superseded fetch's config was replaced by the current domain's")
    }

    /// Same domain twice is not a supersede: both resolve.
    func testSameDomainTwiceResolvesBoth() {
        let module = RNBoostAIModule()
        var outcomes: [Outcome] = []
        let done = expectation(description: "both settled")
        done.expectedFulfillmentCount = 2
        initialize(module, "a.init-stub.invalid", done) { outcomes.append($0) }
        initialize(module, "a.init-stub.invalid", done) { outcomes.append($0) }
        wait(for: [done], timeout: 5)
        XCTAssertEqual(outcomes, Array(repeating: .resolved(endpoint: "https://a.init-stub.invalid/upload"), count: 2))
    }

    /// The superseded call's config is not published as `onConfigReceived`; the current one's is.
    func testOnlyTheCurrentConfigIsEmitted() {
        let module = EmitRecordingModule()
        module.startObserving()  // registers the SDK observers, as a JS listener would
        ConfigStubProtocol.delays = ["a.init-stub.invalid": 0, "b.init-stub.invalid": 0.2]
        let done = expectation(description: "both settled")
        done.expectedFulfillmentCount = 2
        initialize(module, "a.init-stub.invalid", done) { _ in }
        initialize(module, "b.init-stub.invalid", done) { _ in }
        wait(for: [done], timeout: 5)
        module.stopObserving()
        let drained = expectation(description: "main queue drained")
        DispatchQueue.main.async { drained.fulfill() }
        wait(for: [drained], timeout: 2)

        let endpoints = module.configEvents.map { body -> String? in
            let config = body["config"] as? [String: Any]
            let settings = (config?["chatPanel"] as? [String: Any])?["settings"] as? [String: Any]
            return settings?["fileUploadServiceEndpointUrl"] as? String
        }
        XCTAssertEqual(endpoints, ["https://b.init-stub.invalid/upload"])
    }
}

/// Records `onConfigReceived` instead of sending it over a bridge (there is none in a unit test).
private final class EmitRecordingModule: RNBoostAIModule {
    var configEvents: [[String: Any]] = []

    override func sendEvent(withName name: String!, body: Any!) {
        if name == RNBoostAIModule.eventConfigReceived, let body = body as? [String: Any] {
            configEvents.append(body)
        }
    }
}
