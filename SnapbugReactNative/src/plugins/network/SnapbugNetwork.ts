import { SnapbugPlugin } from '../../SnapbugPlugin';
import { Snapbug } from '../../Snapbug';
import { Protocol } from '../../protocol';

/**
 * Snapbug network plugin for React Native.
 *
 * Provides methods to log HTTP requests and responses to the Snapbug Desktop.
 * Use {@link patchFetch} for automatic fetch integration,
 * or call {@link logRequest} / {@link logResponse} manually.
 */
export class SnapbugNetwork extends SnapbugPlugin {
  readonly pluginId = Protocol.networkPlugin;
  private callCounter = 0;

  /** Generates a unique call ID for correlating requests with responses. */
  generateCallId(): string {
    this.callCounter++;
    return `rn_${Date.now()}_${this.callCounter}`;
  }

  /** Logs an HTTP request to the Snapbug Desktop. */
  logRequest(params: {
    callId: string;
    url: string;
    method: string;
    headers?: Record<string, string>;
    body?: string;
    size?: number;
  }): void {
    const json = JSON.stringify({
      snapbugCallId: params.callId,
      snapbugNetworkType: 'HTTP',
      isMocked: false,
      url: params.url,
      method: params.method,
      startTime: Date.now(),
      requestBody: params.body ?? null,
      requestHeaders: params.headers ?? {},
      ...(params.size != null && { requestSize: params.size }),
    });

    Snapbug.sendMessage(
      Protocol.networkPlugin,
      Protocol.logNetworkCallRequest,
      json
    );
  }

  /** Logs an HTTP response to the Snapbug Desktop. */
  logResponse(params: {
    callId: string;
    durationMs: number;
    statusCode?: number;
    contentType?: string;
    body?: string;
    size?: number;
    headers?: Record<string, string>;
    error?: string;
    isImage?: boolean;
  }): void {
    const json = JSON.stringify({
      snapbugCallId: params.callId,
      durationMs: params.durationMs,
      snapbugNetworkType: 'HTTP',
      isMocked: false,
      responseHttpCode: params.statusCode ?? null,
      responseContentType: params.contentType ?? null,
      responseBody: params.body ?? null,
      ...(params.size != null && { responseSize: params.size }),
      responseHeaders: params.headers ?? {},
      ...(params.error != null && { responseError: params.error }),
      isImage: params.isImage ?? false,
    });

    Snapbug.sendMessage(
      Protocol.networkPlugin,
      Protocol.logNetworkCallResponse,
      json
    );
  }
}
