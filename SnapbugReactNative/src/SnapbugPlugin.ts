/**
 * Base class for all Snapbug React Native plugins.
 */
export abstract class SnapbugPlugin {
  /** The plugin identifier, matching the protocol defined in Protocol.kt. */
  abstract readonly pluginId: string;

  /** Called when the SDK connects to the Snapbug Desktop server. */
  onConnected(): void {}

  /** Called when a message is received from the server for this plugin. */
  onMessageReceived(_method: string, _body: string): void {}
}
