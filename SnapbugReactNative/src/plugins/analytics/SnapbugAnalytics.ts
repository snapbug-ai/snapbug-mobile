import { SnapbugPlugin } from '../../SnapbugPlugin';
import { Snapbug } from '../../Snapbug';
import { Protocol } from '../../protocol';

/**
 * Snapbug analytics plugin for React Native.
 *
 * Logs analytics events to the Snapbug inspector.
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
 * Per-item id, like the native SDK's: the inspector stores analytics keyed by this id
 * with REPLACE-on-conflict, so items that share an id overwrite each other.
 */
function newAnalyticsId(): string {
  analyticsCounter++;
  return `rn_${Date.now()}_${analyticsCounter}`;
}

/** Builder for sending analytics events to a specific analytics table. */
export class AnalyticsBuilder {
  constructor(private readonly analyticsTableId: string) {}

  /** Logs analytics events to the Snapbug inspector. */
  logEvents(events: AnalyticsEvent[]): void {
    // `id` and `createdAt` belong to the send, not to the event object — logging the
    // same event twice is two items. Without them the inspector's defaults ("" / 0)
    // would collapse every event into a single row dated 1970.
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
