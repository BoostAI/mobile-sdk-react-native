//
//  RNBoostAIPanelFeaturesTests.swift
//  boostai-react-native Unit Tests
//
//  Covers the pure parts of the chat panel features:
//    RNBoostAIElementRendererConfig (setElementRenderer): parsing, element matching
//    RNBoostAIElementRenderer.initialProperties(for:)  (props of the custom component)
//    RNBoostAIUrlHandlingConfig (setUrlHandling): parsing, intercept pattern matching
//    RNBoostAIUrlHandler: intercepted links are not opened, others use the configured browser
//    RNBoostAIConfigConverter font aliases (registerFontName)
//

import UIKit
import XCTest
import BoostAI
@testable import boostai_react_native

final class RNBoostAIPanelFeaturesTests: XCTestCase {

    // MARK: - Fixtures

    private func element(_ type: ElementType, json: Any? = nil, text: String? = nil) throws -> Element {
        let data = try json.map { try JSONSerialization.data(withJSONObject: $0, options: .fragmentsAllowed) }
        return Element(payload: Payload(text: text, json: data), type: type)
    }

    private func renderer(_ dict: [String: Any]) throws -> RNBoostAIElementRendererConfig {
        try XCTUnwrap(RNBoostAIElementRendererConfig(dictionary: dict))
    }

    // MARK: - Element renderer config

    func testRendererConfigNeedsAComponentName() {
        XCTAssertNil(RNBoostAIElementRendererConfig(dictionary: [:]))
        XCTAssertNil(RNBoostAIElementRendererConfig(dictionary: ["componentName": "  "]))
        XCTAssertNil(RNBoostAIElementRendererConfig(dictionary: ["componentName": 5]))
    }

    func testRendererConfigDefaultsToAllJsonElements() throws {
        let config = try renderer(["componentName": "Card"])
        XCTAssertEqual(config.componentName, "Card")
        XCTAssertEqual(config.elementTypes, ["json"])
        XCTAssertNil(config.jsonTypes)
        XCTAssertTrue(config.matches(try element(.json, json: ["template": "carousel"])))
        XCTAssertTrue(config.matches(try element(.json, json: ["type": "order"])))
        XCTAssertFalse(config.matches(try element(.text, text: "hi")))
        XCTAssertFalse(config.matches(try element(.html)))
    }

    func testRendererConfigElementTypes() throws {
        let config = try renderer(["componentName": "Card", "elementTypes": ["TEXT", "html", 3]])
        XCTAssertEqual(config.elementTypes, ["text", "html"], "lowercased, non-strings dropped")
        XCTAssertTrue(config.matches(try element(.text, text: "hi")))
        XCTAssertTrue(config.matches(try element(.html)))
        XCTAssertFalse(config.matches(try element(.json, json: ["type": "order"])))
    }

    func testExplicitEmptyElementTypesMatchNothing() throws {
        let config = try renderer(["componentName": "Card", "elementTypes": [String]()])
        XCTAssertFalse(config.matches(try element(.json, json: ["type": "order"])))
        XCTAssertFalse(config.matches(try element(.text, text: "hi")))
    }

    func testJsonTypesFilterOnPayloadJsonType() throws {
        let config = try renderer(["componentName": "Card", "jsonTypes": ["order", "receipt"]])
        XCTAssertTrue(config.matches(try element(.json, json: ["type": "order", "id": 42])))
        XCTAssertTrue(config.matches(try element(.json, json: ["type": "receipt"])))
        XCTAssertFalse(config.matches(try element(.json, json: ["type": "invoice"])))
        XCTAssertFalse(config.matches(try element(.json, json: ["template": "carousel"])), "no type")
        XCTAssertFalse(config.matches(try element(.json, json: ["type": 7])), "type must be a string")
        XCTAssertFalse(config.matches(try element(.json)), "no json payload")
    }

    func testJsonTypesOnlyFilterJsonElements() throws {
        let config = try renderer(["componentName": "Card", "elementTypes": ["json", "text"], "jsonTypes": ["order"]])
        XCTAssertTrue(config.matches(try element(.text, text: "hi")), "jsonTypes does not apply to text")
        XCTAssertTrue(config.matches(try element(.json, json: ["type": "order"])))
        XCTAssertFalse(config.matches(try element(.json, json: ["type": "other"])))
    }

    func testRendererSetAndOwnerScopedClear() throws {
        let renderer = RNBoostAIElementRenderer()
        let ownerA = NSObject(), ownerB = NSObject()
        renderer.set(try self.renderer(["componentName": "Card"]), owner: ownerA)
        renderer.clearIfOwned(by: ownerB)
        XCTAssertEqual(renderer.config?.componentName, "Card", "another runtime's reload keeps it")
        renderer.clearIfOwned(by: ownerA)
        XCTAssertNil(renderer.config)
    }

    func testRendererReturnsNoViewForNonMatchingOrClearedElements() throws {
        let renderer = RNBoostAIElementRenderer()
        XCTAssertNil(renderer.messageViewFor(element: try element(.json, json: ["type": "order"])), "no renderer set")
        renderer.set(try self.renderer(["componentName": "Card", "jsonTypes": ["order"]]), owner: self)
        XCTAssertNil(renderer.messageViewFor(element: try element(.json, json: ["type": "other"])), "no match")
        XCTAssertNil(renderer.messageViewFor(element: try element(.text, text: "hi")), "no match")
    }

    func testInitialPropertiesUseTheMessageConverterShape() throws {
        let element = try self.element(.json, json: ["type": "order", "id": 42, "price": 1.5])
        let props = RNBoostAIElementRenderer.initialProperties(for: element)
        assertJSONEqual(props["element"], ["type": "json", "payload": ["json": ["type": "order", "id": 42, "price": 1.5]]])
        assertJSONEqual(props["element"], RNBoostAIMessageConverter.elementToDictionary(element))
        XCTAssertTrue(props["responseId"] is NSNull, "unknown on iOS")
        XCTAssertTrue(props["isClient"] is NSNull, "unknown on iOS")
    }

    // MARK: - URL handling

    func testUrlHandlingDefaults() {
        let config = RNBoostAIUrlHandlingConfig()
        XCTAssertFalse(config.openInSystemBrowser)
        XCTAssertFalse(config.intercepts("myapp://orders/42"))
        let parsed = RNBoostAIUrlHandlingConfig(dictionary: [:])
        XCTAssertFalse(parsed.openInSystemBrowser)
        XCTAssertTrue(parsed.interceptPatterns.isEmpty)
    }

    func testInterceptPatternsMatchAnywhereLikeRegExpTest() {
        let config = RNBoostAIUrlHandlingConfig(dictionary: [
            "interceptPatterns": ["^myapp://", "example\\.com/(orders|receipts)/\\d+$"],
        ])
        XCTAssertTrue(config.intercepts("myapp://orders/42"))
        XCTAssertFalse(config.intercepts("https://site.test/?next=myapp://x"), "anchored with ^")
        XCTAssertTrue(config.intercepts("https://www.example.com/orders/42"), "unanchored start = substring match")
        XCTAssertFalse(config.intercepts("https://www.example.com/orders/42/edit"))
        XCTAssertFalse(config.intercepts("https://boost.ai/"))
    }

    func testJavaScriptStyleRegexSyntax() {
        // Sources as JS would write them (`new RegExp(source).test(url)`): groups, alternation, escapes
        let config = RNBoostAIUrlHandlingConfig(dictionary: [
            "interceptPatterns": ["^https?://(?:www\\.)?vg\\.no(?:/|$)", "^(?:tel|mailto):"],
        ])
        XCTAssertTrue(config.intercepts("https://vg.no/"))
        XCTAssertTrue(config.intercepts("http://www.vg.no/nyheter"))
        XCTAssertFalse(config.intercepts("https://vg.now.example/"))
        XCTAssertTrue(config.intercepts("tel:+4712345678"))
        XCTAssertTrue(config.intercepts("mailto:someone@example.com"))
    }

    func testInvalidPatternsAreSkippedNotFatal() {
        let config = RNBoostAIUrlHandlingConfig(dictionary: [
            "openInSystemBrowser": true,
            "interceptPatterns": ["([unclosed", "^myapp://", 42],
        ])
        XCTAssertTrue(config.openInSystemBrowser)
        XCTAssertEqual(config.interceptPatterns.map(\.pattern), ["^myapp://"])
        XCTAssertTrue(config.intercepts("myapp://x"))
    }

    func testUrlHandlerInterceptsOrDelegatesToTheConfiguredBrowser() throws {
        let handler = RNBoostAIUrlHandler()
        var intercepted: [String] = []
        handler.onIntercept = { intercepted.append($0) }
        let responseView = ChatResponseView(backend: ChatBackend.shared, customConfig: nil)

        func decision(for url: String) throws -> ChatResponseViewURLHandling? {
            var result: ChatResponseViewURLHandling?
            handler.chatResponseView(responseView, decidePolicyFor: try XCTUnwrap(URL(string: url))) { result = $0 }
            return result
        }

        XCTAssertEqual(try decision(for: "https://boost.ai"), .openInAppBrowser, "SDK default")

        handler.set(RNBoostAIUrlHandlingConfig(dictionary: ["interceptPatterns": ["^myapp://"]]), owner: self)
        XCTAssertNil(try decision(for: "myapp://orders/42"), "intercepted: not opened")
        XCTAssertEqual(intercepted, ["myapp://orders/42"])
        XCTAssertEqual(try decision(for: "https://boost.ai"), .openInAppBrowser)

        handler.set(RNBoostAIUrlHandlingConfig(dictionary: ["openInSystemBrowser": true]), owner: self)
        XCTAssertEqual(try decision(for: "https://boost.ai"), .openInSystemBrowser)
        XCTAssertEqual(try decision(for: "myapp://orders/42"), .openInSystemBrowser, "no longer intercepted")

        handler.resetIfOwned(by: NSObject())
        XCTAssertTrue(handler.config.openInSystemBrowser, "another owner's reset is ignored")
        handler.set(nil, owner: self)
        XCTAssertEqual(try decision(for: "https://boost.ai"), .openInAppBrowser, "null restores the default")
        XCTAssertEqual(intercepted.count, 1)
    }

    // MARK: - Font aliases (registerFontName)

    func testFontAliasResolvesBeforePostScriptName() {
        let aliases = ["brand": "HelveticaNeue-Bold"]
        XCTAssertEqual(RNBoostAIConfigConverter.resolveFontName("brand", aliases: aliases), "HelveticaNeue-Bold")
        XCTAssertEqual(RNBoostAIConfigConverter.resolveFontName("Georgia-Bold", aliases: aliases), "Georgia-Bold",
                       "unregistered names are PostScript names")
    }

    func testStylingFontsUseRegisteredAliases() throws {
        let aliases = ["brand": "HelveticaNeue-Bold", "broken": "NoSuchFont-Regular"]
        let fonts = try XCTUnwrap(RNBoostAIConfigConverter.fonts(
            from: ["bodyFont": "brand", "headlineFont": "Georgia-Bold", "footnoteFont": "broken"],
            aliases: aliases))
        XCTAssertEqual(fonts.bodyFont?.fontName, "HelveticaNeue-Bold")
        XCTAssertEqual(fonts.bodyFont?.pointSize, ChatConfig.Defaults.Styling.Fonts.bodyFont.pointSize)
        XCTAssertEqual(fonts.headlineFont?.fontName, "Georgia-Bold")
        XCTAssertNil(fonts.footnoteFont, "an alias to a missing font keeps the SDK default")
    }

    func testRegisteredAliasAppliesToSetCustomConfig() throws {
        RNBoostAIConfigConverter.registerFontAlias("qa-test-brand", fontName: "Courier")
        let config = try RNBoostAIConfigConverter.chatConfig(from: ["chatPanel": ["styling": [
            "fonts": ["menuItemFont": "qa-test-brand"],
        ]]])
        XCTAssertEqual(config.chatPanel?.styling?.fonts?.menuItemFont?.fontName, "Courier")
        // Read back as the PostScript name (the alias is a JS-side name only)
        XCTAssertEqual(dig(RNBoostAIConfigConverter.configToDictionary(config), "chatPanel", "styling", "fonts", "menuItemFont") as? String,
                       "Courier")
    }
}
