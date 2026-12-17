package io.snapbug.sdk.debugfeedback.recorder

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * App root wrapper that records taps into the bug report timeline.
 *
 * ```kotlin
 * SnapbugTimelineRoot {
 *     AppShellScreen(…)
 * }
 * ```
 *
 * Events are read in the **Initial** pass and NOT consumed, so the wrapper doesn't affect the host:
 * the tap reaches the button as before. The label comes from [TapTargetRegistry], which holds only
 * ids and roles; no on-screen text gets into the report.
 *
 * The wrapper is mounted ALWAYS, whether or not the timeline is on ([TimelineStore.isActive]): the
 * timeline may be configured after the wrapper entered composition, and it shouldn't need a
 * recomposition to start working. The activity gate is downstream in [recordComposeTap]: while the
 * timeline is off, the tap is dropped there at no recomposition cost.
 */
@Composable
public fun SnapbugTimelineRoot(content: @Composable () -> Unit) {
    val rootCoordinates = remember { RootCoordinatesHolder() }
    // While the wrapper is mounted, platform tap interceptors stay silent; otherwise a single tap
    // in a Compose host would be recorded twice.
    DisposableEffect(Unit) {
        TapTargetRegistry.setComposeRootActive(true)
        onDispose { TapTargetRegistry.setComposeRootActive(false) }
    }
    Box(
        modifier = Modifier
            .onGloballyPositioned { rootCoordinates.value = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type != PointerEventType.Press) continue
                        val change = event.changes.firstOrNull() ?: continue
                        val coordinates = rootCoordinates.value
                        // The position is in this node's coordinates, but targets are registered
                        // in window coordinates — convert, or the label misses by the system insets.
                        // try/catch: LayoutCoordinates may detach (isAttached == false) between
                        // reading from the holder and the call. The SDK must not crash the host or
                        // swallow the tap over its own bookkeeping, only degrade to a less precise event.
                        val window = try {
                            coordinates?.localToWindow(change.position) ?: change.position
                        } catch (_: Throwable) {
                            change.position
                        }
                        // Root token for TapTargetRegistry.labelAt — MUST be findRootCoordinates(),
                        // not the coordinates themselves: snapbugTap registers targets with the same
                        // call (see TapTargetRegistry, SnapbugTapModifier), and only that way both
                        // ends get an identical (`===`) token for the same window. If coordinates
                        // aren't delivered yet (first frame) or the call fails, root stays null and
                        // the event is still recorded, just without a label.
                        val root = try {
                            coordinates?.findRootCoordinates()
                        } catch (_: Throwable) {
                            null
                        }
                        recordComposeTap(windowX = window.x, windowY = window.y, root = root)
                    }
                }
            },
    ) {
        content()
    }
}

private class RootCoordinatesHolder {
    var value: LayoutCoordinates? = null
}

/**
 * The handler body, extracted from the composable so a test can check it.
 *
 * @param root Root token of the window/tree where the tap happened (`coordinates.findRootCoordinates()`
 * on the wrapper side). `null` if root coordinates aren't delivered yet (e.g. the very first frame):
 * the event is still recorded with coordinates but no label, since [TapTargetRegistry.labelAt]
 * needs a non-null root.
 */
internal fun recordComposeTap(windowX: Float, windowY: Float, root: Any?) {
    if (!TimelineStore.isActive()) return
    val label = if (root == null) {
        null
    } else {
        try {
            TapTargetRegistry.labelAt(windowX, windowY, root)
        } catch (_: Throwable) {
            null
        }
    }
    TimelineStore.record { ts, screen ->
        TimelineEvent.Tap(
            tsMs = ts,
            screen = screen,
            x = windowX.toInt(),
            y = windowY.toInt(),
            target = label,
        )
    }
}
