# iOS native unit tests (XCTest)

Unit tests for the Swift converters and module helpers in `ios/`, built as the podspec's
`test_spec 'Tests'` and run on the iOS simulator. No network, no host app.

| File | Covers |
|---|---|
| `TestSupport.swift` | Deep compare that tells Bool, Int and Double apart (`assertJSONEqual`, `numberKind`), key walking, SDK fixture decoding, `expectKnownFailure` (a strict `XCTExpectFailure`) |
| `RNBoostAIConfigConverterTests.swift` | camelCase and dotted message keys, `chatServiceUnavailable`/`retry`, the customer regression (`header.filters.filterValues` + `settings.startLanguage`), colours (CSS `#RRGGBB`/`#RRGGBBAA`, `#RGB`/`#RGBA` expanded, invalid colours dropped), enums case-insensitive and unknown values unset (like Android), lossless round-trip per section and for a full config, `getConfig` output fed back into `setCustomConfig`, fonts (PostScript names → `UIFont` at the SDK default size per text style, unknown names → default, read-back), focus colours ignored, number kinds, error paths |
| `RNBoostAIMessageConverterTests.swift` | `APIMessage` to dict: camelCase keys, `chatStatus` incl. `'unknown'`, element/link/function mapping, `payload.style`/`fullScreen`, null rule (absent key, never NSNull), number fidelity, `dateCreated` |
| `RNBoostAIModuleHelpersTests.swift` | UI event names (SDK raw values = TS union), event names exposed to JS (incl. `onUrlIntercepted`), `message(for:)`, `sendFeedback` rejection of unmapped values, `jsonSafe`, `isInHumanChat` mapping, polling decision when an embedded chat is closed/unmounted (`pollingAfterChatPanelGone`) and when a presented panel is dismissed or minimized (`pollingAfterPresentedPanelDismissed`), the superseded-`initialize` message, `resetConversationState` leaves human chat, a new module (JS reload) clears the explicit-filter flag |
| `RNBoostAIPanelFeaturesTests.swift` | `setElementRenderer` config parsing and matching (`elementTypes` default `['json']`, explicit `[]` matches nothing, `jsonTypes` on a string `payload.json.type` only), owner-scoped clear, no view for non-matching elements, component props (`element` = `APIMessage` element shape, `responseId`/`isClient` null); `setUrlHandling` parsing, intercept patterns (JS `RegExp.test` semantics, invalid patterns skipped), URL delegate decisions (intercepted → not opened + reported, in-app vs system browser, `null` → default); `registerFontName` aliases in `styling.fonts` |
| `RNBoostAIChatPanelTests.swift` | `startPanelConversation` with several waiting panels against `ChatBackend.shared` with a URLProtocol stub (no network): exactly one START/RESUME, released panels show the conversation with input enabled and send nothing (also with a user token, and with a config `chatPanel.settings.userToken`), a failed start leaves them waiting; waiting/released panels block input (read-only text view, submit disabled, Return and `sendText` send nothing), started/attached ones enable it; polling suspended after a chat panel goes away unless another panel is on screen (`isAnotherPanelVisible`, `chatPanelGone`); a presented-style panel disappearing in the human-chat queue (URLProtocol stub, 0.1 s poll interval): close (SDK stop before) and swipe (SDK stop after) → suspended, no POLL even after a human-chat reply, minimize → keeps polling, an abandoned minimize does not stick, a visible embedded chat keeps polling; embedded panels disappearing change nothing (no UIApplication in a hostless bundle, so panels are driven with appearance transitions, not presented); `showSettings` twice → one menu, `hideSettings` twice → one `menuClosed` |
| `RNBoostAIInitializeTests.swift` | `initialize` overtaken by another with a different domain (config endpoints stubbed per host): the first rejects `INIT_ERROR` "initialize('a') was superseded by initialize('b')" whichever response arrives first, `ChatBackend.config` ends up as the current domain's, same domain twice resolves both, only the current config is emitted as `onConfigReceived` |
| `RNBoostAIFileUploadTests.swift` | `sendFiles`: URI/name/MIME derivation, JS entry parsing (incl. Android aliases), multipart body and request built like SDK 1.3.5 `uploadFilesToAPI` (field `files`, filename escaping, `expiry`, headers), upload response decoding, settle-once promise, `FILE_ERROR` paths (no endpoint, no files, bad entry, missing file) |

Known bugs are pinned with `expectKnownFailure` and a `// KNOWN BUG:` comment. The wrapper is strict:
once the bug is fixed the test fails with "expected failure not recorded"; then delete the wrapper.

## Run

The example app consumes the library from the `node_modules` copy, so sync after every change:

```sh
./setup-and-tools/install-local-boostai.sh ios        # rsyncs the repo (incl. ios-tests/) + pod install
cd RNBoostAIExample/ios
xcodebuild test -workspace RNBoostAIExample.xcworkspace \
  -scheme boostai-react-native-Unit-Tests \
  -destination 'platform=iOS Simulator,name=iPhone 17e'
```

## Wiring

- **Location:** `ios-tests/` at the repo root, outside the podspec's `source_files = "ios/**/*.{h,m,swift}"`
  and outside `package.json#files`, so it is neither compiled into the library nor published to npm.
- **Podspec:** `s.test_spec 'Tests'` with `source_files = 'ios-tests/**/*.swift'` and the `XCTest`
  framework. A test spec inherits the parent's dependencies (BoostAI, React-Core). It is only built
  when a Podfile asks for it, so consumers are unaffected.
- **Example Podfile:** the pod is declared explicitly with `:testspecs => ['Tests']` *before*
  `use_native_modules!`. Autolinking skips pods the target already declares, so there is no duplicate.
- **Module import:** `@testable import boostai_react_native` (the pod name with `-` replaced by `_`).
  The converters are `internal`; CocoaPods sets `ENABLE_TESTABILITY = YES` for Debug.
- The test bundle is hostless; React and Hermes load fine without an app host.

## Not covered

- `emitError` builds `["error", "code"]` inline; extract a pure function to test it.
- Command builders (`RNBoostAIResumeCommand`, START options) and anything that talks to `ChatBackend`.
