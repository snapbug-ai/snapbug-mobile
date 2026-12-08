import { SnapbugPlugin } from '../../SnapbugPlugin';
import { Snapbug } from '../../Snapbug';
import { Protocol } from '../../protocol';

interface CrashReporterConfig {
  catchFatalErrors?: boolean;
}

/**
 * Snapbug crash reporter plugin for React Native.
 *
 * Automatically captures uncaught JS exceptions and sends them
 * to the Snapbug Desktop for inspection.
 *
 * Usage:
 * ```typescript
 * Snapbug.start({
 *   plugins: [
 *     new SnapbugCrashReporter({ catchFatalErrors: true }),
 *   ],
 * });
 * ```
 */
export class SnapbugCrashReporter extends SnapbugPlugin {
  readonly pluginId = Protocol.crashReporterPlugin;
  private readonly catchFatalErrors: boolean;
  private previousHandler: ((error: Error, isFatal?: boolean) => void) | null = null;

  constructor(config: CrashReporterConfig = {}) {
    super();
    this.catchFatalErrors = config.catchFatalErrors ?? false;
  }

  override onConnected(): void {
    if (this.catchFatalErrors) {
      this.setupErrorHandlers();
    }
  }

  private setupErrorHandlers(): void {
    const ErrorUtils = (globalThis as { ErrorUtils?: any }).ErrorUtils;
    if (!ErrorUtils) return;

    this.previousHandler = ErrorUtils.getGlobalHandler();

    ErrorUtils.setGlobalHandler((error: Error, isFatal?: boolean) => {
      SnapbugCrashReporter.reportError(error);
      this.previousHandler?.(error, isFatal);
    });
  }

  /** Reports an error to the Snapbug Desktop. */
  static reportError(error: Error | string, stackTrace?: string): void {
    const errorMessage = typeof error === 'string' ? error : error.message;
    const stack =
      stackTrace ??
      (typeof error === 'string' ? new Error().stack : error.stack) ??
      '';

    const json = JSON.stringify({
      message: errorMessage,
      stackTrace: stack,
      timestamp: Date.now(),
      isFatal: true,
    });

    Snapbug.sendMessage(
      Protocol.crashReporterPlugin,
      Protocol.reportCrash,
      json
    );
  }
}
