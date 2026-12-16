/**
 * ESLint 9 flat config. `@react-native/eslint-config` 0.83 only ships the legacy (eslintrc) format,
 * so it is loaded through FlatCompat (same setup as the library in the repository root).
 */
const { FlatCompat } = require('@eslint/eslintrc');

const compat = new FlatCompat({ baseDirectory: __dirname });

module.exports = [
  { ignores: ['android/', 'ios/', 'vendor/'] },
  ...compat.extends('@react-native'),
];
