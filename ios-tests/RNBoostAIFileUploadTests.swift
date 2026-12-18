//
//  RNBoostAIFileUploadTests.swift
//  boostai-react-native Unit Tests
//
//  Covers:
//    RNBoostAIFileUpload  (sendFiles input parsing, name/MIME derivation, multipart request built like
//                          SDK 1.3.5 `uploadFilesToAPI`, upload response decoding)
//    RNBoostAISettleOnce  (a promise settles exactly once)
//    RNBoostAIModule.sendFiles FILE_ERROR paths that need no network
//

import UIKit
import XCTest
import BoostAI
@testable import boostai_react_native

final class RNBoostAIFileUploadTests: XCTestCase {

    // MARK: - URI

    func testFileURLAcceptsFileURIsAndAbsolutePaths() {
        XCTAssertEqual(RNBoostAIFileUpload.fileURL(from: "file:///tmp/a.txt")?.path, "/tmp/a.txt")
        XCTAssertEqual(RNBoostAIFileUpload.fileURL(from: "file:///tmp/my%20file.txt")?.path, "/tmp/my file.txt")
        XCTAssertEqual(RNBoostAIFileUpload.fileURL(from: "/var/mobile/a b.pdf")?.path, "/var/mobile/a b.pdf")
        XCTAssertTrue(RNBoostAIFileUpload.fileURL(from: "/tmp/a.txt")?.isFileURL == true)
    }

    func testFileURLRejectsNonLocalURIs() {
        for uri in ["https://example.com/a.txt", "content://media/1", "a.txt", "", "file://"] {
            XCTAssertNil(RNBoostAIFileUpload.fileURL(from: uri), uri)
        }
    }

    // MARK: - Name

    func testFileNameFromURIOrProvided() {
        let url = URL(fileURLWithPath: "/tmp/dir/my report.pdf")
        XCTAssertEqual(RNBoostAIFileUpload.fileName(for: url, provided: nil), "my report.pdf")
        XCTAssertEqual(RNBoostAIFileUpload.fileName(for: url, provided: "custom.pdf"), "custom.pdf")
        XCTAssertEqual(RNBoostAIFileUpload.fileName(for: URL(string: "file:///tmp/a%22b.txt")!, provided: nil), "a\"b.txt",
                       "decoded; quotes are stripped later in the multipart header")
    }

    func testFileNameReplacesPathSeparatorsLikeAndroid() {
        let url = URL(fileURLWithPath: "/tmp/x")
        XCTAssertEqual(RNBoostAIFileUpload.fileName(for: url, provided: "dir/qa.txt"), "dir_qa.txt")
        XCTAssertEqual(RNBoostAIFileUpload.fileName(for: url, provided: "dir\\qa.txt"), "dir_qa.txt")
    }

    func testFileNameFallback() {
        XCTAssertEqual(RNBoostAIFileUpload.fileName(for: URL(fileURLWithPath: "/"), provided: nil), "file")
    }

    // MARK: - MIME type

    func testMimeTypeFromExtension() {
        let cases = ["a.txt": "text/plain", "a.png": "image/png", "a.JPG": "image/jpeg", "a.jpeg": "image/jpeg",
                     "a.pdf": "application/pdf", "a.json": "application/json", "a.gif": "image/gif"]
        for (name, expected) in cases {
            XCTAssertEqual(RNBoostAIFileUpload.mimeType(forFileName: name, provided: nil), expected, name)
        }
    }

    func testMimeTypeFallsBackToOctetStream() {
        XCTAssertEqual(RNBoostAIFileUpload.mimeType(forFileName: "README", provided: nil), "application/octet-stream")
        XCTAssertEqual(RNBoostAIFileUpload.mimeType(forFileName: "a.qqqzzz", provided: nil), "application/octet-stream")
    }

    func testProvidedMimeTypeWins() {
        XCTAssertEqual(RNBoostAIFileUpload.mimeType(forFileName: "a.txt", provided: "text/csv"), "text/csv")
    }

    // MARK: - JS entry

    func testInputFromJSEntry() throws {
        let input = try RNBoostAIFileUpload.input(from: ["uri": "file:///tmp/notes.txt"], index: 0)
        XCTAssertEqual(input, RNBoostAIFileUpload.Input(url: URL(fileURLWithPath: "/tmp/notes.txt"),
                                                        fileName: "notes.txt", mimeType: "text/plain"))
    }

    func testInputAcceptsNameTypeAndAndroidAliases() throws {
        let a = try RNBoostAIFileUpload.input(from: ["uri": "/tmp/x", "name": "a.pdf", "type": "application/x-a"], index: 0)
        XCTAssertEqual(a.fileName, "a.pdf")
        XCTAssertEqual(a.mimeType, "application/x-a")
        let b = try RNBoostAIFileUpload.input(from: ["uri": "/tmp/x", "filename": "b.png", "mimeType": "image/x-b"], index: 0)
        XCTAssertEqual(b.fileName, "b.png")
        XCTAssertEqual(b.mimeType, "image/x-b")
        let c = try RNBoostAIFileUpload.input(from: ["uri": "/tmp/c.png", "name": "  ", "type": NSNull()], index: 0)
        XCTAssertEqual(c.fileName, "c.png", "blank name falls back to the URI")
        XCTAssertEqual(c.mimeType, "image/png")
    }

    func testInputRejectsBadEntries() {
        let cases: [(Any, String)] = [
            ("file:///tmp/a.txt", "File entry 2 is not an object"),
            (["name": "a.txt"], "File entry 2 is missing 'uri'"),
            (["uri": ""], "File entry 2 is missing 'uri'"),
            (["uri": "https://example.com/a.txt"],
             "File entry 2: unsupported uri 'https://example.com/a.txt' (expected a file:// URI or an absolute path)"),
        ]
        for (entry, message) in cases {
            XCTAssertThrowsError(try RNBoostAIFileUpload.input(from: entry, index: 2)) { error in
                XCTAssertEqual(RNBoostAIModule.message(for: error), message)
            }
        }
    }

    // MARK: - Multipart body (SDK 1.3.5 dataToFormData / stringToFormData)

    func testMultipartBodyMatchesSDKLayout() {
        let parts = [
            RNBoostAIFileUpload.Part(fileName: "a.txt", mimeType: "text/plain", data: Data("hello".utf8)),
            RNBoostAIFileUpload.Part(fileName: "b.png", mimeType: "image/png", data: Data([0x89, 0x50])),
        ]
        let body = RNBoostAIFileUpload.multipartBody(parts: parts, boundary: "BOUNDARY")
        var expected = Data((
            "--BOUNDARY\r\n" +
            "Content-Disposition: form-data; name=\"inline_download\"\r\n" +
            "Content-Type: text/plain; charset=UTF-8\r\n" +
            "\r\n" +
            "true\r\n" +
            "--BOUNDARY\r\n" +
            "Content-Disposition: form-data; name=\"files\"; filename=\"a.txt\"\r\n" +
            "Content-Type: text/plain\r\n" +
            "\r\n" +
            "hello\r\n" +
            "--BOUNDARY\r\n" +
            "Content-Disposition: form-data; name=\"files\"; filename=\"b.png\"\r\n" +
            "Content-Type: image/png\r\n" +
            "\r\n").utf8)
        expected.append(Data([0x89, 0x50]))
        expected.append(Data("\r\n--BOUNDARY--\r\n".utf8))
        XCTAssertEqual(body, expected, String(decoding: body, as: UTF8.self))
    }

    func testFileNameEscapingInDisposition() {
        XCTAssertEqual(RNBoostAIFileUpload.escapedFileName("a\"b\r\nc.txt"), "abc.txt")
        let part = RNBoostAIFileUpload.Part(fileName: "x\".txt\r\nX-Injected: 1", mimeType: "text/plain", data: Data())
        let text = String(decoding: RNBoostAIFileUpload.filePart(part, boundary: "B"), as: UTF8.self)
        XCTAssertTrue(text.contains("filename=\"x.txtX-Injected: 1\"\r\n"), text)
        XCTAssertEqual(text.components(separatedBy: "\r\n").count, 6, "no extra header line: \(text)")
    }

    func testRequestHeadersAndExpiry() throws {
        let part = RNBoostAIFileUpload.Part(fileName: "a.txt", mimeType: "text/plain", data: Data("hi".utf8))
        let endpoint = URL(string: "https://upload.example.com/api/upload?old=1")!
        let request = RNBoostAIFileUpload.request(endpoint: endpoint, fileExpirationSeconds: 3600,
                                                  parts: [part], boundary: "XYZ")
        XCTAssertEqual(request.httpMethod, "POST")
        XCTAssertEqual(request.url?.absoluteString, "https://upload.example.com/api/upload?expiry=3600",
                       "the SDK replaces the query with expiry")
        XCTAssertEqual(request.value(forHTTPHeaderField: "Content-Type"), "multipart/form-data; boundary=XYZ")
        let body = try XCTUnwrap(request.httpBody)
        XCTAssertEqual(request.value(forHTTPHeaderField: "Content-Length"), String(body.count))
        XCTAssertEqual(body, RNBoostAIFileUpload.multipartBody(parts: [part], boundary: "XYZ"))
    }

    func testRequestWithoutExpiryKeepsEndpoint() {
        let endpoint = URL(string: "https://upload.example.com/api/upload?keep=1")!
        XCTAssertEqual(RNBoostAIFileUpload.uploadURL(endpoint: endpoint, fileExpirationSeconds: nil), endpoint)
        let request = RNBoostAIFileUpload.request(endpoint: endpoint, fileExpirationSeconds: nil, parts: [])
        let boundary = request.value(forHTTPHeaderField: "Content-Type")?.components(separatedBy: "boundary=").last
        XCTAssertEqual(boundary?.count, 36, "a fresh UUID boundary per request")
    }

    // MARK: - Upload response

    func testUploadedFilesDecodesServiceResponse() throws {
        let json = #"""
        { "files": [
            { "filename": "a.txt", "mimeType": "text/plain", "url": "https://s3.example.com/a" },
            { "filename": "incomplete.txt", "url": "https://s3.example.com/b" },
            { "filename": "c.png", "mimeType": "image/png", "url": "https://s3.example.com/c" }
        ] }
        """#
        let files = try XCTUnwrap(RNBoostAIFileUpload.uploadedFiles(from: Data(json.utf8)))
        XCTAssertEqual(files.map(\.filename), ["a.txt", "c.png"])
        XCTAssertEqual(files.map(\.mimetype), ["text/plain", "image/png"])
        XCTAssertEqual(files.map(\.url), ["https://s3.example.com/a", "https://s3.example.com/c"])
    }

    func testUploadedFilesNilWhenNothingUsable() {
        for body in [#"{"files": []}"#, #"{"files": [{"filename": "a"}]}"#, #"{"error": "nope"}"#, "<html>", "[]"] {
            XCTAssertNil(RNBoostAIFileUpload.uploadedFiles(from: Data(body.utf8)), body)
        }
        XCTAssertNil(RNBoostAIFileUpload.uploadedFiles(from: nil))
    }

    func testNoFilesMessageNamesFailedHTTPStatus() {
        XCTAssertEqual(RNBoostAIFileUpload.noFilesMessage(statusCode: 200), "No files found in response")
        XCTAssertEqual(RNBoostAIFileUpload.noFilesMessage(statusCode: nil), "No files found in response")
        XCTAssertEqual(RNBoostAIFileUpload.noFilesMessage(statusCode: 404), "No files found in response (HTTP 404)")
    }

    // MARK: - Settle once

    func testSettleOnceSettlesExactlyOnce() {
        var resolved: [Any?] = []
        var rejected: [String?] = []
        let promise = RNBoostAISettleOnce(resolve: { resolved.append($0) }, reject: { code, _, _ in rejected.append(code) })
        XCTAssertFalse(promise.isSettled)
        promise.reject("FILE_UPLOAD_ERROR", "first")
        promise.resolve("late")
        promise.reject("FILE_SEND_ERROR", "late")
        XCTAssertTrue(promise.isSettled)
        XCTAssertEqual(rejected, ["FILE_UPLOAD_ERROR"])
        XCTAssertTrue(resolved.isEmpty)
    }

    // MARK: - sendFiles FILE_ERROR paths (no network)

    private var savedEndpoint: String?
    private var savedConfig: ChatConfig?
    private var savedCustomConfig: ChatConfig?

    override func setUp() {
        super.setUp()
        savedEndpoint = ChatBackend.shared.fileUploadServiceEndpointUrl
        savedConfig = ChatBackend.shared.config
        savedCustomConfig = RNBoostAIModule.sharedCustomConfig
    }

    override func tearDown() {
        ChatBackend.shared.fileUploadServiceEndpointUrl = savedEndpoint
        ChatBackend.shared.config = savedConfig
        RNBoostAIModule.sharedCustomConfig = savedCustomConfig
        super.tearDown()
    }

    private func sendFilesRejection(_ files: [Any]) -> (code: String?, message: String?)? {
        let done = expectation(description: "settled")
        var rejection: (code: String?, message: String?)?
        RNBoostAIModule().sendFiles(files, message: nil,
                                    resolve: { _ in XCTFail("resolved"); done.fulfill() },
                                    reject: { code, message, _ in rejection = (code, message); done.fulfill() })
        wait(for: [done], timeout: 5)
        return rejection
    }

    func testSendFilesWithoutEndpointRejectsFileError() {
        ChatBackend.shared.fileUploadServiceEndpointUrl = nil
        ChatBackend.shared.config = nil
        RNBoostAIModule.sharedCustomConfig = nil
        let rejection = sendFilesRejection([["uri": "file:///tmp/a.txt"]])
        XCTAssertEqual(rejection?.code, "FILE_ERROR")
        XCTAssertEqual(rejection?.message, "No file upload endpoint configured (fileUploadServiceEndpointUrl)")
    }

    func testSendFilesFallsBackToCustomConfigEndpoint() throws {
        ChatBackend.shared.fileUploadServiceEndpointUrl = nil
        ChatBackend.shared.config = nil
        RNBoostAIModule.sharedCustomConfig = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["settings": [
            "fileUploadServiceEndpointUrl": "https://upload.example.invalid/api",
        ]]])
        // Gets past the endpoint check to the next validation.
        XCTAssertEqual(sendFilesRejection([])?.message, "No files provided")
        XCTAssertEqual(ChatBackend.shared.fileUploadServiceEndpointUrl, nil, "only set once the input is valid")
    }

    func testSendFilesRejectsBadInputAndMissingFiles() {
        ChatBackend.shared.fileUploadServiceEndpointUrl = "https://upload.example.invalid/api"
        XCTAssertEqual(sendFilesRejection([])?.code, "FILE_ERROR")
        let bad = sendFilesRejection([["name": "a.txt"]])
        XCTAssertEqual(bad?.code, "FILE_ERROR")
        XCTAssertEqual(bad?.message, "File entry 0 is missing 'uri'")
        let missing = sendFilesRejection([["uri": "file:///nonexistent/dir/\(UUID().uuidString).txt"]])
        XCTAssertEqual(missing?.code, "FILE_ERROR")
        XCTAssertTrue(missing?.message?.hasPrefix("Cannot read file: ") == true, missing?.message ?? "")
    }
}
