package io.snapbug.recorder.capture

/**
 * Decides when an inbox may hand the next capture to the app: only into an empty slot
 * while Home is showing, so a new recording never replaces an open editor.
 */
class HandoffGate {
    // True at start: nothing is open before the first screen composes.
    private var homeVisible = true

    /** Home is on screen. Returns true if the inbox should try to import now. */
    fun homeShown(slotEmpty: Boolean): Boolean {
        // A capture still waiting in the slot is about to replace Home; Home is not idle.
        if (!slotEmpty) return false
        homeVisible = true
        return true
    }

    /** A capture screen (or any non-Home screen) opened. */
    fun homeHidden() {
        homeVisible = false
    }

    fun mayImport(slotEmpty: Boolean): Boolean = slotEmpty && homeVisible

    /** A capture went into the slot; the next one waits until Home shows again. */
    fun published() {
        homeVisible = false
    }
}
