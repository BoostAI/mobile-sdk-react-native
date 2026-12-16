# Changelog

## 1.1.0

Brings iOS and Android to feature parity with each other and with the native Boost.ai SDKs
(iOS 1.3.x, Android 1.3.2).

### Breaking / upgrade notes

- **Android: Kotlin ≥ 2.3.0 required.** The bundled Android SDK 1.3.2 is compiled with Kotlin 2.4.
  Set `kotlinVersion = "2.3.0"` (or newer) **and** a versioned `kotlin-gradle-plugin` classpath in
  `android/build.gradle`, and use compileSdk ≥ 35. See README → "Android requirements".
- **iOS: deployment target ≥ 15.1**, Boost.ai iOS SDK `~> 1.3`. CocoaPods Trunk is read-only (last
  `BoostAI` there: 1.3.4); pin newer SDK releases to the git tag in your Podfile (README → "iOS requirements").
- **React Native ≥ 0.83 with the New Architecture** (peer dependency updated). Older versions cannot build the
  module: React Native's codegen before 0.83 turns the `delete()` method into a C++ method named `delete`.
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

### Fixed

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

### Added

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
