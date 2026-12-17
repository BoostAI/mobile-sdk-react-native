# Testing strategy — `@boostai/mobile-sdk-react-native`

The library is a thin bridge: a JS wrapper (`src/BoostAIModule.ts`, hooks, components) over two
independent native modules (iOS Swift on BoostAI iOS SDK 1.3.5, Android Kotlin on BoostAI Android
SDK 1.3.2). Almost every real bug so far was a **parity bug** — one platform dropping a key, emitting
a different shape, or ignoring a setting the other honours. The test layers are arranged so each
class of bug is caught at the cheapest layer that can see it.

| Layer | Runs where | Catches | Cannot catch |
|---|---|---|---|
| 1. JS unit (jest) | Node, CI, < 5 s | Wrong args/defaults forwarded to native, feedback mapping, event names/subscriptions, hook state logic, component props and view-command names | Anything native does with the args |
| 2. Native converter unit (JUnit / XCTest) | JVM / iOS simulator, no network | Key naming (camelCase vs dotted/snake), number fidelity, null handling, unknown enums → `'unknown'`, colour formats, lossless config round-trip, customer-config decode | SDK runtime behaviour, threading, bridge marshalling |
| 3. On-device Parity Suite | Example app on device/simulator against `sdk.boost.ai` | End-to-end behaviour through the real SDK and bridge; cross-platform differences (side-by-side screenshots / `[PARITY]` JSON) | Pixel-level UI, flows that need a human agent or a real user token |
| 4. Manual checks | Example app (Test Bench + Parity Suite step 38) | Visual config application, UI events from real taps, human chat, secure chat, file upload | — |

---

## 1. JS unit tests

```bash
npm test               # jest
npm run test:types     # type-check the tests (src/__tests__/tsconfig.json)
npm run typescript     # type-check the library (tests excluded)
npm run lint           # ESLint 9, eslint.config.js (@react-native/eslint-config/flat 0.89)
```

* Config: `jest.config.js` (preset `@react-native/jest-preset`, RN 0.89; jest 29, which the preset is
  built for). Tests use `@testing-library/react-native` 14, whose `render`/`renderHook`/`fireEvent`/`act`
  are async, on `test-renderer`. Its host refs are not React Native instances, so
  `components.test.tsx` gives each mounted host a tag through a `findNodeHandle` mock. Babel options are inline
  (`@react-native/babel-preset`, includes the codegen plugin for `*NativeComponent.ts`), so the tests do
  not depend on the root `babel.config.js`. That file uses the same preset; `bob build` ignores it
  (`configFile: false`), and the lint's Babel parser reads it for `.js` files.
* Lint covers the repo root and `src/` (tests included); `lib/`, `references/` and `RNBoostAIExample/`
  are ignored (the example has its own `npm run lint`, same setup).
* The example app has a smoke test (`cd RNBoostAIExample && npm test`): `App.tsx` renders, initializes
  the SDK and opens the PARITY tab against the same TurboModule mock (`RNBoostAIExample/jest.setup.ts`
  imports `nativeBoostAIMock.ts`).
* The TurboModule is mocked at `TurboModuleRegistry.getEnforcing('BoostAI')`
  (`src/__tests__/__support__/setup.ts` → `nativeBoostAIMock.ts`, typed as `jest.Mocked<Spec>`).
  Everything else is real, including `NativeEventEmitter`, so event tests go through
  `RCTDeviceEventEmitter` exactly like native events do.
* Tests are excluded from the build: `bob` ignores `**/__tests__/**`, `tsconfig.build.json` excludes
  them, and `package.json#files` has `!**/__tests__`.
* Known bugs are pinned with `it.failing(...)` + a `BUG` comment. They pass while the bug exists and
  turn red when it is fixed — then change them to `it(...)`.

Files:

| File | Covers |
|---|---|
| `src/__tests__/BoostAIModule.test.ts` | Spec ↔ wrapper completeness, every method's forwarded args (table), defaults (`start()`→`null`, `sendConversationFeedback(r)`→`text null`, `''`→`null`), `setFilterValues(null)`, rejections pass through with `code`/`userInfo`, `sendFeedback` mapping, listener event names + removal |
| `src/__tests__/hooks.test.tsx` | `useBoostAI` (init order, customConfig, autoStart, errors, `conversationIdChanged`), `useBoostAIMessages`, `useBoostAIEvents`, `useBoostAIAllEvents` |
| `src/__tests__/components.test.tsx` | `BoostAIChatView` host props + 5 view commands, `BoostAIAvatarView` props, `BoostAIModalTouchable` press → `openChatModal` |

## 2. Native converter unit tests

Android: wired and passing (158 tests), see below.
iOS: wired and passing, see below and `ios-tests/README.md`.

### Android — JVM JUnit (`android/src/test/java/...`)

Run from the example app. It builds the library from the **copy** in `node_modules`, so sync first:

```sh
./setup-and-tools/install-local-boostai.sh android
cd RNBoostAIExample/android
./gradlew :boostai_mobile-sdk-react-native:testDebugUnitTest
./gradlew :boostai_mobile-sdk-react-native:testDebugUnitTest --tests 'com.boostai.reactnative.converters.*'
```

The project name `:boostai_mobile-sdk-react-native` comes from RN autolinking
(`./gradlew projects`). Reports: `RNBoostAIExample/node_modules/@boostai/mobile-sdk-react-native/android/build/reports/tests/`.

| File | Runner | Covers |
|---|---|---|
| `testutil/BridgeFixtures.kt` | — | `Arguments` + `android.util.Log` stubs, `jsMap()/jsArray()`, `toPlain()`, `keyPaths()` |
| `converters/ColorConverterTest.kt` | JVM | CSS-order `#RRGGBB`/`#RRGGBBAA` (+ `#RGB`/`#RGBA`) on input and read-back; invalid → null + warning |
| `converters/ConfigConverterTest.kt` | JVM | customer regression (`filterValues` + `startLanguage` → SDK `ChatConfig`), lossless round-trip of every `ChatPanel` key incl. filter options and messages, getConfig→setCustomConfig equality on SDK objects, explicit nulls, customPayload integers, invalid colours dropped with a warning, camelCase output, `registerFontName` (found → usable from `styling.fonts`; not found → warning, previous font kept), unregistered `styling.fonts` name → warning + default font |
| `converters/MessageConverterTest.kt` | JVM | enum strings incl. `'unknown'`, camelCase keys, absent keys for null optionals, numbers, ISO-8601 UTC `dateCreated` with millis + `Z`, smartReplies shape, JSON payloads, element renderer props (`element` identical to its `APIMessage` shape, `responseId` explicit null, `isClient`) |
| `converters/JsonConverterTest.kt` | JVM | JS → JSON (`5` and `12345678901` stay integers, fractions stay doubles), JSON → JS via Long/Double (never strings), `putAny` UI-event details |
| `BoostAIModuleEventsTest.kt` | Robolectric | event names, UI events (camelCase names, JSON-shaped detail, unregistered on `invalidate`), backend events (no `detail` key when there is none), `onError` (`code: "BACKEND_ERROR"`, `body`), `externalLinkClicked` of an intercepted link dropped, URL handling reset by a new module / `invalidate` |
| `BoostAIModuleCommandsTest.kt` | Robolectric | `sendMessage` over `maxInputChars` → `SEND_ERROR` + one `onError` (not sent), at the limit → sent; `sendFiles` endpoint fallback skips blank values, `fileExpirationSeconds` falls back to the custom config, config read and endpoint set on the main thread when called from another (JS) thread (also the no-endpoint rejection), invalid entry → `FILE_ERROR`; void methods with wrong-type / throwing input never throw; `openChatModal` invalid config → `CONFIG_ERROR` and still opens |
| `FragmentHostActivityTest.kt` | Robolectric | the activity hosting a `BoostAIChatView`/`BoostAIAvatarView` fragment comes from the view's context chain (then the root view's), never `ChatViewActivity`; current activity only as fallback |
| `panels/ChatActivityHooksTest.kt` | Robolectric | chat activity finishing without an SDK close/minimize (Back) → one `chatPanelClosed` + polling suspended; after SDK close nothing more; after minimize polling allowed/restarted (human chat); embedded view events not attributed to the chat activity; resumed chat activity tracked from resume to pause; rotation publishes nothing; avatar launch tracking (open until finished, launch timeout); `startConversationOnLoad: false` chat activity: panel waits (registered, blocked), a started panel stays started across recreations in the same process (no deferred start, not re-registered or blocked), a never-started panel still waits after recreation and can then be started, after process recreation it waits again, `startConversationOnLoad: true` records nothing |
| `panels/EmbeddedPanelPollingTest.kt` | Robolectric | embedded chat gone: removed while another chat panel (embedded fragment or chat activity) is resumed → polling allowed + restarted (human chat); `close` with another one resumed → not suspended, with none → suspended; minimize → polling kept |
| `panels/SettingsMenuStateTest.kt` | JVM | `showSettings`/`hideSettings` guards: hide with no menu open → nothing (no `menuClosed`); show twice → one menu; hide once per open; reopen after hide |
| `panels/PanelStartsTest.kt` | Robolectric | waiting panels blocked (and input field disabled) on view creation and after every message until `startPanelConversation`, then unblocked |
| `elements/ElementRendererTest.kt` | JVM | `setElementRenderer` config parsing (`elementTypes` default `['json']`, explicit `[]` matches nothing, no `componentName` → rejected), matching (`jsonTypes` filters on a string `payload.json.type`, never affects other types), registry clear / reload ownership, delegate returns null (SDK rendering) for non-matching elements and when cleared |
| `panels/UrlHandlingTest.kt` | JVM | `setUrlHandling` parsing, intercept patterns matched anywhere in the URL (JS `RegExp.test`), intercepted URL reported once and not opened, `null`/no patterns → everything opens, invalid pattern skipped with a warning, listener ownership, reload ownership of the config, the same tap's `externalLinkClicked` recognised once |
| `BoostAIModuleConfigTest.kt` | Robolectric | filterValues precedence (explicit JS wins, `setFilterValues(null)` → config, `setCustomConfig` only applies changed config values, `start({filterValues})`), headless `start()`/`resume()` language fallback to `startLanguage` |

Wiring (`android/build.gradle`): `testOptions.unitTests { includeAndroidResources = false;
returnDefaultValues = false; all { jvmArgs '-XX:+EnableDynamicAgentLoading' } }` and
`testImplementation` junit 4.13.2, mockk 1.14.13, robolectric 4.18.1. Robolectric is used by the module,
host-activity, `ChatActivityHooks` and `PanelStarts` tests (`Handler(Looper.getMainLooper())`, real
`ContextWrapper`; tests pin `@Config(sdk = [35])`); the converter, element renderer and URL handling
tests run on the plain JVM.

How it works:
* `Arguments.createMap()/createArray()` return JNI-backed `WritableNativeMap/Array` that cannot load on
  the JVM (nor under Robolectric), so `stubArgumentsWithJavaOnly()` uses `mockkStatic(Arguments::class)`
  to return `JavaOnlyMap/JavaOnlyArray`. `jsMap()/jsArray()` mimic the bridge's `ReadableNativeMap`
  (deep `toHashMap()`, every number a `Double`).
* `android.util.Log` is a throwing stub (`returnDefaultValues = false`); `stubAndroidLog()` records
  warnings so tests can assert that an invalid colour was logged.
* `ConfigConverter` used to decode `messages` and `header.filters.options` through
  `Arguments.makeNativeMap(toHashMap())`, a JNI round-trip that cannot be stubbed. It now reads the nested
  values directly (`keySetIterator()`/`getType()`/`getMap()`, `ReadableArray.getMap(i)`), with the same
  semantics (non-object entries skipped, missing filter `id` still throws).
* The module tests construct the real `BoostAIModule` with a relaxed MockK `ReactApplicationContext`;
  `BoostAIModuleConfigTest` wraps the `ChatBackend` singleton with `mockkObject` so `start()`/`resume()`
  are captured instead of hitting the network, and resets `customConfig`/`filterValues` around each test.

Known bugs are pinned with `@Ignore("known bug: …")`; remove the annotation once fixed:
* `MessageConverterTest.payloadJsonArray_passesThroughAsArray` — a non-object `payload.json` is wrapped
  as `{value: …}`; iOS (and TS `json?: any`) pass it through.

`android/src/test` is currently included in the npm package (`package.json#files` has `android`);
add `"!android/src/test"` to keep it out.

### iOS — XCTest via podspec `test_spec` (wired, `ios-tests/`)

Tests live in **`ios-tests/`** at the repo root (details: `ios-tests/README.md`). That folder is
outside the podspec's `source_files = "ios/**/*.{h,m,swift}"` (not compiled into the library) and
outside `package.json#files` (not published; verified with `npm pack --dry-run`).

1. Podspec (`boostai-react-native.podspec`):
   ```ruby
   s.test_spec 'Tests' do |t|
     t.source_files = 'ios-tests/**/*.swift'
     t.frameworks = 'XCTest'
     t.dependency 'hermes-engine'
   end
   ```
   Test specs inherit the parent's dependencies (BoostAI, React-Core). The bundle has no app host, so `hermes-engine` is a test dependency: React
   Native 0.89's prebuilt `React.framework` links `hermesvm.framework`, and without it the bundle fails to
   load (`Library not loaded: @rpath/hermesvm.framework/hermesvm`). Test specs are only built when a
   Podfile asks for them, so a consumer `pod install` is unaffected (verified with a packed copy
   that has no `ios-tests/`).
2. Example `Podfile`: the pod is declared explicitly **before** `use_native_modules!` (autolinking
   skips pods the target already declares, so there is no duplicate):
   `pod 'boostai-react-native', :path => '../node_modules/@boostai/mobile-sdk-react-native', :testspecs => ['Tests']`
3. Run. The example consumes the `node_modules` copy, so sync first (the script rsyncs `ios-tests/`
   and runs `pod install`):
   ```sh
   ./setup-and-tools/install-local-boostai.sh ios
   cd RNBoostAIExample/ios
   xcodebuild test -workspace RNBoostAIExample.xcworkspace \
     -scheme boostai-react-native-Unit-Tests \
     -destination 'platform=iOS Simulator,name=iPhone 17e'
   ```
   The test bundle is hostless; `@testable import boostai_react_native` works because CocoaPods
   sets `ENABLE_TESTABILITY = YES` for Debug.

Known bugs are pinned with a strict `expectKnownFailure` (`XCTExpectFailure`) and a `// KNOWN BUG:`
comment; the test turns red once the bug is fixed, then remove the wrapper.

## 3. On-device Parity Suite

`RNBoostAIExample/ParitySuite.tsx`, opened from the **PARITY** tab of the example app.

1. Link the working tree into the example (`setup-and-tools/install-local-boostai.sh <ios|android>`),
   build and launch the app on both platforms.
2. Tap **Run parity suite** on both devices. One step (38) asks the tester to look at the opened chat,
   close it and tap PASS/FAIL. The run takes ~1–2 minutes.
3. Compare: the header shows `PASS/FAIL/INFO` counts and the two fingerprints (config hash, start
   response shape hash). Rows are `STATUS id title` + the actual value. Tap a fingerprint row to expand
   its leaf-path list. A machine-readable line `[PARITY] {...}` is logged at the end
   (`adb logcat | grep PARITY`; Metro console on iOS) for a textual diff.
4. Restart the app afterwards (step 43 sets a vanId that cannot be unset).

Rules: PASS/FAIL rows have one right answer on each device; **INFO rows must show the same value on
both platforms** (fingerprints, emoji length, poll outcome, event counts). Each step sets up its own
conversation, has a 20 s timeout (a hung native promise reports `FAIL TIMEOUT`), and never aborts the run.

## 4. Manual checks

Still manual (need a human, a human-chat agent or real credentials): `loginEvent` with a real user
token, human chat (`poll`, `sendSmartReply`, `sendHumanChatMessage` in human mode), `sendFiles`
(Android: see `tasks.md` for the run-as trick; iOS sim: write the file into `xcrun simctl get_app_container <udid> <bundle id> data`), `registerFont` (Android only),
UI events from specific taps (feedback thumbs, menu, links), embedded `BoostAIChatView` commands
(Test Bench FULLSCREEN tab), avatar view, inset/edge-to-edge rendering.

---

## Parity matrix

Legend: **J** = JS unit, **N** = native unit (A = Android, I = iOS), **D** = on-device suite step id,
**M** = manual. "Expected" is the behaviour both platforms must show identically.

### Cross-cutting rules

| Rule | J | N | D | M | Expected (both platforms) |
|---|---|---|---|---|---|
| Event names | ✔ | I | 39–42 | | Exactly `BoostAI:onMessageReceived`, `:onConfigReceived`, `:onBackendEvent`, `:onError`, `:onUIEvent`, `:onUrlIntercepted` (iOS `supportedEvents` pinned in XCTest) |
| UI event names camelCase | | A/I | 39 | ✔ | `chatPanelOpened`, `filterValuesChanged`, … (= `BoostAIEvent` in `src/types/Events.ts`) |
| UI/backend event `detail` | ✔ | A/I | | ✔ | JSON-compatible value passed through as-is (`string[]` for `filterValuesChanged`, URL string for `externalLinkClicked`, object for backend events) — never `String(describing:)`/`toString()` |
| Output keys camelCase | | A/I | 02, 06 | | No dotted (`close.window`) or snake_case keys in any config/message output (free-form `customPayload`/`json` excepted) |
| Message output shape | | A/I | 06 | | Same key set for the same server response; absent ≠ `null` must not differ between platforms |
| Unknown enums | | A/I | | | Unknown `chatStatus`, element `type`, link `function` → `'unknown'` (never crash, never drop the message) |
| Numbers | | A/I | 34 | | Integer fields (ids, `vanId`, `maxInputChars`, `contextTopicIntentId`, `fileExpirationSeconds`) arrive as integers; `customPayload` doubles keep fractions |
| Colours | | A/I | 03 | | One hex format on read-back and one meaning for 8-digit input. **Today they differ:** iOS emits `#RRGGBB` (`#RRGGBBAA` when not opaque) and reads 8 digits as RGBA; Android emits `#AARRGGBB` and reads 8 digits as ARGB. An invalid colour resolves on iOS (set to nil) but rejects on Android |
| `payload.json` | | A/I | 06 | | Passed through as-is (object, array or primitive). **Today** Android wraps non-object values as `{value: …}` |
| Dates | | A/I | 06 | | `dateCreated` uses one ISO-8601 format. **Today:** iOS `…30.123Z`, Android `…30.123000` with no zone |
| Promise rejection shape | ✔ | | 20, 31, 33 | | `error.code` = per-method constant (`START_ERROR`, `SEND_ERROR`, `SMART_REPLY_ERROR`, `FEEDBACK_ERROR`, …) and a non-empty `error.message`; unparseable server body in `error.userInfo.body` |
| `onError` shape | ✔ | | 33, 42 | | `{error, code?, body?}`; `code` vocabulary and `body` presence must match (today iOS sends SDK case names as `code` and no `body`; Android sends `body` for `SDKSerializationException` and no `code`) |
| Config round-trip | | A/I | 04 | | `setCustomConfig(await getConfig())` accepted; converter round-trip dict → ChatConfig → dict lossless for every key in `src/types/Config.ts` |
| Same server config → same JS object | | | 03 | | Config fingerprint hash identical on iOS and Android |
| **Customer regression** | ✔ (forwarding) | A/I (decode) | 36, 37, 38 | ✔ | `setCustomConfig({chatPanel:{header:{filters:{filterValues}}, settings:{startLanguage}}})` then headless `start()`: START is sent in `startLanguage` (welcome `response.language` = startLanguage) and `filterValues` are stamped on commands; opening the chat shows the filter selected. A later `setFilterValues(null)` falls back to the config values. Neither SDK applies these headlessly by itself (only their chat panels do), so **both wrappers must** |

### TurboModule methods

| Method | J | N | D | M | Expected (both platforms) |
|---|---|---|---|---|---|
| `initialize(domain)` | ✔ | I | 01 | ✔ | Resolves the server config (same shape as `getConfig`); fires `onConfigReceived`. An `initialize(a)` overtaken by `initialize(b)` (different domain) rejects `INIT_ERROR` "initialize('a') was superseded by initialize('b')" on both, and its config is not emitted. iOS also puts the current domain's config back when the superseded fetch lands later (the SDK stores every fetched config). Verified on the iPhone 17e sim: `initialize('SDK.BOOST.AI')` + `initialize('sdk.boost.ai')` back to back → first rejects with that message, second resolves, exactly one `onConfigReceived`. XCTest `RNBoostAIInitializeTests` (both response orders, same domain twice resolves both, only the current config emitted) |
| `setCustomConfig(config)` | ✔ | A/I | 04, 37 | 38 | Resolves `null`; rejects `CONFIG_ERROR` on undecodable input; camelCase message keys accepted; applies globally (modal, ChatView, avatar, headless start) |
| `getConfig()` | ✔ | A/I | 02, 03 | | Server config in camelCase; identical fingerprint on both except one SDK-inherent default: iOS reports `chatPanel.settings.triggerActionOnResume: false` when the server omits it, Android omits the key (SDK default `null`) |
| `setLanguageCode(code)` | ✔ | | 36, 37 | | Sets `ChatBackend.languageCode` |
| `setUserToken(t\|null)` | ✔ | | 34 | | `null` clears |
| `setConversationId(id\|null)` | ✔ | | 24 | | Next `resume()` resumes that id |
| `getConversationId()` | ✔ | | 08, 23 | | Equals `start().conversation.id`; `null` after `resetConversation()` |
| `setCertificatePinningEnabled(b)` | ✔ | | 34 | | No throw |
| `registerFont(name, resId)` | ✔ | | | ✔ | Android: font usable from `styling.fonts`; iOS: documented no-op (iOS `styling.fonts` are PostScript names, decoded + read back in XCTest `RNBoostAIConfigConverterTests`) |
| `registerFontName(name, fontName)` (JS `registerFont` with a string / `FontSource`) | | A/I | | ✔ | Android: `res/font/<fontName>` of the app registered under `name` (same registry as the resource-ID form); unknown name → `Log.w` (`BoostAIConfigConverter`) and ignored. Verified on device: not-found warning for both string and `{android}` forms (the example app has no `res/font`, so the found path is JVM-tested only). iOS: `name` → PostScript `fontName`; `styling.fonts` values resolve registered names first, then as PostScript names; applies to configs set afterwards (XCTest `RNBoostAIPanelFeaturesTests`) |
| `setElementRenderer(config\|null)` | ✔ | A | | ✔ | Android: matching elements render as a Fabric surface of `componentName` (props `{element, responseId, isClient}`) inline in every panel — embedded `BoostAIChatView`, `openChatModal`, avatar-opened chat; full message width, content height; SDK feedback thumbs kept under a custom last element; `null` → new elements render by default. Verified on Pixel 6: modal, embedded, avatar, rotation (re-rendered, no crash), button in the component calling `sendMessage`, surfaces unmounted on close (mount/unmount counts equal), embedded view mounted while the modal is open (hosted by the app's activity, still working after the modal closes). iOS: `chatResponseViewDataSource` of every wrapper panel returns an `RCTSurfaceHostingView` running a Fabric surface (presenter read from the app's root surface; legacy interop modules never get `setSurfacePresenter:`), width = `messageMaxWidthMultiplier` of the response view, height measured after each mount; `responseId`/`isClient` are `null` (the iOS SDK doesn't pass them). Verified on iPhone 17e sim: modal, embedded, avatar-opened chat, button in the component calling `sendMessage`, `jsonTypes` mismatch → SDK carousel; matching/parsing in XCTest |
| `setCustomPayload(obj\|null)` | ✔ | A/I (JSON) | 34 | | Nested objects/arrays/numbers preserved; `null` clears |
| `setFilterValues(arr\|null)` | ✔ | | 35, 38 | ✔ | Array overrides config filter values; `null` clears → config values apply again; `[]` is kept as empty (not `null`) |
| `setReference(s)` | ✔ | | 34 | | No throw |
| `setVanId(n)` | ✔ | | 43 | | No throw, integer |
| `setSkill(s\|null)` | ✔ | | 34 | | `null` clears |
| `setPollInterval(ms)` | ✔ | | 34 | | JS passes **milliseconds**; iOS converts to seconds (SDK `TimeInterval`), Android keeps ms |
| `setClean`, `setAllowDeleteConversation`, `setAllowAutomaticResetConversationState` | ✔ | | 34 | | No throw |
| `setMaxInputChars(n)` | ✔ | | 15 | | `clientTyping().maxLength` reflects it immediately |
| `setPrivacyPolicyUrl(url)` | ✔ | | 34 | | No throw |
| `setAcceptLanguageHeader(s\|null)` | ✔ | | 34 | | `null` clears |
| `loginEvent(token)` | ✔ | | | ✔ | Resolves conversation (Android needs SDK ≥ 1.2.31) |
| `start(options\|null)` | ✔ | | 05, 06, 07 | | `null` = defaults; `skipWelcomeMessage:true` → 0 elements; `filterValues` applied before START; `language` falls back to custom config `startLanguage` |
| `stop()` | ✔ | | 27 | | Resolves |
| `resume(options\|null)` | ✔ | | 24, 25, 26 | | Returns history (`responses[]`); `{conversationId}` resumes that conversation; `skipWelcomeMessage` honoured |
| `deleteConversation()` / `delete()` | ✔ | | 28 | | Resolves. `delete()` is a JS alias; both call the native `deleteConversation` (not `delete`: a C++ keyword in pre-0.83 codegen output). The suite calls `delete()` |
| `resetConversation()` | ✔ | | 23 | | Clears conversation id, user token, reference, last response (`resetConversationState`). Also leaves human chat (Android SDK 1.3.2 does it itself; the iOS wrapper adds it): polling stopped, suspension lifted, `virtual_agent`, `poll`/`pollValue`/`isBlocked` cleared. iOS verified in the human-chat queue: `isInHumanChat()` → false, no POLL afterwards; XCTest |
| `sendMessage(text)` | ✔ | A | 09 | | Bot response with elements. A text longer than `maxInputChars` is not sent: rejects `SEND_ERROR` "Too many characters in message" plus one `onError` `BACKEND_ERROR` (iOS SDK behaviour; Android wrapper does the same check, counting UTF-16 units like the Android SDK's composer). Verified on Pixel 6 |
| `actionButton(id)` | ✔ | | 10 | | Resolves next response |
| `urlButton(id)` | ✔ | | 11 | | Resolves `null`/`undefined` |
| `triggerAction(id)` | ✔ | | 12 | | Resolves |
| `sendSmartReply(v)` / `sendHumanChatMessage(v)` | ✔ | | 33 | ✔ | Outside human chat: rejects with code + message (same on both) |
| `clientTyping(v)` | ✔ | | 13, 14, 15 | | Resolves exactly `{length, maxLength}`; `{0,0}` when blocked. Known SDK-inherent difference: iOS counts grapheme clusters, Android UTF-16 units (step 14) |
| `sendFeedback(id, n)` | ✔ | | 16–21 | | JS maps `positive`→1, `negative`→-1, `remove_positive`→0, `remove_negative`→-2 and rejects unknown strings; native maps 1/-1/0/-2 to the SDK enum and **rejects other numbers with `FEEDBACK_ERROR`** |
| `sendConversationFeedback(r, t\|null)` | ✔ | | 22 | | Omitted/empty text → `null` |
| `poll()` / `pollStop()` | ✔ | | 31, 32 | ✔ | `poll` outside human chat rejects with non-empty message + code; `pollStop` resolves. iOS, sdk.boost.ai in the human-chat queue: the POLLSTOP reply is a full conversation (not `{}`) still saying `in_human_chat_queue`/`poll: true`, so the SDK sends one more POLL, whose reply (`virtual_agent`, "conversation with the human agent has now ended") stops polling; no `onError` |
| `startPolling` / `stopPolling` / `suspendPolling` / `allowPolling` | ✔ | | | ✔ | No throw. `suspendPolling` keeps the timer stopped until `allowPolling`/`startPolling`/a chat panel opens. `allowPolling` restarts it only in human chat. iOS implements suspend/allow in the wrapper (see README). iOS embedded `BoostAIChatView` closed (header X / `close` command) or unmounted → polling suspended (not just stopped, so an in-flight human-chat response cannot restart it) unless another wrapper chat panel is still on screen (then allowed, and restarted in human chat), like Android's fragment `onPause` + `liveViews` hand-back; minimize keeps polling. Wire-verified on the sim in the sdk.boost.ai human-chat queue: X (after the feedback prompt) and unmount → no POLL afterwards while `isInHumanChat()` stays true; remount → POLLs resume; embedded minimize → POLLs continue; unmount while a modal panel is open → POLLs continue. iOS presented panels (`openChatModal`, avatar chat) follow the same rule when dismissed without minimize (close button, swipe, delete-conversation dismissal, feedback-then-close, app dismissal). The SDK only stops the timer there and restarts it from any human-chat reply, so the wrapper suspends polling unless another wrapper panel is on screen; then it allows polling and restarts it in human chat. Without that, an embedded chat under a page sheet stayed stopped after the sheet closed, because a sheet's dismissal gives the presenter no `viewWillAppear`. Wire-verified on the sim in the sdk.boost.ai human-chat queue (request probe injected with `DYLD_INSERT_LIBRARIES`, nothing added to the app): full-screen modal X (after the feedback prompt), page-sheet swipe, avatar X and avatar swipe → no POLL afterwards, also after a `poll()` reply saying `in_human_chat_queue`/`poll: true` (a reply in flight); modal minimize → POLLs continue (6 in 15 s); embedded chat visible + page sheet swiped away → embedded keeps polling (5 in 12 s), same for a full-screen modal X over it. Decision + suspension state in XCTest (`pollingAfterChatPanelGone`, `pollingAfterPresentedPanelDismissed`, `RNBoostAIChatPanelTests`: the SDK's stop before (X) and after (swipe) the disappearance, minimize, abandoned minimize, closing over a visible embedded chat) |
| `isInHumanChat()` | ✔ | I | | ✔ | Android SDK 1.3.2 definition: queue/assigned → sticky `poll` flag; unrecognised status → last response's `poll`; virtual agent → `false`. iOS mapping in XCTest `RNBoostAIModuleHelpersTests`; `false` in virtual-agent mode on the sim |
| `sendFiles(files, msg\|null)` | ✔ | A/I | | ✔ | Upload to `fileUploadServiceEndpointUrl` (first non-blank of backend value, server config, custom config), then post FILES; `fileExpirationSeconds` from the server config, else the custom config. Codes `FILE_ERROR` / `FILE_UPLOAD_ERROR` / `FILE_SEND_ERROR` on both. iOS uploads in the wrapper (mirror of SDK 1.3.5 `uploadFilesToAPI`); multipart body, name/MIME derivation and FILE_ERROR paths covered by XCTest `RNBoostAIFileUploadTests`. sdk.boost.ai answers FILES with "Not in an entity event" outside a file-request flow (`FILE_SEND_ERROR`) |
| `downloadConversation(t\|null)` | ✔ | | 30 | | Resolves `{download: string}` |
| `getMessages()` | ✔ | | 29 | | Array of the conversation's messages, same element shape on both |
| `openChatModal(cfg\|null, options\|null)` | ✔ | A | 38 | ✔ | Opens native chat with the given config, else the `setCustomConfig` one; closing it must not close the host screen. Android: `isDialog: false` → no close/minimize buttons; `startConversationOnLoad: false` → waits for `startPanelConversation` (also after rotation), input blocked; leaving with system Back → one `chatPanelClosed` (none extra after the SDK's own close/minimize; verified on Pixel 6 for Back, X, X after the feedback prompt, minimize); minimize keeps human-chat polling running (close suspends it); options of the wrong type are ignored with a warning (never thrown). iOS: `isDialog` (default true) → full screen with close + minimize; `false` → page sheet without them (swipe down closes, `chatPanelClosed`); close/swipe suspends human-chat polling unless another chat panel is on screen, minimize keeps it (see the polling row); `startConversationOnLoad: false` verified with `userToken`; while waiting the input is blocked (read-only text view, submit disabled): typing, Return and Send send nothing (verified with the sim's hardware keyboard; a read-only text view never brings up the on-screen keyboard) |
| `startPanelConversation(opts\|null)` | ✔ | A | | ✔ | Android: starts the waiting panel (resumed one first) via the SDK's `ChatViewFragment.start(userToken, customPayload)`; other waiting panels are released without a second START; none waiting → logged no-op. Until then a waiting panel's input is blocked and its input field disabled (verified: typing, Send and hardware Enter send nothing; enabled and sending after the call); a non-string `userToken` is ignored with a warning. Verified: embedded (0 messages until called, then welcome) and modal with `userToken` (secure-chat banner shown). iOS: starts ONE waiting panel (the one on screen, else the last opened) via the SDK's `ChatViewController.start(userToken:customPayload:)`; the others are released and attach to that conversation once it has messages (replay + observe, input enabled) without sending a command (the SDK's `startOrResumeConversation` runs with the user token held back, and the panel's `setBackendProperties` keeps a config `chatPanel.settings.userToken` from being re-applied there, so it does not RESUME). Until it starts or attaches a waiting panel's input is blocked: the SDK's `isBlocked` didSet is run (read-only text view, submit disabled) and `sendText` refuses, since the SDK's Return path does not check `isBlocked`. Wire-verified on the iPhone 17e sim: waiting embedded, modal and avatar panels send nothing on typing + hardware Return / Send; after the call input works (POST); embedded + modal waiting → exactly one `START`, also with a config `userToken` → exactly one `RESUME` with `user_token`, both panels show the conversation, typing in the released embedded panel sends a `POST` (with the token); a second call sends nothing. XCTest `RNBoostAIChatPanelTests` (input blocked while waiting/released, enabled once started/attached, Return/submit send nothing; one START/RESUME, also with a config `userToken`; released panels attach; a failed start leaves them waiting) |
| `setUrlHandling(cfg\|null)` | ✔ | A | | ✔ | Android: link matching any `interceptPatterns` is not opened and `BoostAI:onUrlIntercepted {url}` fires, without the `externalLinkClicked` the SDK's link buttons also publish (verified on a link button); `null` → SDK default; a JS reload resets it (verified). SDK 1.3.2 always opens links with `ACTION_VIEW` (system handler), so `openInSystemBrowser` changes nothing; carousel / generic-card buttons bypass the SDK's URL delegate and cannot be intercepted. iOS: `urlHandlingDelegate` of every wrapper panel decides at tap time (so it also applies to messages already shown; carousel/card buttons go through it too); `openInSystemBrowser` → Safari (verified), else in-app `SFSafariViewController`; patterns via `NSRegularExpression.firstMatch` (XCTest) |
| `addListener` / `removeListeners` | ✔ | | 39–42 | | Present (required by `NativeEventEmitter`); no warnings |

### Events

| Event | J | N | D | M | Expected |
|---|---|---|---|---|---|
| `BoostAI:onMessageReceived` `{message}` | ✔ | A/I (converter) | 40 | | Fires for every API message, also headless |
| `BoostAI:onConfigReceived` `{config}` | ✔ | A/I (converter) | 41 | | Fires when the config is fetched from the network (first `initialize`, VAN switch); not when `initialize` returns the cached config. Same converter as `getConfig` |
| `BoostAI:onBackendEvent` `{type, detail?}` | ✔ | A | 42 | ✔ | `detail` forwarded as JSON (Android was dropping it before June); no `detail` key when the SDK passes none (both) |
| `BoostAI:onError` `{error, code?, body?}` | ✔ | | 33, 42 | | See rule above |
| `BoostAI:onUrlIntercepted` `{url}` | ✔ | A/I | | ✔ | Android: once per intercepted tap (verified: `https://vg.no/` in a text message, browser not opened). iOS: same, verified in modal and avatar-opened chat |
| `BoostAI:onUIEvent` `{event, detail?}` | ✔ | | 38, 39 | ✔ | Fires on chat open/close and UI actions on both. SDK-inherent: when a chat panel opens on an existing conversation, Android also fires `conversationIdChanged` + `conversationReferenceChanged` (its panel doesn't seed the id from the backend); iOS doesn't |

### Views

| Item | J | D | M | Expected |
|---|---|---|---|---|
| `BoostAIChatView` prop `isDialog` | ✔ | | ✔ | Android: dialog chrome; minimize → `chatPanelMinimized`, human-chat polling keeps running; close → `chatPanelClosed`, polling suspended unless another chat panel (embedded or the modal chat activity) is resumed (verified one event each). iOS: close + minimize in the header (minimize hidden by `hideMinimizeButton`), also when toggled at runtime; close → feedback prompt when requested, then the embedded chat is removed + `chatPanelClosed`, polling suspended (unless another chat panel is on screen); minimize → removed + `chatPanelMinimized`, human-chat polling keeps running (verified in the human-chat queue); host screen never dismissed |
| `BoostAIChatView` prop `showHeader` (default true) | ✔ | | ✔ | Android: own toolbar filled by the SDK fragment's options menu (title, filter picker, menu, minimize/close with `isDialog`), styled like `ChatViewActivity`; filter pick → `filterValuesChanged` + header shows the filter; minimize → view closed + `chatPanelMinimized`; close → SDK feedback prompt when requested, then view closed + `chatPanelClosed`; host activity never finished; `false` hides it (also at runtime). iOS: the embedded chat sits in a `UINavigationController` (child VC), so the SDK's own header works: filter pick → `filterValuesChanged` + next request carries the new `filter_values` (wire-verified); `false` hides the bar; inside an RN `<Modal>` the SDK no longer shows close/minimize that would dismiss the host |
| `BoostAIChatView` / `BoostAIAvatarView` prop `startConversationOnLoad` (default true) | ✔ | | ✔ | Android: `false` → panel replays existing messages only and waits for `startPanelConversation`, input blocked. iOS: `false` → empty, input blocked until `startPanelConversation` (read-only text view + submit disabled, `sendText` refuses; verified embedded + avatar: typing, hardware Return and Send send nothing, input works after the call; before this fix the text view stayed editable and Return started an anonymous conversation); read when the chat is created |
| `BoostAIChatView` `customConfig` prop | ✔ | | | Deprecated, never reaches native — use `setCustomConfig` |
| Command `close` | ✔ | 44 | ✔ | Closes the chat only; **must not finish the host Activity / dismiss the RN view controller**. Android: suspends human-chat polling only when no other chat panel is resumed — wire-verified on Pixel 6 in the sdk.boost.ai human-chat queue: two embedded chats, `close` one → POLL replies continue (poll timer running); single embedded `close` → POLLs stop while `isInHumanChat()` stays true; embedded `close` while the modal chat is open (element renderer set) → the modal keeps polling |
| Commands `showSettings` / `hideSettings` | ✔ | | ✔ | Open/close the menu. Android: `hideSettings` with no menu open does nothing (no `menuClosed`; the SDK's `hideMenu` publishes it unconditionally), `showSettings` with the menu open does not stack a second one (also two calls in one batch); the header's menu button stays in sync (verified on Pixel 6: one `menuOpened`/`menuClosed` per real open/close). iOS: `showSettings` only opens a menu when none is open (the SDK's `showMenu` stacks a second menu and `hideMenu` removes only the newest, which left a menu that could not be closed). `hideSettings` only acts on an open menu that is not already fading out. Verified on the sim (embedded chat): showSettings twice → one menu, one `menuOpened`; hideSettings → menu gone, one `menuClosed`; a second hideSettings → nothing. XCTest `RNBoostAIChatPanelTests` |
| Commands `showFeedback` / `hideFeedback` | ✔ | | ✔ | Open/close conversation feedback (iOS `hideFeedback` → `hideMenu`) |
| `BoostAIAvatarView` prop `avatarImageResource` | ✔ | | ✔ | Android drawable/mipmap name (unknown name → warning); without one the Boost.ai default agent image is shown (same asset as the iOS SDK; SDK 1.3.2 ships none); tap opens chat with the global config; taps are ignored while the chat it opened is open (verified: double tap → one chat, one `chatPanelOpened`; tap after close opens again). iOS: the SDK's `AgentAvatarView` with the wrapper's tap handling (SDK recognizer disabled): opens the wrapper's panel (element renderer, URL handling, `startConversationOnLoad`) with the config current at tap time; one tap → exactly one `chatPanelOpened` |
| `BoostAIModalTouchable` | ✔ | | ✔ | Press → `onPress` then `openChatModal(customConfig ?? null)` |

### Known bugs pinned by `it.failing` (JS layer)

1. `sendFeedback(id, n)` forwards any number (e.g. `5`) and inherited keys (`'constructor'`) to
   native instead of rejecting in JS — behaviour then depends on each platform (suite step 20).
2. `useBoostAI({ customConfig: { … } })` with an inline object re-runs initialize + setCustomConfig
   forever (identity-compared effect dependency + the hook's own state updates).
3. `useBoostAIMessages` drops a message that arrives while the initial `getMessages()` is pending.

### Type mismatches found by the native drafts (not covered by JS tests)

* `SmartReply` in `src/types/Messages.ts` is `{replies?: {id,text}[]}`, but both native modules emit
  `{va: [...], importantWords: {...}}`.
* `Payload` has no `style`, but both modules forward `payload.style`.
* `ConversationResult.id/reference` are typed required-and-nullable; both modules leave the keys out
  when they are null.
