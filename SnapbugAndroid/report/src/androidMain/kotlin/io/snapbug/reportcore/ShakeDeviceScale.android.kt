package io.snapbug.reportcore

import android.content.res.Resources

/** Tablet — the standard Android boundary: smallest width from 600dp. */
@InternalSnapbugApi
actual fun deviceShakeThresholdScale(): Double {
    // Safe-calls are not redundant: in host tests the android.jar stub returns null.
    val smallestWidthDp = Resources.getSystem()?.configuration?.smallestScreenWidthDp ?: 0
    return if (smallestWidthDp >= 600) TABLET_SHAKE_THRESHOLD_SCALE else 1.0
}
