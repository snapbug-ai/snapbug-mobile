/** Protocol constants matching Protocol.kt in the KMP SDK. */
export const Protocol = {
  networkPlugin: 'network',
  analyticsPlugin: 'Analytics',
  crashReporterPlugin: 'CrashReporter',
  logsPlugin: 'logs',

  // Network methods (FromDevice)
  logNetworkCallRequest: 'logNetworkCallRequest',
  logNetworkCallResponse: 'logNetworkCallResponse',

  // Analytics methods (FromDevice)
  analyticsAddItems: 'AddItems',

  // CrashReporter methods (FromDevice)
  reportCrash: 'reportCrash',

  // Logs methods (FromDevice)
  logsLogEntry: 'logEntry',
} as const;
