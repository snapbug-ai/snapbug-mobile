package io.snapbug.sdk.lifecycle

import io.snapbug.sdk.SnapbugContext

// A browser tab has no equivalent of the mobile freeze/background lifecycle
// that motivates this hook, so the wasm SDK keeps its plain retry behaviour.
internal actual fun observeAppLifecycle(
    context: SnapbugContext,
    onForeground: () -> Unit,
    onBackground: () -> Unit,
) = Unit
