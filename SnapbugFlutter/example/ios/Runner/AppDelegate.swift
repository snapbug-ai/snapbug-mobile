import Flutter
import UIKit

// No Snapbug code here on purpose: `Snapbug.start()` on the Dart side boots the native SDK
// through the plugin. If this file ever needs Swift again, the plugin has regressed.
@main
@objc class AppDelegate: FlutterAppDelegate {
  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    GeneratedPluginRegistrant.register(with: self)
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }
}
