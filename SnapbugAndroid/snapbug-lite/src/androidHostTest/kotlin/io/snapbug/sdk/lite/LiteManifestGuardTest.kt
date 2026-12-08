package io.snapbug.sdk.lite

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * `snapbug-lite` is a release-build SDK: screenshot + annotation + text → HTTPS upload,
 * nothing else. It must ask for INTERNET only — no microphone, camera, system-overlay,
 * APK-install, foreground-service or notification permission, and it must never pull in
 * the full `debug-feedback` module (which drags in all of those). This guards both ends
 * so a future dependency or manifest edit cannot silently widen the permission footprint.
 *
 * Pattern of `debug-feedback`'s `RecordingManifestContractTest` — a plain source-text
 * check, since Robolectric is not available in this host-test source set.
 */
class LiteManifestGuardTest {

    private val manifest: String by lazy { moduleFile("src/androidMain/AndroidManifest.xml").readText() }
    private val buildGradle: String by lazy { moduleFile("build.gradle.kts").readText() }

    @Test
    fun manifest_declaresInternetPermission() {
        assertTrue(
            "android.permission.INTERNET" in manifest,
            "snapbug-lite must declare INTERNET — it is the only permission a release build needs",
        )
    }

    @Test
    fun manifest_declaresNoneOfTheDisallowedPermissions() {
        val disallowed = listOf(
            "android.permission.RECORD_AUDIO",
            "android.permission.CAMERA",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.POST_NOTIFICATIONS",
        )
        val found = disallowed.filter { it in manifest }
        assertTrue(
            found.isEmpty(),
            "snapbug-lite's manifest must not declare: $found — these belong to the full debug-feedback module",
        )
    }

    @Test
    fun manifest_reportActivityHandlesConfigChangesItself() {
        // Without this, rotating the device destroys/recreates LiteReportActivity and loses
        // every annotation drawn so far (AnnotationScreen, in :annotation, keeps them in a plain
        // `remember`, not `rememberSaveable` — that module is shared and out of scope to change).
        val match = Regex("""android:configChanges\s*=\s*"([^"]*)"""").find(manifest)
        assertTrue(match != null, "LiteReportActivity must declare android:configChanges")
        val value = match.groupValues[1]
        assertTrue("orientation" in value, "configChanges must include orientation, got: $value")
        assertTrue("screenSize" in value, "configChanges must include screenSize, got: $value")
    }

    @Test
    fun buildGradle_doesNotDependOnTheFullDebugFeedbackModule() {
        // The closing quote matters: ":snapbug-no-op" is a different, allowed string.
        assertFalse(
            "\":snapbug\"" in buildGradle,
            "snapbug-lite must not depend on project(\":snapbug\") — only its -no-op twin",
        )
    }

    private fun moduleFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir").orEmpty()).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate
            val nested = File(dir, "snapbug-lite/$relative")
            if (nested.isFile) return nested
            dir = dir.parentFile
        }
        fail("Could not locate $relative from ${System.getProperty("user.dir")}")
    }
}
