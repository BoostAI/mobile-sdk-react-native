const {
  transformIgnorePatterns: [presetIgnorePattern],
} = require('@react-native/jest-preset');

// Packages outside the preset's list whose sources must be transformed too: the safe-area-context
// jest mock and the library's native component specs, which its lib/ keeps as TypeScript source
// for codegen (both TypeScript).
const transformedPackages = ['react-native-safe-area-context', '@boostai/mobile-sdk-react-native'];

module.exports = {
  preset: '@react-native/jest-preset',
  // Mocks the BoostAI TurboModule, so App.tsx runs against the real JS wrapper without native code.
  setupFiles: ['<rootDir>/jest.setup.ts'],
  // The preset's pattern, with the packages above added to the ones it does not ignore.
  transformIgnorePatterns: [
    presetIgnorePattern.replace(
      'node_modules/(?!',
      `node_modules/(?!(?:${transformedPackages.join('|')})/|`,
    ),
  ],
};
