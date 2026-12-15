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

**Requirements:** React Native 0.70.0 or higher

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

**BoostAIChatView** - Embedded chat view
```tsx
<BoostAIChatView style={{ flex: 1 }} customConfig={config} />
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

## License

GPL-3.0

---

**Repository:** https://github.com/Grensesnitt/boostai-mobile-sdk-react-native
