import { Snapbug } from '../../Snapbug';
import { SnapbugNetwork } from './SnapbugNetwork';

/**
 * Patches the global `fetch` to automatically log all HTTP requests
 * and responses to the Snapbug Desktop.
 *
 * Usage:
 * ```typescript
 * import { patchFetch } from 'snapbug-react-native';
 * patchFetch();
 * ```
 *
 * Call {@link unpatchFetch} to restore the original fetch.
 */

let originalFetch: typeof globalThis.fetch | null = null;

export function patchFetch(): void {
  if (originalFetch) return; // Already patched
  originalFetch = globalThis.fetch;

  globalThis.fetch = async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
    const plugin = Snapbug.getPlugin(SnapbugNetwork);
    if (!plugin || !originalFetch) {
      return originalFetch!(input, init);
    }

    const callId = plugin.generateCallId();
    const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
    const method = init?.method ?? 'GET';
    const startTime = Date.now();

    // Extract headers
    const headers: Record<string, string> = {};
    if (init?.headers) {
      if (init.headers instanceof Headers) {
        init.headers.forEach((value: string, key: string) => {
          headers[key] = value;
        });
      } else if (Array.isArray(init.headers)) {
        for (const [key, value] of init.headers) {
          headers[key] = value;
        }
      } else {
        Object.assign(headers, init.headers);
      }
    }

    // Log request
    const bodyStr = typeof init?.body === 'string' ? init.body : undefined;
    plugin.logRequest({
      callId,
      url,
      method,
      headers,
      body: bodyStr,
      size: bodyStr?.length,
    });

    try {
      const response = await originalFetch(input, init);
      const durationMs = Date.now() - startTime;

      // Clone response to read body without consuming it
      const cloned = response.clone();
      let responseBody: string | undefined;
      try {
        responseBody = await cloned.text();
      } catch {
        // Body might not be readable
      }

      // Extract response headers
      const responseHeaders: Record<string, string> = {};
      // Annotated explicitly: React Native declares its own global Headers, whose
      // forEach callback is untyped, so inference would land on implicit any.
      response.headers.forEach((value: string, key: string) => {
        responseHeaders[key] = value;
      });

      const contentType = response.headers.get('content-type') ?? undefined;

      plugin.logResponse({
        callId,
        durationMs,
        statusCode: response.status,
        contentType,
        body: responseBody,
        size: responseBody?.length,
        headers: responseHeaders,
        isImage: contentType?.startsWith('image/') ?? false,
      });

      return response;
    } catch (error: any) {
      const durationMs = Date.now() - startTime;

      plugin.logResponse({
        callId,
        durationMs,
        error: error?.message ?? String(error),
      });

      throw error;
    }
  };
}

/** Restores the original fetch function. */
export function unpatchFetch(): void {
  if (originalFetch) {
    globalThis.fetch = originalFetch;
    originalFetch = null;
  }
}
