//
//  RNBoostAIMessageConverterTests.swift
//  boostai-react-native Unit Tests
//
//  Covers:
//    RNBoostAIMessageConverter.messageToDictionary(_: APIMessage?) -> [String: Any]
//  SDK models are built by decoding backend-shaped JSON (snake_case wire keys) with the SDK's own
//  Decodable types. Contract source: src/types/Messages.ts. Null rule: a nil SDK field is an ABSENT
//  key, never NSNull (same as the Android converter).
//

import XCTest
import BoostAI
@testable import boostai_react_native

final class RNBoostAIMessageConverterTests: XCTestCase {

    // MARK: - Fixtures

    private static let fullMessageJSON = """
    {
      "conversation": {
        "id": "conv-1", "reference": "ref-1",
        "state": {
          "chat_status": "assigned_to_human", "is_blocked": false,
          "authenticated_user_id": "user-1", "unauth_conversation_id": "unauth-1",
          "privacy_policy_url": "https://example.com/privacy",
          "allow_delete_conversation": true, "allow_human_chat_file_upload": true,
          "poll": true, "human_is_typing": false, "max_input_chars": 110, "skill": "billing",
          "awaiting_files": { "accepted_types": ["image/png", "application/pdf"], "max_number_of_files": 3 }
        }
      },
      "response": {
        "id": 1675700, "source": "bot", "language": "nb-NO",
        "avatar_url": "https://example.com/avatar.png",
        "date_created": "2026-12-01T10:15:30.123",
        "feedback": "positive", "source_url": "https://example.com/src", "link_text": "Read more",
        "van_id": 42,
        "elements": [
          { "type": "text", "payload": { "text": "Hei" } },
          { "type": "html", "payload": { "html": "<p>Hei</p>", "style": "generated" } },
          { "type": "video", "payload": { "url": "https://example.com/v", "source": "youtube", "fullscreen": true } },
          { "type": "json", "payload": { "json": { "template": "carousel", "count": 3, "ratio": 0.5, "flag": true } } },
          { "type": "links", "payload": { "links": [
            { "id": "9761", "text": "Option", "type": "action_link" },
            { "id": 9762, "text": "Docs", "type": "external_link", "url": "https://example.com/docs", "is_attachment": false },
            { "id": "9763", "text": "Approve", "type": "action_link", "function": "APPROVE", "question": "Approve?" },
            { "id": "9764", "text": "Deny", "type": "action_link", "function": "DENY" },
            { "id": "9765", "text": "Other bot", "type": "action_link",
              "van_base_url": "https://other.example.com", "van_name": "other", "van_organization": "org" }
          ] } },
          { "type": "carousel", "payload": {} }
        ]
      },
      "posted_id": "987654",
      "smartreplies": {
        "important_words": { "original": ["prisen"], "processed": ["pris"] },
        "va": [ { "links": [ { "id": "1", "text": "Pris", "type": "action_link" } ],
                  "messages": ["Hva koster det?"], "score": 87, "sub_title": "Pricing" } ]
      },
      "download": "transcript"
    }
    """

    /// What JS must receive for `fullMessageJSON` (TS `APIMessage`, Android-compatible shape).
    private static let expectedFullMessage: [String: Any] = [
        "conversation": [
            "id": "conv-1",
            "reference": "ref-1",
            "state": [
                "chatStatus": "assigned_to_human",
                "isBlocked": false,
                "authenticatedUserId": "user-1",
                "unauthConversationId": "unauth-1",
                "privacyPolicyUrl": "https://example.com/privacy",
                "allowDeleteConversation": true,
                "allowHumanChatFileUpload": true,
                "poll": true,
                "humanIsTyping": false,
                "maxInputChars": 110,
                "skill": "billing",
                "awaitingFiles": ["acceptedTypes": ["image/png", "application/pdf"], "maxNumberOfFiles": 3],
            ],
        ],
        "response": [
            "id": "1675700",
            "source": "bot",
            "language": "nb-NO",
            "avatarUrl": "https://example.com/avatar.png",
            "dateCreated": "2026-12-01T10:15:30.123Z",
            "feedback": "positive",
            "sourceUrl": "https://example.com/src",
            "linkText": "Read more",
            "vanId": 42,
            "elements": [
                ["type": "text", "payload": ["text": "Hei"]],
                ["type": "html", "payload": ["html": "<p>Hei</p>", "style": "generated"]],
                ["type": "video", "payload": ["url": "https://example.com/v", "source": "youtube", "fullScreen": true]],
                ["type": "json", "payload": ["json": ["template": "carousel", "count": 3, "ratio": 0.5, "flag": true]]],
                ["type": "links", "payload": ["links": [
                    ["id": "9761", "text": "Option", "type": "action_link"],
                    ["id": "9762", "text": "Docs", "type": "external_link", "url": "https://example.com/docs", "isAttachment": false],
                    ["id": "9763", "text": "Approve", "type": "action_link", "function": "approve", "question": "Approve?"],
                    ["id": "9764", "text": "Deny", "type": "action_link", "function": "deny"],
                    ["id": "9765", "text": "Other bot", "type": "action_link",
                     "vanBaseUrl": "https://other.example.com", "vanName": "other", "vanOrganization": "org"],
                ]]],
                ["type": "unknown", "payload": [String: Any]()],
            ],
        ],
        "postedId": 987654,
        "smartReplies": [
            "importantWords": ["original": ["prisen"], "processed": ["pris"]],
            "va": [["links": [["id": "1", "text": "Pris", "type": "action_link"]],
                    "messages": ["Hva koster det?"], "score": 87, "subTitle": "Pricing"]],
        ],
        "download": "transcript",
    ]

    private func convert(_ json: String) throws -> [String: Any] {
        RNBoostAIMessageConverter.messageToDictionary(try decodeAPIMessage(json))
    }

    private func stateJSON(_ chatStatus: String) -> String {
        #"{ "conversation": { "state": { "chat_status": "\#(chatStatus)" } } }"#
    }

    private func linkJSON(_ linkFields: String) -> String {
        #"{ "response": { "id": "1", "source": "bot", "language": "en-US", "elements": [ { "type": "links", "payload": { "links": [ { "id": "1", "text": "t", \#(linkFields) } ] } } ] } }"#
    }

    // MARK: - Shape

    func testFullMessageMatchesContract() throws {
        assertJSONEqual(try convert(Self.fullMessageJSON), Self.expectedFullMessage)
    }

    func testKeysAreCamelCase() throws {
        let out = try convert(Self.fullMessageJSON)
        // `payload.json` is free-form backend data and is passed through untouched.
        let snake = allKeys(in: out).filter { $0.contains("_") }
        XCTAssertEqual(snake, [], "wire snake_case keys leaked to JS")
        for wireKey in ["chat_status", "posted_id", "smartreplies", "avatar_url", "date_created", "van_id",
                        "is_attachment", "max_input_chars", "awaiting_files", "sub_title", "important_words"] {
            XCTAssertFalse(allKeys(in: out).contains(wireKey), wireKey)
        }
        XCTAssertTrue(JSONSerialization.isValidJSONObject(out), "bridge payload must be JSON-serialisable")
    }

    func testNilMessage() {
        XCTAssertTrue(RNBoostAIMessageConverter.messageToDictionary(nil).isEmpty)
    }

    func testHistoryResponsesUseSameShape() throws {
        let out = try convert("""
        { "responses": [ { "id": "1", "source": "client", "language": "en-US",
                           "elements": [ { "type": "text", "payload": { "text": "hi" } } ] },
                         { "id": "2", "source": "bot", "language": "en-US", "van_id": 7, "elements": [] } ] }
        """)
        let responses = try XCTUnwrap(out["responses"] as? [[String: Any]])
        XCTAssertEqual(responses.count, 2)
        let expected: [String: Any] = ["id": "1", "source": "client", "language": "en-US",
                                       "elements": [["type": "text", "payload": ["text": "hi"]]]]
        assertJSONEqual(responses[0], expected)
        XCTAssertEqual(numberKind(responses[1]["vanId"]), .integer)
    }

    // MARK: - Enums

    func testChatStatusMapping() throws {
        for status in ["virtual_agent", "in_human_chat_queue", "assigned_to_human"] {
            XCTAssertEqual(dig(try convert(stateJSON(status)), "conversation", "state", "chatStatus") as? String, status)
        }
        // SDK 1.3.5 substitutes .virtual_agent and clears `isChatStatusRecognized` for unknown statuses.
        XCTAssertEqual(dig(try convert(stateJSON("in_bot_handover")), "conversation", "state", "chatStatus") as? String,
                       "unknown")
    }

    func testElementTypes() throws {
        for type in ["text", "html", "image", "video", "json", "links"] {
            let out = try convert(#"{ "response": { "id": "1", "source": "bot", "language": "en", "elements": [ { "type": "\#(type)", "payload": {} } ] } }"#)
            XCTAssertEqual(((dig(out, "response", "elements") as? [[String: Any]])?.first)?["type"] as? String, type)
        }
        let unknown = try convert(#"{ "response": { "id": "1", "source": "bot", "language": "en", "elements": [ { "type": "carousel_v9", "payload": {} } ] } }"#)
        XCTAssertEqual(((dig(unknown, "response", "elements") as? [[String: Any]])?.first)?["type"] as? String, "unknown")
    }

    private func firstLink(_ out: [String: Any]) -> [String: Any]? {
        let elements = dig(out, "response", "elements") as? [[String: Any]]
        return (dig(elements?.first, "payload", "links") as? [[String: Any]])?.first
    }

    func testLinkTypeAndFunction() throws {
        XCTAssertEqual(firstLink(try convert(linkJSON(#""type": "action_link""#)))?["type"] as? String, "action_link")
        XCTAssertEqual(firstLink(try convert(linkJSON(#""type": "external_link""#)))?["type"] as? String, "external_link")
        XCTAssertEqual(firstLink(try convert(linkJSON(#""type": "action_link", "function": "APPROVE""#)))?["function"] as? String, "approve")
        XCTAssertEqual(firstLink(try convert(linkJSON(#""type": "action_link", "function": "DENY""#)))?["function"] as? String, "deny")
        XCTAssertNil(firstLink(try convert(linkJSON(#""type": "action_link""#)))?["function"])
    }

    func testUnknownFunctionMapsToUnknown() {
        // KNOWN BUG (BoostAI iOS SDK 1.3.5, not the wrapper): TS FunctionType has 'unknown', but the
        // SDK's `FunctionType` has no lenient init, so an unrecognised `function` makes `Link`, and
        // with it the WHOLE APIMessage, fail to decode. The converter never sees the message.
        let message = try? decodeAPIMessage(linkJSON(#""type": "action_link", "function": "ESCALATE""#))
        expectKnownFailure("iOS SDK FunctionType has no unknown fallback") {
            XCTAssertNotNil(message, "SDK dropped the entire message")
            XCTAssertEqual(firstLink(RNBoostAIMessageConverter.messageToDictionary(message))?["function"] as? String, "unknown")
        }
    }

    // MARK: - Payload

    func testPayloadStyleAndFullScreenForwarded() throws {
        let out = try convert(#"{ "response": { "id": "1", "source": "bot", "language": "en", "elements": [ { "type": "video", "payload": { "url": "u", "fullscreen": false, "style": "generated" } } ] } }"#)
        let payload = dig((dig(out, "response", "elements") as? [Any])?.first, "payload") as? [String: Any]
        XCTAssertEqual(payload?["style"] as? String, "generated")
        XCTAssertEqual(numberKind(payload?["fullScreen"]), .bool)
        XCTAssertNil(payload?["fullscreen"])
    }

    // MARK: - Numbers

    func testNumberFidelity() throws {
        let out = try convert(Self.fullMessageJSON)
        XCTAssertEqual(numberKind(dig(out, "postedId")), .integer, "posted_id arrives as a string and must still be an int")
        XCTAssertEqual(numberKind(dig(out, "response", "vanId")), .integer)
        XCTAssertEqual(numberKind(dig(out, "conversation", "state", "maxInputChars")), .integer)
        XCTAssertEqual(numberKind(dig(out, "conversation", "state", "awaitingFiles", "maxNumberOfFiles")), .integer)
        XCTAssertEqual(numberKind(dig(out, "conversation", "state", "isBlocked")), .bool)
        let json = dig((dig(out, "response", "elements") as? [Any])?[3], "payload", "json")
        XCTAssertEqual(numberKind(dig(json, "count")), .integer)
        XCTAssertEqual(numberKind(dig(json, "ratio")), .float)
        XCTAssertEqual(numberKind(dig(json, "flag")), .bool)
        XCTAssertEqual(dig(out, "response", "id") as? String, "1675700", "numeric wire id becomes a string")
    }

    // MARK: - Null handling

    func testNilFieldsAreAbsentNotNull() throws {
        let out = try convert("""
        { "conversation": { "id": null, "reference": null, "state": { "chat_status": "virtual_agent" } },
          "response": { "id": "1", "source": "client", "language": "en-US", "elements": [] } }
        """)
        XCTAssertFalse(containsNSNull(out))
        XCTAssertEqual(Set(out.keys), ["conversation", "response"])
        XCTAssertEqual(Set((out["conversation"] as? [String: Any] ?? [:]).keys), ["state"])
        XCTAssertEqual(Set((dig(out, "conversation", "state") as? [String: Any] ?? [:]).keys), ["chatStatus"])
        XCTAssertEqual(Set((out["response"] as? [String: Any] ?? [:]).keys), ["id", "source", "language", "elements"])
    }

    func testMissingResponseIdIsAbsent() throws {
        // The iOS SDK coerces a missing id to ""; the converter must omit it (as Android does).
        let out = try convert(#"{ "response": { "source": "bot", "language": "en", "elements": [] } }"#)
        XCTAssertNil(dig(out, "response", "id"))
    }

    // MARK: - Dates

    func testDateCreatedIsISO8601UTCWithMilliseconds() throws {
        let out = try convert(#"{ "response": { "id": "1", "source": "bot", "language": "en", "elements": [], "date_created": "2026-12-01T10:15:30.123" } }"#)
        let string = try XCTUnwrap(dig(out, "response", "dateCreated") as? String)
        XCTAssertEqual(string, "2026-12-01T10:15:30.123Z")
        let parser = ISO8601DateFormatter()
        parser.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let date = try XCTUnwrap(parser.date(from: string))
        XCTAssertEqual(date.timeIntervalSince1970, 1_796_120_130.123, accuracy: 0.0005)
    }
}
