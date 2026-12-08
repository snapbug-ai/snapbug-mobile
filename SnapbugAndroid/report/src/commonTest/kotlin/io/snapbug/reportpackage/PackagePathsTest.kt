package io.snapbug.reportpackage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PackagePathsTest {

    @Test
    fun `whitelisted paths are allowed`() {
        listOf(
            "manifest.json", "thumb.jpg", "video.mp4", "audio.m4a", "timeline.json",
            "context/device.json", "context/stacktrace.txt",
            "extra/prefs.json", "extra/analytics.json", "extra/network.json", "extra/logs.txt",
            "screenshots/0.jpg", "screenshots/63.jpg", "screenshots/7.annotated.jpg",
        ).forEach { assertTrue(PackagePaths.isAllowed(it), it) }
    }

    @Test
    fun `anything outside the whitelist is rejected`() {
        listOf(
            "../manifest.json", "/manifest.json", "screenshots/../video.mp4",
            "screenshots\\0.jpg", "screenshots/64.jpg", "screenshots/01.jpg",
            "screenshots/-1.jpg", "screenshots/0.png", "extra/other.json",
            "Manifest.json", "", "context/", "screenshots/0.annotated.annotated.jpg",
        ).forEach { assertFalse(PackagePaths.isAllowed(it), it) }
    }

    @Test
    fun `screenshot index is parsed from both variants`() {
        assertEquals(5, PackagePaths.screenshotIndex("screenshots/5.jpg"))
        assertEquals(5, PackagePaths.screenshotIndex("screenshots/5.annotated.jpg"))
        assertNull(PackagePaths.screenshotIndex("video.mp4"))
    }

    @Test
    fun `voice clips are allowed by index without leading zeros`() {
        listOf("voice/0.m4a", "voice/9.m4a", "voice/63.m4a").forEach { assertTrue(PackagePaths.isAllowed(it), it) }
        listOf(
            "voice/64.m4a", "voice/01.m4a", "voice/-1.m4a", "voice/0.mp4", "voice/a.m4a",
            "voice/0.m4a/x", "voice/", "voice/../audio.m4a",
        ).forEach { assertFalse(PackagePaths.isAllowed(it), it) }
        assertEquals("voice/7.m4a", PackagePaths.voiceClip(7))
        assertEquals(7, PackagePaths.voiceClipIndex("voice/7.m4a"))
        assertNull(PackagePaths.voiceClipIndex("audio.m4a"))
        assertFailsWith<IllegalArgumentException> { PackagePaths.voiceClip(64) }
    }

    @Test
    fun `report id must be safe as a file name`() {
        assertTrue(PackagePaths.isValidReportId("fb-1727400000000-a1b2c3"))
        assertTrue(PackagePaths.isValidReportId("3f2a9c1e-0000-4000-8000-000000000000"))
        listOf("", ".", "..", "a/b", "a\\b", "a b", "x".repeat(129), "отчёт")
            .forEach { assertFalse(PackagePaths.isValidReportId(it), it) }
    }
}
