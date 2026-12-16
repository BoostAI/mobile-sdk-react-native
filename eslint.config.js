/**
 * ESLint 9 flat config. `@react-native/eslint-config` 0.83 only ships the legacy (eslintrc) format,
 * so it is loaded through FlatCompat. The example app has its own lint setup (RNBoostAIExample/).
 */
const { FlatCompat } = require('@eslint/eslintrc');

const compat = new FlatCompat({ baseDirectory: __dirname });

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
  ...compat.extends('@react-native'),
];
