/**
 * Jest config for the library's JS unit tests (see docs/TESTING.md).
 *
 * The TurboModule (`TurboModuleRegistry.getEnforcing('BoostAI')`) is replaced by a typed mock in
 * src/__tests__/__support__/setup.ts — no native code runs here.
 *
 * Babel options are given inline (instead of relying on babel.config.js) so the tests always use the
 * RN 0.89 preset, including its codegen plugin that turns `*NativeComponent.ts` specs into view configs.
 */
const babelJestOptions = {
  configFile: false,
  babelrc: false,
  presets: ['module:@react-native/babel-preset'],
};

module.exports = {
  preset: '@react-native/jest-preset',
  roots: ['<rootDir>/src'],
  testMatch: ['<rootDir>/src/**/__tests__/**/*.test.{ts,tsx}'],
  setupFiles: ['<rootDir>/src/__tests__/__support__/setup.ts'],
  transform: {
    // Same key as the @react-native/jest-preset transform so this entry replaces it.
    '^.+\\.(js|ts|tsx)$': ['babel-jest', babelJestOptions],
  },
  modulePathIgnorePatterns: [
    '<rootDir>/lib/',
    '<rootDir>/RNBoostAIExample/',
    '<rootDir>/references/',
  ],
  clearMocks: true,
  collectCoverageFrom: ['src/**/*.{ts,tsx}', '!src/**/__tests__/**', '!src/types/**'],
};
