import type { TurboModule } from 'react-native';
import { TurboModuleRegistry } from 'react-native';

/**
 * TurboModule spec for the native Snapbug bridge.
 */
export interface Spec extends TurboModule {
  start(options: Object): Promise<boolean>;
  sendMessage(plugin: string, method: string, body: string): void;
  updateServerHost(host: string): void;
  getServerAddress(): string | null;
  isInitialized(): boolean;
}

// Use get() instead of getEnforcing() so the module works even if
// the native side isn't linked yet (e.g. pure-JS demo mode).
const NativeSnapbug = TurboModuleRegistry.get<Spec>('SnapbugReactNative');
export default NativeSnapbug;
