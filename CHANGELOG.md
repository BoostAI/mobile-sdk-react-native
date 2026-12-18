# Changelog

## 1.1.0 — 2026-12-18

Feature parity between iOS and Android and with the native Boost.ai SDKs (iOS 1.3.x, Android 1.3.2), and
React Native 0.89 support. Requires React Native ≥ 0.80 with the New Architecture.

### React Native 0.89 support

The library and the example app were moved from React Native 0.83 to 0.89.1.

#### Breaking / upgrade notes

- **React Native ≥ 0.80** (was ≥ 0.76, which never worked). Verified: 0.89.1 (all test layers), and
  0.80.3, 0.81.6 and 0.82.1 with the packed package in new template apps (install, type-check, iOS
  simulator and Android Debug builds, `BoostAI.initialize()` resolving on an iOS simulator and a Pixel 6).
  0.79 is not supported: its codegen cannot read `CodegenTypes.*` types, and the Android CMake setup
  uses `target_compile_reactnative_options` (added in RN 0.80).
- The native TurboModule method `delete` is now `deleteConversation`: React Native's codegen before 0.83
  emits each spec method as a C++ method of the same name, and `delete` is a C++ keyword, so 0.80–0.82
  builds failed. JS callers are unaffected: `BoostAI.delete()` still works and is now an alias of the new
  `BoostAI.deleteConversation()`. Only code that calls the TurboModule directly must use the new name.
- The codegen specs import `codegenNativeComponent` and `CodegenTypes` from `react-native` instead of deep
  `react-native/Libraries/...` paths, which RN 0.89's TypeScript types no longer resolve. The generated
  codegen schema is unchanged.
- **Android:** React Native 0.89 apps need no Kotlin change: the template's Kotlin 2.3.21 meets the
  SDK's **Kotlin ≥ 2.3.0** requirement. Apps on RN 0.80–0.88 still have to set `kotlinVersion` and a
  versioned `kotlin-gradle-plugin`, and RN 0.80 apps compileSdk 36 (README → "Android requirements"). The library's fallbacks when the
  app sets nothing are now compileSdk/targetSdk 37 and Kotlin 2.3.21 (RN 0.89's defaults); its standalone
  build uses AGP 9.2.1. The library no longer calls `getDefaultProguardFile('proguard-android.txt')`,
  which AGP 9 rejects.
- **iOS:** deployment target unchanged (15.1, the same as React Native 0.89).
- **Jest:** `lib/` now contains the TypeScript source of the native component specs (`*NativeComponent.ts`),
  because react-native-builder-bob 0.44 keeps them for codegen. Jest setups that import this package
  must transform it (README → "Jest").

#### Changed

- Dev tooling: react-native 0.89.1, react 19.3.0, `@react-native/*` 0.89.1, `@react-native/jest-preset`
  (replaces the `react-native` Jest preset), react-native-builder-bob 0.20 → 0.44 (its JSX output now uses
  the automatic runtime), TypeScript 6, `@testing-library/react-native` 14 (async APIs, `test-renderer`),
  ESLint 9 with `@react-native/eslint-config/flat` (no FlatCompat or overrides).
- `NativeEventEmitter` is typed with the event payloads, as RN 0.89's types require.
- XCTest spec: depends on `hermes-engine`, because React Native 0.89's prebuilt `React.framework` links
  `hermesvm.framework` and the hostless test bundle must embed it.
- Example app: React Native 0.89.1 template (Gradle 9.4.1, AGP 9.2.1, compileSdk/targetSdk 37,
  edge-to-edge, `SceneDelegate` as in the template, prebuilt React Native core on iOS),
  react-native-safe-area-context 5.11.1. The Podfile `fmt` patch for Xcode 26 is gone: RN 0.89 uses
  prebuilt dependencies with fmt 12.1.

### Native SDK parity

Brings iOS and Android to feature parity with each other and with the native Boost.ai SDKs
(iOS 1.3.x, Android 1.3.2).

#### Breaking / upgrade notes

- **Android: Kotlin ≥ 2.3.0 required.** The bundled Android SDK 1.3.2 is compiled with Kotlin 2.4.
  Set `kotlinVersion = "2.3.0"` (or newer) **and** a versioned `kotlin-gradle-plugin` classpath in
  `android/build.gradle`, and use compileSdk ≥ 36 (the SDK's AAR metadata requires it). See README →
  "Android requirements".
- **iOS: deployment target ≥ 15.1**, Boost.ai iOS SDK `~> 1.3`. CocoaPods Trunk is read-only (last
  `BoostAI` there: 1.3.4); pin newer SDK releases to the git tag in your Podfile (README → "iOS requirements").
- **React Native ≥ 0.80 with the New Architecture** (peer dependency updated; see the React Native 0.89 section
  above for what was verified).
- **iOS message payloads use camelCase keys** (e.g. `postedId`), matching the TypeScript types and
  Android. 1.0.0 emitted snake_case keys on iOS.
- **Android UI event names are camelCase** (`chatPanelOpened`), matching the TypeScript `BoostAIEvent`
  type. 1.0.0 emitted lowercased names on Android.
- Types: `SmartReply` now describes what the native SDKs actually return (`{ va, importantWords }`);
  `SmartReplyOption` was removed. `ConversationResult.id`/`reference` are optional. `ChatStatus` and
  `FunctionType` include `'unknown'`.
- `BoostAIChatView`'s `customConfig` prop is deprecated: it never reached native. Use
  `BoostAI.setCustomConfig()` before mounting the view.
- `BoostAIChatView` now shows the chat header (title, filter picker, menu) by default. If your app draws its own
  header above the view, set `showHeader={false}` to avoid two headers.
- `sendConversationFeedback(rating)` sends 1 for any rating > 0 and 0 otherwise on both platforms (thumbs
  up/down; Android's own feedback sheet sends -1 for negative).
- Android `BoostAIAvatarView` without `avatarImageResource` shows the Boost.ai default agent image (as on iOS)
  instead of nothing.

#### Fixed

- **iOS `setCustomConfig` / `openChatModal(customConfig)` now apply the config** (1.0.0 ignored it), incl.
  `chatPanel.header.filters.filterValues` and `settings.startLanguage`.
- **iOS events now reach JS** (`onMessageReceived`, `onConfigReceived`, `onBackendEvent`, `onUIEvent`, `onError`).
- iOS ChatView commands (`close`, `showSettings`, `hideSettings`, `showFeedback`, `hideFeedback`) work
  under the New Architecture.
- iOS avatar no longer opens two chats per tap.
- iOS `clientTyping` resolves `{ length, maxLength }`; `resume()` sends the conversation id and honours
  options; `downloadConversation(userToken)` passes the token.
- Android ChatView `close` no longer closes the whole app.
- `chatPanelClosed` is published on every way out of a chat panel, including Android back.
- Messages longer than `maxInputChars` are rejected (`SEND_ERROR`) on Android too.
- Android: several mounted chat/avatar views no longer share state; unmounting leaves no fragment running;
  views work inside an RN `<Modal>`; no extra gap above the keyboard.
- Android: integers in `customPayload` stay integers; explicit `null` config fields no longer fail
  `setCustomConfig`; `sendFiles` can no longer post the same files twice.
- `sendFeedback(0)` removes feedback on both platforms (iOS recorded negative feedback).
- `getConfig()` → `setCustomConfig()` round-trips without loss on both platforms (colours in CSS order
  `#RRGGBB`/`#RRGGBBAA`; invalid colours are ignored with a warning).
- `initialize()` with a different domain no longer returns the previous bot's config, conversation or
  user token.
- Hooks: `useBoostAI` no longer re-initialises on every render when `customConfig` is an inline object;
  `useBoostAIMessages` keeps messages that arrive during the initial fetch; `useBoostAIEvents` no longer
  resubscribes on every render.

#### Added

- Backend setters: `setCustomPayload`, `setFilterValues` (`null` clears), `setReference`, `setVanId`,
  `setSkill`, `setPollInterval`, `setClean`, `setAllowDeleteConversation`,
  `setAllowAutomaticResetConversationState`, `setMaxInputChars`, `setPrivacyPolicyUrl`,
  `setAcceptLanguageHeader`.
- `loginEvent(userToken)` for secure chat.
- `start(options)` / `resume(options)` (`StartOptions`, `ResumeOptions`).
- Headless `start()`/`resume()` use the custom config's `startLanguage` and filter values, like the
  native chat panels.
- `sendFiles(files, message)` on both platforms (`FileToSend`: `{ uri, name?, type? }`). iOS uploads in the
  wrapper (the SDK's upload function is internal): same multipart request, `expiry` and certificate
  pinning as SDK 1.3.5. Error codes on both: `FILE_ERROR`, `FILE_UPLOAD_ERROR`, `FILE_SEND_ERROR`.
- Human-chat polling controls: `startPolling`, `stopPolling`, `suspendPolling`, `allowPolling`,
  `isInHumanChat()`. iOS implements suspend/allow in the wrapper (Android SDK 1.3.2 semantics).
- iOS fonts: `chatPanel.styling.fonts.*` take font PostScript names (fonts bundled with the app), used
  at the SDK's default size for each text style; unknown names keep the default and log a warning.
- Custom message rendering: `setElementRenderer(name, Component, { elementTypes, jsonTypes })` /
  `clearElementRenderer()` render matching elements in all native panels with a React Native component.
- `BoostAIChatView` header (title, filter picker, menu) on both platforms (`showHeader`, default true); before,
  the embedded view had no header, so the filter picker was unreachable. `isDialog` close/minimize on iOS too.
- Async login: `startConversationOnLoad` (ChatView, avatar, `openChatModal`) + `startPanelConversation({ userToken,
  customPayload })`.
- `openChatModal(config, { isDialog, startConversationOnLoad })`; `BoostAIModalTouchable` `modalOptions`.
- Link handling: `setUrlHandling({ interceptPatterns, openInSystemBrowser })` + `addUrlInterceptedListener`.
- Cross-platform fonts: `registerFont(name, { android, ios } | string | number)`.
- `BoostAIAvatarView` (exported).
- `sendFeedback` accepts `'positive' | 'negative' | 'remove_positive' | 'remove_negative'`.
- Errors carry stable `code`s; `onError` includes `body` (raw server response) on Android when available.
- Tests: JS unit tests (Jest), native converter tests (XCTest, JUnit) and an on-device parity suite in
  the example app. See `docs/TESTING.md`.
