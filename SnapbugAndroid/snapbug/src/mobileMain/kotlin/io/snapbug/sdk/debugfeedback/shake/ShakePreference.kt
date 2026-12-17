package io.snapbug.sdk.debugfeedback.shake

/**
 * Device-local persistence of the user's "shake opens Snapbug" toggle. Independent of the host
 * config: the host sets the ceiling (`DebugFeedbackConfig.shakeToOpen`), this is the device user's
 * choice.
 *
 * Default when nothing is stored is `true`: the feature should work out of the box.
 */
internal interface ShakePreference {
    fun isEnabled(): Boolean
    fun setEnabled(value: Boolean)
}

internal expect fun createShakePreference(): ShakePreference

/** Test seam: runs [ShakeController] without platform storage. */
internal class InMemoryShakePreference(initial: Boolean = true) : ShakePreference {
    private var value = initial
    override fun isEnabled(): Boolean = value
    override fun setEnabled(value: Boolean) {
        this.value = value
    }
}

internal const val SHAKE_PREFERENCE_KEY = "shake_to_open_enabled"
