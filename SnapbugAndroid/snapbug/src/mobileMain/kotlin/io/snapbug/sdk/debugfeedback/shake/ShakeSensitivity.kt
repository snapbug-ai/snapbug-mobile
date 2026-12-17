package io.snapbug.sdk.debugfeedback.shake

/**
 * How hard the device must be shaken for Snapbug to raise the overlay.
 *
 * [LOW] is the most demanding: shake noticeably harder and longer.
 * [HIGH] is the most responsive, but catches everyday bumps more often.
 *
 * The threshold is in g of linear (gravity-free) acceleration; [requiredPeaks] is how many separate
 * peaks must fit in the [io.snapbug.reportcore.ShakeAlgorithm.WINDOW_MS] window.
 */
enum class ShakeSensitivity(
    internal val thresholdG: Double,
    internal val requiredPeaks: Int,
) {
    LOW(thresholdG = 2.9, requiredPeaks = 4),
    MEDIUM(thresholdG = 2.2, requiredPeaks = 3),
    HIGH(thresholdG = 1.6, requiredPeaks = 2),
}
