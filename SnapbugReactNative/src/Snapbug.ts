import { NativeEventEmitter, NativeModules } from 'react-native';
import type { EmitterSubscription } from 'react-native';
import NativeSnapbug from './NativeSnapbug';
import { SnapbugPlugin } from './SnapbugPlugin';
import { AnalyticsBuilder } from './plugins/analytics/SnapbugAnalytics';
import { SnapbugNetwork } from './plugins/network/SnapbugNetwork';
import { SnapbugAnalytics } from './plugins/analytics/SnapbugAnalytics';
import { SnapbugCrashReporter } from './plugins/crashreporter/SnapbugCrashReporter';
import { SnapbugLogs } from './plugins/logs/SnapbugLogs';

interface SnapbugConfig {
  plugins?: SnapbugPlugin[];
  /** Host of the Snapbug Desktop app. Leave unset for a simulator or for relay pairing;
   *  pass your Mac's LAN IP for a physical device over Wi-Fi. */
  serverHost?: string;
  /** Project key (`sb_pub_…`, from the desktop's project settings — the same key as the
   *  release inbox). With it the phone joins its project's lobby and connects to whichever
   *  desktop claimed it, without QR or code. Leave unset for pairing as before. */
  projectKey?: string;
  enabled?: boolean;
  appVersion?: string;
  /** Android only: 'BUBBLE' (default), 'FAB' or 'NONE'. */
  overlay?: 'BUBBLE' | 'FAB' | 'NONE';
  collectTimeline?: boolean;
  timelineMaxEvents?: number;
  timelineMaxAgeSeconds?: number;
  catchFatalErrors?: boolean;
  /** Android only. On iOS the shortcut's tap is delivered to the app delegate, which a
   *  module cannot claim, so registering it here would add a menu entry that does nothing. */
  registerHomeScreenShortcut?: boolean;
}

interface SnapbugEvent {
  type: 'message' | 'connected';
  plugin?: string;
  method?: string;
  body?: string;
}

/**
 * Main entry point for the Snapbug React Native SDK.
 *
 * Usage:
 * ```typescript
 * import { Snapbug } from 'snapbug-react-native';
 *
 * // All plugins enabled by default:
 * Snapbug.start();
 *
 * // Or specify only the plugins you need:
 * Snapbug.start({ plugins: [new SnapbugNetwork()] });
 * ```
 */
export class Snapbug {
  private static plugins: SnapbugPlugin[] = [];
  private static eventSubscription: EmitterSubscription | null = null;
  private static initialized = false;

  /**
   * Starts the Snapbug SDK with the given plugins.
   *
   * This is the whole integration — no Kotlin in your MainActivity and no Swift in your
   * AppDelegate. It boots the native SDK (all native plugins plus the debug overlay) and
   * connects the JS plugins to the native bridge. When called without arguments, all
   * plugins are enabled.
   *
   * If the host app already starts the native SDK itself, that instance is kept and only
   * the JS side is wired up.
   */
  static start(config: SnapbugConfig = {}): void {
    this.plugins = config.plugins ?? Snapbug.defaultPlugins();
    this.initialized = true;

    if (!NativeModules.SnapbugReactNative) {
      console.warn('[Snapbug] Native module not found. Bridge events disabled.');
      return;
    }

    const eventEmitter = new NativeEventEmitter(
      NativeModules.SnapbugReactNative
    );

    // Subscribe before starting: the native side registers its bridge listeners as part of
    // start(), and a connection that lands first would otherwise go unheard.
    this.eventSubscription?.remove();
    this.eventSubscription = eventEmitter.addListener(
      'onSnapbugEvent',
      (event: SnapbugEvent) => this.onEvent(event)
    );

    const { plugins: _plugins, ...nativeOptions } = config;
    NativeSnapbug?.start(nativeOptions)?.catch((error: unknown) => {
      console.warn('[Snapbug] Native start failed:', error);
    });
  }

  /** Stops the SDK and cleans up resources. */
  static stop(): void {
    this.eventSubscription?.remove();
    this.eventSubscription = null;
    this.plugins = [];
    this.initialized = false;
  }

  /** Sends a plugin message to the Snapbug Desktop server. */
  static sendMessage(plugin: string, method: string, body: string): void {
    NativeSnapbug?.sendMessage(plugin, method, body);
  }

  /** Updates the server host and triggers reconnection. */
  static updateServerHost(host: string): void {
    NativeSnapbug?.updateServerHost(host);
  }

  /** Returns the AnalyticsBuilder for the given analytics table. */
  static analytics(analyticsTableId: string): AnalyticsBuilder {
    return new AnalyticsBuilder(analyticsTableId);
  }

  /** Returns a plugin instance by type. */
  static getPlugin<T extends SnapbugPlugin>(
    PluginClass: new (...args: any[]) => T
  ): T | undefined {
    return this.plugins.find((p) => p instanceof PluginClass) as T | undefined;
  }

  /** Returns all available plugins with default configuration. */
  private static defaultPlugins(): SnapbugPlugin[] {
    return [
      new SnapbugNetwork(),
      new SnapbugAnalytics(),
      new SnapbugCrashReporter(),
      new SnapbugLogs(),
    ];
  }

  private static onEvent(event: SnapbugEvent): void {
    switch (event.type) {
      case 'connected':
        for (const plugin of this.plugins) {
          plugin.onConnected();
        }
        break;

      case 'message':
        if (event.plugin && event.method && event.body) {
          for (const plugin of this.plugins) {
            if (plugin.pluginId === event.plugin) {
              plugin.onMessageReceived(event.method, event.body);
            }
          }
        }
        break;
    }
  }
}
