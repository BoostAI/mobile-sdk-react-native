//
//  RNBoostAIUrlHandling.swift
//  BoostAI React Native
//
//  `BoostAI.setUrlHandling`: how links tapped in the native chat panels are opened, and which are
//  intercepted (not opened; `BoostAI:onUrlIntercepted` instead).
//

import Foundation
import BoostAI

/// `UrlHandlingConfig` in TS. The default (`null` from JS) opens links in the in-app browser and
/// intercepts nothing, which is the SDK's own behaviour.
struct RNBoostAIUrlHandlingConfig {
    var openInSystemBrowser = false
    var interceptPatterns: [NSRegularExpression] = []

    init() {}

    /// Patterns that are not valid regular expressions are skipped with a warning.
    init(dictionary: [String: Any]) {
        openInSystemBrowser = dictionary["openInSystemBrowser"] as? Bool ?? false
        let sources = (dictionary["interceptPatterns"] as? [Any])?.compactMap { $0 as? String } ?? []
        interceptPatterns = sources.compactMap { source in
            do {
                return try NSRegularExpression(pattern: source)
            } catch {
                NSLog("[BoostAI] setUrlHandling: ignoring invalid intercept pattern %@ (%@)", source, error.localizedDescription)
                return nil
            }
        }
    }

    /// Whether any pattern matches somewhere in the full URL (JS `RegExp.test` semantics: anchor
    /// with `^`/`$` to match the whole URL).
    func intercepts(_ url: String) -> Bool {
        let range = NSRange(url.startIndex..<url.endIndex, in: url)
        return interceptPatterns.contains { $0.firstMatch(in: url, options: [], range: range) != nil }
    }
}

/// The `urlHandlingDelegate` of every chat panel the wrapper creates. It decides when a link is
/// tapped, so `setUrlHandling` also applies to messages already on screen. Main queue only.
final class RNBoostAIUrlHandler: NSObject, ChatResponseViewURLDelegate {

    static let shared = RNBoostAIUrlHandler()

    private(set) var config = RNBoostAIUrlHandlingConfig()

    /// Called with the URL of an intercepted link (the module emits `BoostAI:onUrlIntercepted`).
    var onIntercept: ((String) -> Void)?

    /// Who set `config`: a JS reload resets it, unless the new runtime already set its own.
    private weak var owner: AnyObject?

    func set(_ config: RNBoostAIUrlHandlingConfig?, owner: AnyObject?) {
        self.config = config ?? RNBoostAIUrlHandlingConfig()
        self.owner = config == nil ? nil : owner
    }

    func resetIfOwned(by owner: AnyObject) {
        if self.owner === owner {
            set(nil, owner: nil)
        }
    }

    func chatResponseView(_ chatResponseView: ChatResponseView,
                          decidePolicyFor url: URL,
                          decisionHandler: (ChatResponseViewURLHandling) -> Void) {
        let urlString = url.absoluteString
        if config.intercepts(urlString) {
            // Not calling the decision handler leaves the link unopened
            onIntercept?(urlString)
            return
        }
        // The SDK still sends anything that is not http(s) to the system from its in-app path
        decisionHandler(config.openInSystemBrowser ? .openInSystemBrowser : .openInAppBrowser)
    }
}
