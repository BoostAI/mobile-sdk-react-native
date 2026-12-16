// Same preset as the jest transform (jest.config.js). `bob build` uses its own preset
// (configFile: false), so this file only serves tools that read the project's Babel config,
// such as @babel/eslint-parser for the .js files linted by `npm run lint`.
module.exports = {
  presets: ['module:@react-native/babel-preset'],
};
