import { SnapbugPlugin } from '../../SnapbugPlugin';
import { Snapbug } from '../../Snapbug';
import { Protocol } from '../../protocol';

/**
 * Snapbug analytics plugin for React Native.
 *
 * Logs analytics events to the Snapbug Desktop for inspection.
 *
 * Usage:
 * ```typescript
 * Snapbug.analytics('firebase').logEvents([
 *   { eventName: 'purchase', properties: { amount: '9.99' } },
 * ]);
 * ```
 */
export class SnapbugAnalytics extends SnapbugPlugin {
  readonly pluginId = Protocol.analyticsPlugin;
}

export interface AnalyticsEvent {
  eventName: string;
  properties?: Record<string, string>;
}

let analyticsCounter = 0;

/**
 * Mirrors SnapbugNetwork.generateCallId's shape, and the native SDK's use of a
 * per-item id: the Desktop stores analytics keyed by this id with REPLACE-on-conflict,
 * so items that share an id overwrite each other instead of accumulating.
 */
function newAnalyticsId(): string {
  analyticsCounter++;
  return `rn_${Date.now()}_${analyticsCounter}`;
}

/** Builder for sending analytics events to a specific analytics table. */
export class AnalyticsBuilder {
  constructor(private readonly analyticsTableId: string) {}

  /** Logs analytics events to the Snapbug Desktop. */
  logEvents(events: AnalyticsEvent[]): void {
    // `id` and `createdAt` belong to the send, not to the event object — logging the
    // same event twice is two items. Omitting them used to let the Desktop's defaults
    // ("" / 0) apply, which collapsed every event an RN app ever sent into a single
    // row dated 1970.
    const items = events.map((event) => ({
      id: newAnalyticsId(),
      analyticsTableId: this.analyticsTableId,
      createdAt: Date.now(),
      eventName: event.eventName,
      properties: Object.entries(event.properties ?? {}).map(
        ([name, value]) => ({ name, value })
      ),
    }));

    Snapbug.sendMessage(
      Protocol.analyticsPlugin,
      Protocol.analyticsAddItems,
      JSON.stringify(items)
    );
  }
}
