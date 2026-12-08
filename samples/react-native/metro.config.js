const path = require('path');
const {getDefaultConfig, mergeConfig} = require('@react-native/metro-config');

const snapbugReactNativePath = path.resolve(__dirname, '../../SnapbugReactNative');

const config = {
  watchFolders: [snapbugReactNativePath],
  resolver: {
    nodeModulesPaths: [
      path.resolve(__dirname, 'node_modules'),
    ],
    // The library is a `file:` dependency, so Metro resolves its imports by walking up from
    // its own directory. If someone runs `npm install` in the library (for `tsc` or lint),
    // that walk finds the library's own react-native copy — a second, older React than the
    // native binary was built against — and the app dies at startup on
    // "TurboModuleRegistry.getEnforcing('PlatformConstants') could not be found".
    blockList: [
      new RegExp(`^${snapbugReactNativePath.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}/node_modules/.*`),
    ],
    // Ensure snapbug-react-native resolves to the local package
    extraNodeModules: {
      'snapbug-react-native': snapbugReactNativePath,
    },
  },
};

module.exports = mergeConfig(getDefaultConfig(__dirname), config);
