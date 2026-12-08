package io.snapbug.sdk.debugfeedback.recorder

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Сторож против возврата в исходное состояние: на iOS все четыре пути отправки
 * отчёта передавали `timelineSnapshotJson = null`, из-за чего таймлайна на iOS
 * не было вовсе. Приём тот же, что у `OverlayWindowNativeScopeTest`.
 */
class IosTimelineWiringTest {

    @Test
    fun `no iOS send path hardcodes a null timeline snapshot`() {
        val iosMain = findIosMainDir()
        val offenders = iosMain.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains(Regex("""timelineSnapshotJson\s*=\s*null""")) }
            .map { it.relativeTo(iosMain).path }
            .toList()

        assertTrue(offenders.isEmpty(), "timelineSnapshotJson = null still present in: $offenders")
    }

    private fun findIosMainDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "snapbug/src/iosMain/kotlin")
            if (candidate.isDirectory) return candidate
            val local = File(dir, "src/iosMain/kotlin")
            if (local.isDirectory) return local
            dir = dir.parentFile
        }
        fail("iosMain sources not found from ${File("").absolutePath}")
    }
}
