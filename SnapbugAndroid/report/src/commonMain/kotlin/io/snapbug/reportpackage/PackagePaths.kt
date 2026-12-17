package io.snapbug.reportpackage

/**
 * Allowlist of paths inside a package. The reader rejects anything not listed here, so no
 * separate checks for `..`, absolute paths or backslashes are needed: such names never match.
 */
object PackagePaths {
    const val MANIFEST = "manifest.json"
    const val THUMBNAIL = "thumb.jpg"
    const val VIDEO = "video.mp4"
    const val AUDIO = "audio.m4a"
    const val TIMELINE = "timeline.json"
    const val DEVICE_CONTEXT = "context/device.json"
    const val STACKTRACE = "context/stacktrace.txt"
    const val EXTRA_PREFS = "extra/prefs.json"
    const val EXTRA_ANALYTICS = "extra/analytics.json"
    const val EXTRA_NETWORK = "extra/network.json"
    const val EXTRA_LOGS = "extra/logs.txt"

    const val MAX_SCREENSHOTS = 64

    /** Annotation voice clips, one per mark. */
    const val MAX_VOICE_CLIPS = 64

    private val FIXED = setOf(
        MANIFEST, THUMBNAIL, VIDEO, AUDIO, TIMELINE, DEVICE_CONTEXT, STACKTRACE,
        EXTRA_PREFS, EXTRA_ANALYTICS, EXTRA_NETWORK, EXTRA_LOGS,
    )

    // No leading zeros: each screenshot has exactly one name, otherwise "0.jpg" and "00.jpg"
    // would be two paths to the same index.
    private val SCREENSHOT = Regex("""screenshots/(0|[1-9][0-9]?)(\.annotated)?\.jpg""")
    private val REPORT_ID = Regex("""[A-Za-z0-9._-]{1,128}""")

    // Same as screenshots: no leading zeros, one name per clip.
    private val VOICE_CLIP = Regex("""voice/(0|[1-9][0-9]?)\.m4a""")

    fun screenshot(index: Int): String {
        require(index in 0 until MAX_SCREENSHOTS) { "screenshot index $index" }
        return "screenshots/$index.jpg"
    }

    fun annotatedScreenshot(index: Int): String {
        require(index in 0 until MAX_SCREENSHOTS) { "screenshot index $index" }
        return "screenshots/$index.annotated.jpg"
    }

    fun screenshotIndex(path: String): Int? =
        SCREENSHOT.matchEntire(path)?.groupValues?.get(1)?.toInt()?.takeIf { it < MAX_SCREENSHOTS }

    fun voiceClip(index: Int): String {
        require(index in 0 until MAX_VOICE_CLIPS) { "voice clip index $index" }
        return "voice/$index.m4a"
    }

    fun voiceClipIndex(path: String): Int? =
        VOICE_CLIP.matchEntire(path)?.groupValues?.get(1)?.toInt()?.takeIf { it < MAX_VOICE_CLIPS }

    fun isAllowed(path: String): Boolean =
        path in FIXED || screenshotIndex(path) != null || voiceClipIndex(path) != null

    /** `reportId` becomes a file and directory name on both sides. */
    fun isValidReportId(id: String): Boolean = REPORT_ID.matches(id) && id != "." && id != ".."
}
