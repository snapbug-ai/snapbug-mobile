import { Platform } from 'react-native';
import { Snapbug } from '../../Snapbug';
import { SnapbugPlugin } from '../../SnapbugPlugin';
import { Protocol } from '../../protocol';

type ConsoleMethod = 'log' | 'info' | 'warn' | 'error' | 'debug';

const LEVELS: Record<ConsoleMethod, string> = {
  log: 'I',
  info: 'I',
  debug: 'D',
  warn: 'W',
  error: 'E',
};

/**
 * Streams `console.*` output to the Snapbug inspector as `logs/logEntry`.
 *
 * Hooked on **iOS only**: there `console.log` ends up in os_log (unified
 * logging), which the native stdout/stderr capture cannot see. On Android
 * console output already lands in logcat (tag `ReactNativeJS`) and is
 * captured by the native `SnapbugLogs` plugin — hooking there too would
 * duplicate every line.
 */
export class SnapbugLogs extends SnapbugPlugin {
  readonly pluginId = Protocol.logsPlugin;

  private static hooked = false;

  constructor() {
    super();
    SnapbugLogs.hookConsole();
  }

  /** Wraps console.log/info/warn/error/debug. Idempotent, iOS only. */
  static hookConsole(): void {
    if (this.hooked || Platform.OS !== 'ios') return;
    this.hooked = true;

    (Object.keys(LEVELS) as ConsoleMethod[]).forEach((method) => {
      const original = console[method].bind(console);
      console[method] = (...args: unknown[]) => {
        const message = args.map(SnapbugLogs.stringify).join(' ');
        // Own SDK diagnostics would echo forever through this hook.
        if (!message.includes('SnapbugLogger') && !message.includes('[Snapbug]')) {
          SnapbugLogs.forward(message, LEVELS[method]);
        }
        original(...args);
      };
    });
  }

  /** Sends one log line to the inspector (queued while offline). */
  static forward(message: string, level: string = 'I'): void {
    Snapbug.sendMessage(
      Protocol.logsPlugin,
      Protocol.logsLogEntry,
      JSON.stringify({
        level,
        tag: 'console',
        message,
        timestamp: Date.now(),
        pid: 0,
      })
    );
  }

  private static stringify(value: unknown): string {
    if (typeof value === 'string') return value;
    if (value instanceof Error) return value.stack ?? String(value);
    try {
      return JSON.stringify(value) ?? String(value);
    } catch {
      return String(value);
    }
  }
}
