package io.snapbug.reportcore

/**
 * Device-dependent multiplier for the shake threshold: [TABLET_SHAKE_THRESHOLD_SCALE] on a
 * tablet, `1.0` otherwise.
 *
 * Shared between `debug-feedback` and `snapbug-lite` (both drive a [ShakeAlgorithm]) so the
 * tablet calibration lives in exactly one place. Originally `debug-feedback`-only (commit
 * adaac272e): thresholds are calibrated for a phone shaken one-handed — a tablet held with
 * two hands is heavier, and an energetic shake on an iPad Pro 13 (measured 07.10.2026) peaked
 * at ~2.26 g total acceleration (~1.3–2 g linear), below the MEDIUM sensitivity's three peaks
 * at 2.2 g. Without this scale, shake never fired on tablets at all.
 */
@InternalSnapbugApi
expect fun deviceShakeThresholdScale(): Double

@InternalSnapbugApi
const val TABLET_SHAKE_THRESHOLD_SCALE = 0.6
