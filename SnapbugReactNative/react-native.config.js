module.exports = {
  dependency: {
    platforms: {
      android: {
        packageImportPath: 'import io.snapbug.sdk.reactnative.SnapbugReactNativePackage;',
        packageInstance: 'new SnapbugReactNativePackage()',
      },
      ios: {},
    },
  },
};
