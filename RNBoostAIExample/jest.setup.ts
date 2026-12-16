/**
 * Route `TurboModuleRegistry.getEnforcing('BoostAI')` to the library's typed TurboModule mock
 * (../src/__tests__/__support__/nativeBoostAIMock.ts), like the library's own jest setup does.
 *
 * The library's setup file cannot be reused as is: it resolves `react-native` from the repo root,
 * while the app (and the library copy in node_modules) use this app's `react-native`.
 */
jest.mock('react-native/Libraries/TurboModule/TurboModuleRegistry', () => {
  const actual = jest.requireActual('react-native/Libraries/TurboModule/TurboModuleRegistry');
  const { nativeBoostAI } = require('../src/__tests__/__support__/nativeBoostAIMock');
  return {
    ...actual,
    get: (name: string) => (name === 'BoostAI' ? nativeBoostAI : actual.get(name)),
    getEnforcing: (name: string) =>
      name === 'BoostAI' ? nativeBoostAI : actual.getEnforcing(name),
  };
});

// SafeAreaProvider only renders its children after the native side reports insets; use the
// package's jest mock (fixed metrics) instead.
jest.mock(
  'react-native-safe-area-context',
  () => jest.requireActual<{ default: object }>('react-native-safe-area-context/jest/mock').default,
);
