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

**Requirements:** React Native ≥ 0.76 with the New Architecture enabled (tested with 0.83).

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
**Kotlin ≥ 2.3.0** and **compileSdk ≥ 35** (36 recommended, which is what the SDK targets).
With an older Kotlin (e.g. React Native's default 2.1.20) the build fails with
`Module was compiled with an incompatible version of Kotlin. The binary version of its metadata is 2.4.0, expected version is 2.1.0`.

Set both the version and the Kotlin Gradle plugin in `android/build.gradle` — React Native's
template leaves the plugin unversioned, which pins it to React Native's own Kotlin version:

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
BoostAI.getMessages()
```

### Components

**BoostAIChatView** - Embedded chat view. It uses the config set with `BoostAI.setCustomConfig()`
(call it before mounting the view); mount one embedded chat at a time.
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

## Platform differences

- `sendFiles` accepts `file://` URIs on both platforms (iOS also absolute paths), and `content://` URIs on
  Android only.
- Fonts: on Android, `chatPanel.styling.fonts` values are names registered with `registerFont`. On iOS they
  are the PostScript names of fonts bundled with the app (`UIAppFonts`), used at the SDK's default size
  for each text style, and `registerFont` is a no-op. Register the Android font under its iOS PostScript
  name to share one config. An unknown iOS font name keeps the default font and logs a warning.
- `isDialog` (ChatView) is Android-only.
- `suspendPolling`: the Android SDK ignores responses that arrive while polling is suspended. The iOS SDK
  restarts the poll timer itself on every human-chat response, so the wrapper stops it again right away.
  No POLL is sent, but the timer is briefly created. Opening a chat panel lifts the suspension on both
  platforms.
- `clientTyping().length` follows the native SDK: grapheme count on iOS, UTF-16 code units on Android.

## License

GPL-3.0

---

**Repository:** https://github.com/BoostAI/mobile-sdk-react-native
