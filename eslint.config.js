/**
 * ESLint 9 flat config, using the flat export of `@react-native/eslint-config`. The example app has
 * its own lint setup (RNBoostAIExample/).
 */
const reactNativeConfig = require('@react-native/eslint-config/flat');

module.exports = [
  {
    ignores: [
      'lib/',
      'references/',
      'RNBoostAIExample/',
      'android/build/',
      'ios/build/',
      'coverage/',
    ],
  },
  ...reactNativeConfig,
];
