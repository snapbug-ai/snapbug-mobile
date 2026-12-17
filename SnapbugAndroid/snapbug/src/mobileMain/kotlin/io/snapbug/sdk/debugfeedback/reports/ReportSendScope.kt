package io.snapbug.sdk.debugfeedback.reports

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Scope for the report sheet's "Send": sending outlives the screen it started from. The sheet can be
 * closed from outside mid-build (iOS `updateConfig(enabled = false)` → `hide()` → `dispose()`;
 * on Android `CLEAR_TASK` of a new capture destroys the previous sheet), and a screen scope would
 * cancel the package build, losing a report the user already sent along with its temp files.
 * Nobody cancels this scope; each send finishes on its own (build, result, closing the screen if
 * it's still alive).
 */
internal val reportSendScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
