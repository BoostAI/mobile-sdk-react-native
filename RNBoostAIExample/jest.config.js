module.exports = {
  preset: 'react-native',
  // Mocks the BoostAI TurboModule, so App.tsx runs against the real JS wrapper without native code.
  setupFiles: ['<rootDir>/jest.setup.ts'],
  // The preset's pattern, plus the safe-area-context jest mock (TypeScript source).
  transformIgnorePatterns: [
    'node_modules/(?!((jest-)?react-native|@react-native(-community)?|react-native-safe-area-context)/)',
  ],
};
