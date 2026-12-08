/**
 * Snapbug SDK for React Native — debug inspection tool for mobile apps.
 *
 * Inspect network requests, analytics events, crashes and more
 * in the Snapbug Desktop app.
 */

export { Snapbug } from './Snapbug';
export { SnapbugPlugin } from './SnapbugPlugin';
export { SnapbugNetwork } from './plugins/network/SnapbugNetwork';
export { patchFetch, unpatchFetch } from './plugins/network/fetchInterceptor';
export {
  SnapbugAnalytics,
  AnalyticsBuilder,
  type AnalyticsEvent,
} from './plugins/analytics/SnapbugAnalytics';
export { SnapbugCrashReporter } from './plugins/crashreporter/SnapbugCrashReporter';
export { SnapbugLogs } from './plugins/logs/SnapbugLogs';
