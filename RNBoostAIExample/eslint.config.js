/**
 * ESLint 9 flat config, using the flat export of `@react-native/eslint-config` (same setup as the
 * library in the repository root).
 */
const reactNativeConfig = require('@react-native/eslint-config/flat');

module.exports = [{ ignores: ['android/', 'ios/', 'vendor/'] }, ...reactNativeConfig];
