/// Base class for all Snapbug Flutter plugins.
///
/// Plugins can send messages to the Desktop server and receive messages back.
abstract class SnapbugFlutterPlugin {
  /// The plugin identifier, matching the protocol defined in Protocol.kt.
  String get pluginId;

  /// Called when the SDK connects to the Snapbug Desktop server.
  void onConnected() {}

  /// Called when a message is received from the server for this plugin.
  void onMessageReceived(String method, String body) {}
}
