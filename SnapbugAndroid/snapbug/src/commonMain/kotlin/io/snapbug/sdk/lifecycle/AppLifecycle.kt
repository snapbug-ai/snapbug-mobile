package io.snapbug.sdk.lifecycle

import io.snapbug.sdk.SnapbugContext

/**
 * Subscribes to host-app foreground/background transitions.
 *
 * The SDK parks its reconnect loop while the app is backgrounded (the OS may
 * freeze the process at any moment, and a backgrounded app retrying a relay
 * room only wastes the room's single mobile slot) and kicks a reconnect when
 * the app returns to the foreground.
 *
 * Platforms without a meaningful background notion (wasm) implement this as a no-op.
 */
internal expect fun observeAppLifecycle(
    context: SnapbugContext,
    onForeground: () -> Unit,
    onBackground: () -> Unit,
)
