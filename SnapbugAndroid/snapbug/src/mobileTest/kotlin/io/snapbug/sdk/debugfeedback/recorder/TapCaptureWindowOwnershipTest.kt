package io.snapbug.sdk.debugfeedback.recorder

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TapCaptureWindowOwnershipTest {

    @Test
    fun `a window Snapbug did not create is a capture candidate`() {
        val hostWindow = Any()
        val snapbugWindow = Any()
        assertTrue(shouldCaptureWindow(hostWindow, ownedWindows = setOf(snapbugWindow)))
    }

    @Test
    fun `a window Snapbug registered as its own is never a capture candidate`() {
        val snapbugWindow = Any()
        assertFalse(shouldCaptureWindow(snapbugWindow, ownedWindows = setOf(snapbugWindow)))
    }

    @Test
    fun `an empty ownership set excludes nothing`() {
        val anyWindow = Any()
        assertTrue(shouldCaptureWindow(anyWindow, ownedWindows = emptySet()))
    }

    @Test
    fun `ownership is by identity — not by a structurally-equal separate instance`() {
        // Like a real UIWindow, OpaqueWindow doesn't override equals/hashCode: identity only.
        // Two objects with the same field are not the same window.
        class OpaqueWindow(val id: Int)
        val registered = OpaqueWindow(1)
        val lookalike = OpaqueWindow(1)
        assertTrue(shouldCaptureWindow(lookalike, ownedWindows = setOf(registered)))
    }

    @Test
    fun `several owned windows all exclude their own capture`() {
        val menu = Any()
        val annotation = Any()
        val issues = Any()
        val owned = setOf(menu, annotation, issues)
        assertFalse(shouldCaptureWindow(menu, owned))
        assertFalse(shouldCaptureWindow(annotation, owned))
        assertFalse(shouldCaptureWindow(issues, owned))
    }
}
