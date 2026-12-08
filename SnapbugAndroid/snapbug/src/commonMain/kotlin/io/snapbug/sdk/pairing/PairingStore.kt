package io.snapbug.sdk.pairing

import io.snapbug.sdk.SnapbugContext

/**
 * Minimal persistent string slot, surviving process restarts. Backed by the
 * platform's lightweight key-value storage (SharedPreferences / NSUserDefaults
 * / java.util.prefs). Holds a single opaque value under one key.
 */
internal interface PairingStore {
    fun read(): String?

    /** Persists [value]; a `null` value clears the slot. */
    fun write(value: String?)
}

internal expect fun createPairingStore(context: SnapbugContext): PairingStore
