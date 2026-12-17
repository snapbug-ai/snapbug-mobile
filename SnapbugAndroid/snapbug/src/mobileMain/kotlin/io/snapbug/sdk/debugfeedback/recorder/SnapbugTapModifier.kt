package io.snapbug.sdk.debugfeedback.recorder

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag

/**
 * Marks an element as a tap target for the bug report timeline.
 *
 * ```kotlin
 * Button(onClick = ::save, modifier = Modifier.snapbugTap("booking_save", role = "Button"))
 * ```
 *
 * [id] is a stable identifier of the place, NOT on-screen text: the label goes into the report,
 * and screens can show customer names and phone numbers. A [testTag] is also set, so UI tests see
 * the same identifier.
 *
 * The modifier doesn't intercept touches or change the element's behavior; it only reports its
 * rect and the root of its tree (`findRootCoordinates()`, see [TapTargetRegistry]) to the
 * registry. `SnapbugTimelineRoot` catches the tap.
 *
 * **Known limitation: stale coordinates under draw-only animation.** Coordinates update in
 * [onGloballyPositioned], which only fires on placement passes. If an element moves ONLY via
 * `Modifier.graphicsLayer`/`Modifier.offset { }` driven by an `Animatable` outside layout (press
 * feedback, parallax, custom transitions), no callback comes and the registry keeps the
 * pre-animation rect for the whole animation. A tap during it may get the label of the wrong
 * target. Tap coordinates in the timeline are always correct; only the label can be wrong, and
 * only during such an animation. Not fixed on purpose: the only reliable fix is hit-testing
 * against the current transform matrix every frame, which outweighs the cost of the defect.
 */
@Composable
public fun Modifier.snapbugTap(id: String, role: String? = null): Modifier {
    val key = remember { TapTargetRegistry.nextKey() }
    DisposableEffect(key) {
        onDispose { TapTargetRegistry.remove(key) }
    }
    return this
        .testTag(id)
        .onGloballyPositioned { coordinates ->
            TapTargetRegistry.update(
                key = key,
                id = id,
                role = role,
                bounds = coordinates.boundsInWindow(),
                root = coordinates.findRootCoordinates(),
            )
        }
}
