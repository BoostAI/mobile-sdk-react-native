/**
 * Jest setup: route `TurboModuleRegistry.getEnforcing('BoostAI')` to the typed mock.
 *
 * Only the `BoostAI` module is replaced; every other lookup falls through to React Native's own
 * registry (which the react-native jest preset already backs with its NativeModules mock).
 * `NativeEventEmitter` is intentionally NOT mocked: the real one is used so tests prove that the
 * wrapper subscribes through `RCTDeviceEventEmitter` with the exact `BoostAI:on*` event names.
 */
jest.mock('react-native/Libraries/TurboModule/TurboModuleRegistry', () => {
  const actual = jest.requireActual('react-native/Libraries/TurboModule/TurboModuleRegistry');
  const { nativeBoostAI } = require('./nativeBoostAIMock');
  return {
    ...actual,
    get: (name: string) => (name === 'BoostAI' ? nativeBoostAI : actual.get(name)),
    getEnforcing: (name: string) =>
      name === 'BoostAI' ? nativeBoostAI : actual.getEnforcing(name),
  };
});
