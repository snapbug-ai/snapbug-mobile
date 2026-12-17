package io.snapbug.sdk.debugfeedback.recorder

import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Android and iOS must write the same event name for "in the foreground"
 * and "in the background", otherwise the inspector gets two vocabularies and filtering by `onResume`
 * misses iOS reports (see [LifecycleEventNames]).
 *
 * A test that merely compares [LifecycleEventNames.FOREGROUND] to the literal
 * `"onResume"` pins nothing: it fails only if the constant and the test
 * are edited in the same commit, i.e. never in practice. Instead, this
 * reads the source text of BOTH platform emission points
 * ([TimelineRecorder] on Android, [IosLifecycleTimeline] on iOS) and checks
 * that each passes a `LifecycleEventNames.*` symbol to `record(...)`, not
 * its own literal. This catches exactly the regression that matters: if
 * someone on either platform brings back a string literal
 * (`"onResume"`/`"onPause"`) instead of the shared constant, the two platforms drift apart
 * in vocabulary and this test fails. It lives in `androidHostTest`, not in
 * `commonTest`, for the same reason as `TapLabelPrivacyTest` /
 * `NoOpTimelineParityTest`: `java.io.File` is not available to Kotlin/Native
 * test targets.
 */
class LifecycleEventNamingTest {

    @Test
    fun `foreground and background constants are distinct`() {
        assertNotEquals(LifecycleEventNames.FOREGROUND, LifecycleEventNames.BACKGROUND)
    }

    @Test
    fun `Android and iOS emit lifecycle transitions through the same shared constants`() {
        val src = findSrcDir()
        val androidSource = File(
            src,
            "androidMain/kotlin/io/snapbug/sdk/debugfeedback/recorder/TimelineRecorder.kt",
        ).readText()
        val iosSource = File(
            src,
            "iosMain/kotlin/io/snapbug/sdk/debugfeedback/recorder/IosLifecycleTimeline.kt",
        ).readText()

        assertLineReferencesConstant(
            source = androidSource,
            file = "TimelineRecorder.kt",
            marker = "onActivityResumed",
            expectedConstant = "LifecycleEventNames.FOREGROUND",
        )
        assertLineReferencesConstant(
            source = androidSource,
            file = "TimelineRecorder.kt",
            marker = "onActivityPaused",
            expectedConstant = "LifecycleEventNames.BACKGROUND",
        )
        assertLineReferencesConstant(
            source = iosSource,
            file = "IosLifecycleTimeline.kt",
            marker = "fun recordForeground",
            expectedConstant = "LifecycleEventNames.FOREGROUND",
        )
        assertLineReferencesConstant(
            source = iosSource,
            file = "IosLifecycleTimeline.kt",
            marker = "fun recordBackground",
            expectedConstant = "LifecycleEventNames.BACKGROUND",
        )
    }

    /**
     * Finds the line where [marker] occurs (a function/override declaration)
     * and requires the same line to contain [expectedConstant]. Both emission
     * points in this code tree are single-line (`= record(a, ...)` on
     * Android, `= record(LifecycleEventNames...)` on iOS), so "the same
     * line" is not a fragile assumption but a fact of the current formatting; if it
     * ever changes, the test fails with a clear message instead of silently
     * passing vacuously.
     */
    private fun assertLineReferencesConstant(
        source: String,
        file: String,
        marker: String,
        expectedConstant: String,
    ) {
        val line = source.lineSequence().firstOrNull { it.contains(marker) }
            ?: fail("Could not find '$marker' in $file — source layout changed, update this test.")
        assertTrue(
            line.contains(expectedConstant),
            "$file: expected the line containing '$marker' to reference $expectedConstant, but got:\n$line",
        )
    }

    private fun findSrcDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "snapbug/src")
            if (candidate.isDirectory) return candidate
            val local = File(dir, "src/androidMain")
            if (local.isDirectory) return File(dir, "src")
            dir = dir.parentFile
        }
        fail("snapbug/src not found from ${File("").absolutePath}")
    }
}
