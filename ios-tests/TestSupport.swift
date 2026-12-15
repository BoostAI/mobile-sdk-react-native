//
//  TestSupport.swift
//  boostai-react-native Unit Tests
//
//  Shared helpers: JSON-ish deep compare that tells Bool, integer and floating-point NSNumbers apart,
//  key walking, SDK fixture decoding, and a strict wrapper for assertions that pin a known bug.
//

import UIKit
import XCTest
import BoostAI
@testable import boostai_react_native

// MARK: - Number kinds

/// What JS would see once a value crosses the bridge. `NSNumber(true) == NSNumber(1)` with
/// `isEqual`, so the kind has to be checked separately.
enum NumberKind: Equatable {
    case bool, integer, float
}

func numberKind(_ value: Any?) -> NumberKind? {
    guard let number = value as? NSNumber else { return nil }
    if CFGetTypeID(number) == CFBooleanGetTypeID() { return .bool }
    return CFNumberIsFloatType(number) ? .float : .integer
}

// MARK: - Deep compare

/// Recursively compares `[String: Any]` / `[Any]` / String / NSNumber / NSNull trees. Reports the
/// exact path of every mismatch, including missing/extra keys and Bool-vs-Int-vs-Double kind mismatches.
func assertJSONEqual(_ actual: Any?,
                     _ expected: Any?,
                     path: String = "$",
                     file: StaticString = #filePath,
                     line: UInt = #line) {
    switch (actual, expected) {
    case (nil, nil):
        return
    case let (a as [String: Any], e as [String: Any]):
        let missing = Set(e.keys).subtracting(a.keys).sorted()
        let extra = Set(a.keys).subtracting(e.keys).sorted()
        XCTAssertTrue(missing.isEmpty, "\(path): missing keys \(missing)", file: file, line: line)
        XCTAssertTrue(extra.isEmpty, "\(path): unexpected keys \(extra)", file: file, line: line)
        for key in Set(a.keys).intersection(e.keys).sorted() {
            assertJSONEqual(a[key], e[key], path: "\(path).\(key)", file: file, line: line)
        }
    case let (a as [Any], e as [Any]):
        XCTAssertEqual(a.count, e.count, "\(path): array length", file: file, line: line)
        for (index, pair) in zip(a, e).enumerated() {
            assertJSONEqual(pair.0, pair.1, path: "\(path)[\(index)]", file: file, line: line)
        }
    case let (a as String, e as String):
        XCTAssertEqual(a, e, "\(path)", file: file, line: line)
    case (is NSNull, is NSNull):
        return
    default:
        guard let aKind = numberKind(actual), let eKind = numberKind(expected) else {
            XCTFail("\(path): type mismatch, got \(String(describing: actual)) expected \(String(describing: expected))",
                    file: file, line: line)
            return
        }
        XCTAssertEqual(aKind, eKind, "\(path): number kind", file: file, line: line)
        XCTAssertEqual(actual as? NSNumber, expected as? NSNumber, "\(path)", file: file, line: line)
    }
}

/// Every dictionary key in the tree (not path-qualified).
func allKeys(in value: Any?) -> [String] {
    switch value {
    case let dict as [String: Any]:
        return Array(dict.keys) + dict.values.flatMap { allKeys(in: $0) }
    case let array as [Any]:
        return array.flatMap { allKeys(in: $0) }
    default:
        return []
    }
}

/// True if an NSNull appears anywhere in the tree.
func containsNSNull(_ value: Any?) -> Bool {
    switch value {
    case is NSNull:
        return true
    case let dict as [String: Any]:
        return dict.values.contains { containsNSNull($0) }
    case let array as [Any]:
        return array.contains { containsNSNull($0) }
    default:
        return false
    }
}

/// `dict[a][b][c]` without a cascade of casts.
func dig(_ root: Any?, _ path: String...) -> Any? {
    path.reduce(root) { node, key in (node as? [String: Any])?[key] }
}

// MARK: - SDK fixtures

/// Decodes like `ChatBackend` does. `Response.dateCreated` is parsed by hand from a string
/// (`yyyy-MM-dd'T'HH:mm:ss.SSS`, UTC) inside `Response.init(from:)`, so the decoder's date strategy is
/// irrelevant and a plain `JSONDecoder` gives the same models as the SDK.
func decodeAPIMessage(_ json: String) throws -> APIMessage {
    try JSONDecoder().decode(APIMessage.self, from: Data(json.utf8))
}

/// Server-style config (dot-separated message keys), decoded directly by the SDK.
func decodeServerConfig(_ json: String) throws -> ChatConfig {
    try JSONDecoder().decode(ChatConfig.self, from: Data(json.utf8))
}

func color(_ hex: String) -> UIColor? {
    UIColor(hex: hex)
}

func rgba(_ color: UIColor?) -> [Int]? {
    guard let color = color else { return nil }
    var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
    guard color.getRed(&r, green: &g, blue: &b, alpha: &a) else { return nil }
    return [r, g, b, a].map { Int(($0 * 255).rounded()) }
}

// MARK: - Known bugs

/// Wraps assertions that encode the agreed JS contract (`// KNOWN BUG:`) but fail against the current
/// native code (wrapper or SDK). Strict: once the bug is fixed the test fails with "expected failure
/// not recorded", which is the signal to delete the wrapper.
func expectKnownFailure(_ reason: String, _ block: () throws -> Void) rethrows {
    let options = XCTExpectedFailure.Options()
    options.isStrict = true
    try XCTExpectFailure("known bug: \(reason)", options: options, failingBlock: block)
}
