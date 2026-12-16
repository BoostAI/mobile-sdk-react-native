# @boostai/mobile-sdk-react-native

React Native wrapper for Boost.ai SDK.

## Features

- Full-screen embedded chat view
- Modal chat trigger component
- React hooks for SDK operations
- TypeScript support
- New Architecture support (TurboModules + Fabric)

## Installation

```sh
npm install @boostai/mobile-sdk-react-native
```

**Requirements:** React Native ≥ 0.80 with the New Architecture enabled. Tested with 0.89.1 (all test
layers on iOS and Android). 0.80.3, 0.81.6 and 0.82.1 were verified with the packed package in new apps
from the React Native template: install, type-check, iOS (simulator) and Android Debug builds, and
`BoostAI.initialize()` resolving on an iOS simulator and an Android device. On Xcode 26 these versions
need React Native's own `fmt` workaround in the Podfile (unrelated to this library).

React Native 0.79 and older are not supported. Their codegen cannot read the specs' `CodegenTypes.*`
types (0.79: `Unknown prop type for "startConversationOnLoad"`), and the module's Android CMake setup
uses `target_compile_reactnative_options`, which React Native added in 0.80.

### iOS requirements

- iOS deployment target **≥ 15.1**.
- The wrapper depends on the Boost.ai iOS SDK `BoostAI ~> 1.3`. CocoaPods Trunk became read-only on
  2 December 2026, so the newest `BoostAI` published there is 1.3.4. To use a newer SDK release, pin it to
  the git tag in your `ios/Podfile` (inside your app target):

```ruby
pod 'BoostAI', :git => 'https://github.com/BoostAI/mobile-sdk-ios.git', :tag => '1.3.5'
```

### Android requirements

The bundled Boost.ai Android SDK (1.3.x) is compiled with Kotlin 2.4, so the app must build with
**Kotlin ≥ 2.3.0** and **compileSdk ≥ 36**. With an older Kotlin the build fails with
`Module was compiled with an incompatible version of Kotlin. The binary version of its metadata is 2.4.0, expected version is 2.1.0`;
with compileSdk 35 `checkDebugAarMetadata` fails because the SDK requires compileSdk 36 or later.

- **React Native ≥ 0.89:** nothing to do. Its template already uses Kotlin 2.3.21 and compileSdk 37.
- **React Native 0.80–0.88** (default Kotlin 2.1.20 or 2.2.0; 0.80 also defaults to compileSdk 35): set
  compileSdk 36 and both the Kotlin version and the Kotlin Gradle plugin in `android/build.gradle`. React
  Native's template leaves the plugin unversioned, which pins it to React Native's own Kotlin version:

```groovy
buildscript {
    ext {
        compileSdkVersion = 36
        targetSdkVersion = 36
        kotlinVersion = "2.3.0"
    }
    dependencies {
        classpath("com.android.tools.build:gradle")
        classpath("com.facebook.react:react-native-gradle-plugin")
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:$kotlinVersion")
    }
}
```

### Jest

`lib/` contains the TypeScript source of the two native component specs (`*NativeComponent.ts`), which
React Native's codegen reads. If your Jest tests import this package, let Jest transform it, e.g. with
React Native 0.89's `@react-native/jest-preset`:

```js
const { transformIgnorePatterns: [presetPattern] } = require('@react-native/jest-preset');

module.exports = {
  preset: '@react-native/jest-preset',
  transformIgnorePatterns: [
    presetPattern.replace('node_modules/(?!', 'node_modules/(?!@boostai/mobile-sdk-react-native/|'),
  ],
};
```

The native module itself is not available in Jest: mock `TurboModuleRegistry.getEnforcing('BoostAI')`
(see `RNBoostAIExample/jest.setup.ts`).

## Quick Start

### Initialize the SDK

```tsx
import { useBoostAI } from '@boostai/mobile-sdk-react-native';

function App() {
  const { isInitialized } = useBoostAI({
    domain: 'your-domain.boost.ai',
    languageCode: 'en-US',
    autoStart: true
  });

  if (!isInitialized) return <LoadingScreen />;

  return <YourApp />;
}
```

### Embedded Chat View

```tsx
import { BoostAIChatView } from '@boostai/mobile-sdk-react-native';

function ChatScreen() {
  return <BoostAIChatView style={{ flex: 1 }} />;
}
```

### Modal Chat Trigger

Wrap any component to open chat in a modal:

```tsx
import { BoostAIModalTouchable } from '@boostai/mobile-sdk-react-native';

function ChatButton() {
  return (
    <BoostAIModalTouchable>
      <View style={styles.fab}>
        <Icon name="chat" size={24} color="white" />
      </View>
    </BoostAIModalTouchable>
  );
}
```

### Per-market filter values and language

Filter values and the start language can be set through the custom config. They apply to the native
chat panels and to a headless `BoostAI.start()`/`resume()` on both platforms:

```tsx
await BoostAI.setCustomConfig({
  chatPanel: {
    header: { filters: { filterValues: ['se'] } },
    settings: { startLanguage: 'sv-SE' },
  },
});
BoostAI.openChatModal();
```

Calling `setCustomConfig` again with other filter values (e.g. when the user switches market) applies
the new values. Values set explicitly with `BoostAI.setFilterValues(values)` (or
`start({ filterValues })`) take precedence over the config until you call `BoostAI.setFilterValues(null)`.
`startLanguage` is used when a conversation starts or resumes; call `BoostAI.resetConversation()` first
to switch the language of a conversation that is already in progress.

### Hooks

**useBoostAI** - Initialize SDK and control conversations:
```tsx
const { isInitialized, sendMessage, start, stop } = useBoostAI({
  domain: 'your-domain.boost.ai',
  autoStart: true
});
```

**useBoostAIMessages** - Subscribe to messages:
```tsx
const { messages, isLoading } = useBoostAIMessages();
```

**useBoostAIEvents** - Listen to events:
```tsx
useBoostAIEvents('chatPanelOpened', () => console.log('Chat opened'));
```

## API Reference

### BoostAI Module

```tsx
BoostAI.initialize(domain: string)
BoostAI.setCustomConfig(config: ChatConfig)
BoostAI.setLanguageCode(code: string)
BoostAI.sendMessage(text: string)
BoostAI.start() / stop() / resume()
BoostAI.deleteConversation()   // BoostAI.delete() is an alias
BoostAI.getMessages()
```

### Components

**BoostAIChatView** - Embedded chat view. It uses the config set with `BoostAI.setCustomConfig()`
(call it before mounting the view). Several embedded chats can be mounted, but mount one at a time if no
conversation exists yet: each one that starts empty sends its own START.
```tsx
<BoostAIChatView style={{ flex: 1 }} />
```

**BoostAIModalTouchable** - Modal trigger wrapper
```tsx
<BoostAIModalTouchable customConfig={config}>
  {children}
</BoostAIModalTouchable>
```

## Configuration

```tsx
const config: ChatConfig = {
  chatPanel: {
    header: {
      title: 'Customer Support'
    },
    styling: {
      primaryColor: '#6200EE',
      contrastColor: '#FFFFFF'
    },
    settings: {
      startLanguage: 'en-US',
      rememberConversation: true
    }
  }
};
```

## Events

Available events: `chatPanelOpened`, `chatPanelClosed`, `messageSent`, `conversationDeleted`, `actionLinkClicked`, and more.

## Custom message rendering

Render chosen message elements in the native chat panels (modal, `BoostAIChatView`, avatar) with your own
React Native component. Elements that don't match keep the SDK's default rendering.

```tsx
function OrderCard({ element }: ElementRendererProps) {
  const order = element.payload.json;
  return (
    <View>
      <Text>Order {order.id}</Text>
      <Button title="Track" onPress={() => BoostAI.sendMessage(`Track order ${order.id}`)} />
    </View>
  );
}

BoostAI.setElementRenderer('OrderCard', OrderCard, { jsonTypes: ['order'] }); // default: all json elements
// BoostAI.clearElementRenderer();
```

The component is as wide as a message and as tall as its content. It can call `BoostAI.*` for interaction.

## Login, links and panel options

```tsx
// Open the chat now, start once the user's token is known (async login)
<BoostAIChatView startConversationOnLoad={false} style={{ flex: 1 }} />
BoostAI.openChatModal(undefined, { startConversationOnLoad: false, isDialog: true });
BoostAI.startPanelConversation({ userToken });

// Handle deep links yourself instead of opening them
BoostAI.setUrlHandling({ interceptPatterns: ['^myapp://'], openInSystemBrowser: true });
BoostAI.addUrlInterceptedListener(({ url }) => Linking.openURL(url));

// Fonts for chatPanel.styling.fonts (e.g. bodyFont: 'brand')
BoostAI.registerFont('brand', { android: 'inter_regular', ios: 'Inter-Regular' });
```

`BoostAIChatView` shows the chat header (title, filter picker, menu) by default; `showHeader={false}` hides it,
`isDialog` adds close and minimize buttons.

## Platform differences

- `sendFiles` accepts `file://` URIs on both platforms (iOS also absolute paths), and `content://` URIs on
  Android only.
- Fonts: on Android, `styling.fonts` values must be names registered with `registerFont` (a `res/font`
  resource name or `R.font` ID); unregistered names keep the default font and log a warning. On iOS a value is a
  registered name or, failing that, used directly as the PostScript name of a font bundled with the app, at the
  SDK's default size for each text style.
- Custom element rendering: `ElementRendererProps.responseId` and `isClient` are only set on Android (the iOS
  SDK passes only the element). A rendered element's local React state is lost when it scrolls out of view or
  the device rotates.
- URL handling: `openInSystemBrowser` changes nothing on Android, where the SDK already opens links with the
  system handler. On Android, buttons inside carousels and generic cards bypass the SDK's link hook and can't be
  intercepted; on iOS the privacy-policy link in the chat menu can't.
- `isDialog` minimize removes an embedded chat on both platforms (like close, but publishes
  `chatPanelMinimized`, and the conversation and human-chat polling continue).
- "Delete conversation" in the chat menu: a presented iOS panel (modal, avatar) closes (`chatPanelClosed`); an
  embedded iOS panel starts a new conversation without the config's `startLanguage`/trigger settings; Android
  keeps the panel open and starts a new conversation with them.
- `startConversationOnLoad: false` over an existing conversation: Android shows the transcript while waiting, iOS
  shows an empty panel until `startPanelConversation`.
- `openChatModal(…, { isDialog: false })`: iOS shows a page sheet the user can swipe down; Android shows the
  full-screen chat, closed with back.
- Fonts in message text: on iOS, bot messages rendered as HTML only take the font *family* from
  `styling.fonts` (the SDK's HTML styling sets its own weight); buttons, links and the input use the full font.
- Android: while an element renderer is set, `AppState` stays `active` while the chat screen is open. Without a
  renderer, Android's chat screen is a separate activity and `AppState` may report `background`.
- Closing or unmounting a chat panel suspends human-chat polling on both platforms unless another chat panel
  is still on screen (minimize keeps it). A headless/custom JS UI that keeps the human chat going afterwards
  calls `BoostAI.allowPolling()` or `startPolling()`.
- In the background: the Android SDK suspends polling while its chat is paused; the iOS SDK keeps polling while
  the app runs in the background (until iOS suspends the app).
- `suspendPolling`: the Android SDK ignores responses that arrive while polling is suspended. The iOS SDK
  restarts the poll timer itself on every human-chat response, so the wrapper stops it again right away.
  No POLL is sent, but the timer is briefly created. Opening a chat panel lifts the suspension on both
  platforms.
- `clientTyping().length` and the `maxInputChars` check follow the native SDK: grapheme count on iOS, UTF-16 code
  units on Android (a long emoji message can be rejected on Android but not on iOS).
- `pollStop()` ends human chat on both platforms with one extra POLL: the server's POLLSTOP reply still says
  polling is on, and the next POLL returns the virtual-agent state that ends it.

## Known limitations

- `startPanelConversation` starts one waiting panel; other waiting panels join that conversation once its first
  message arrives. If that start fails, they stay waiting until a conversation exists.
- A chat panel that is already open does not reliably pick up a later `setCustomConfig` (header, filters,
  colours, language; on Android some header and screen styling is re-read, the rest isn't). Call
  `BoostAI.resetConversation()` and open the chat again to switch market or language.
- Not exposed from the native SDKs: replacing the SDK's settings menu, feedback screen or whole response
  views (only per-element rendering); `Response.isTempId`; `clientTimezone`; sending arbitrary raw commands;
  read-only backend state getters (`chatStatus`, `isBlocked`, …); a custom avatar image or size on iOS
  (`avatarImageResource` is Android-only).
- Native SDK issues found while building this release are listed in the repository (smart replies use
  different JSON keys on iOS and Android, so they may be empty on one platform).

## License

GPL-3.0

---

**Repository:** https://github.com/BoostAI/mobile-sdk-react-native
