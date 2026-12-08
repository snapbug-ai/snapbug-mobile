package io.snapbug.sdk.debugfeedback.video

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Screen recording mixes in the microphone, and RECORD_AUDIO is a while-in-use permission:
 * from Android 14 the platform mutes mic capture held by a foreground service that is not
 * typed `microphone`. Recording only ever happens while the recorded app is in the
 * foreground and we are not — so a missing type means every report ships a silent video,
 * with nothing for the inspector to transcribe.
 *
 * Guarding the manifest here because the failure is invisible on older devices (this
 * repo's test phone runs Android 10) and produces no crash or log on new ones.
 */
class RecordingManifestContractTest {

    private val manifest: String by lazy { moduleFile("src/androidMain/AndroidManifest.xml").readText() }

    @Test
    fun recordingService_declaresMicrophoneForegroundServiceType() {
        val serviceBlock = manifest
            .substringAfter("io.snapbug.sdk.debugfeedback.video.RecordingForegroundService")
            .substringBefore("/>")
        assertTrue(
            "mediaProjection|microphone" in serviceBlock,
            "RecordingForegroundService must run as mediaProjection|microphone, was:\n$serviceBlock",
        )
    }

    @Test
    fun manifest_declaresForegroundServiceMicrophonePermission() {
        assertTrue(
            "android.permission.FOREGROUND_SERVICE_MICROPHONE" in manifest,
            "FOREGROUND_SERVICE_MICROPHONE is required to start a `microphone` foreground service",
        )
    }

    private fun moduleFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir").orEmpty()).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate
            val nested = File(dir, "snapbug/$relative")
            if (nested.isFile) return nested
            dir = dir.parentFile
        }
        error("Could not locate $relative from ${System.getProperty("user.dir")}")
    }
}
