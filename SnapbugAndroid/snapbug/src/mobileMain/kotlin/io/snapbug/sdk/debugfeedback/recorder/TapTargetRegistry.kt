package io.snapbug.sdk.debugfeedback.recorder

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Rects of clickable targets registered by [snapbugTap].
 *
 * There's no way to hit-test the Compose semantics tree at runtime: `SemanticsOwner` is reachable
 * only through the internal `Owner`, and reflection is off the table. So a target registers itself
 * and the root wrapper looks it up here by coordinates.
 *
 * The label is built ONLY from the id and role; there's no on-screen text here, the registering
 * side never passes it.
 *
 * **Coordinate scope ([root]).** `boundsInWindow()` is relative to the hosting window, not the
 * whole app. `Dialog`, `Popup` and any second `AndroidComposeView` are SEPARATE windows with their
 * own origin. The registry is process-wide, so without a root tag a target in a popup is
 * indistinguishable by coordinates from one on the main screen: while a non-modal `Popup`
 * (dropdown/menu/tooltip) is open, a tap in the MAIN window at matching coordinates would get the
 * popup's label. So each target stores a root token by identity (`===`). A composition local won't
 * do: `Dialog`/`Popup` inherit CompositionLocals from the parent, but not the root layout identity.
 * [labelAt] matches only targets with the same token as the tap; `SnapbugTimelineRoot` passes
 * `findRootCoordinates()` of its own tree.
 */
internal object TapTargetRegistry : SynchronizedObject() {

    private class Target(val id: String, val role: String?, val bounds: Rect, val root: Any)

    private val targets = mutableMapOf<Long, Target>()
    private var keySeq = 0L
    private var composeRootActive = false

    fun nextKey(): Long = synchronized(this) { ++keySeq }

    /**
     * Whether the host has the `SnapbugTimelineRoot` wrapper. Platform interceptors (the UIKit
     * gesture on iOS) stay silent while it's set, otherwise one tap would be recorded twice.
     */
    fun setComposeRootActive(active: Boolean) {
        synchronized(this) { composeRootActive = active }
    }

    fun isComposeRootActive(): Boolean = synchronized(this) { composeRootActive }

    /**
     * @param root Identity of the window/tree that owns [bounds]; `snapbugTap` passes
     * `coordinates.findRootCoordinates()`. Only compared via `===` in [labelAt].
     */
    fun update(key: Long, id: String, role: String?, bounds: Rect, root: Any) {
        synchronized(this) { targets[key] = Target(id = id, role = role, bounds = bounds, root = root) }
    }

    fun remove(key: Long) {
        synchronized(this) { targets.remove(key) }
    }

    fun clear() {
        synchronized(this) {
            targets.clear()
            keySeq = 0L
            composeRootActive = false
        }
    }

    /**
     * Label of the smallest target covering the point: the smaller one is nested in the larger, so
     * it's what the user aimed at. `null` if there are no targets.
     *
     * @param root Identity of the window/tree where the tap happened. Targets with a DIFFERENT root
     * token (another window: dialog, popup) are ignored even if their coordinates match.
     */
    fun labelAt(x: Float, y: Float, root: Any): String? {
        val hit = synchronized(this) {
            targets.values
                .filter { it.root === root && it.bounds.contains(Offset(x, y)) }
                .minByOrNull { it.bounds.width * it.bounds.height }
        } ?: return null
        return hit.id.takeIf { it.isNotBlank() } ?: hit.role?.takeIf { it.isNotBlank() }
    }
}
