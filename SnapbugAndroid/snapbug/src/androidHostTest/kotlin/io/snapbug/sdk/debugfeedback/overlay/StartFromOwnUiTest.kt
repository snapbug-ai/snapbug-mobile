package io.snapbug.sdk.debugfeedback.overlay

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

class StartFromOwnUiTest {

    @Test
    fun `Snapbug start returns early on the SDK's own screens`() {
        val start = code("snapbug-all/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt")
            .substringAfter("fun Snapbug.Companion.start(")
        val guard = start.indexOf("if (activity is SnapbugOwnUi && Snapbug.instance != null) return")
        assertTrue(guard >= 0, "start() обязан пропускать экраны SDK, когда SDK уже запущен")
        assertTrue(
            guard < start.indexOf("SnapbugDebugFeedbackSdk.init(activity"),
            "проверка должна стоять до init и старта оверлея",
        )
    }

    @Test
    fun `the automatic overlay start skips the SDK's own screens`() {
        val sdk = code("snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/SnapbugDebugFeedbackSdk.kt")
            .substringAfter("fun startOverlayUnlessDismissed(activity: Activity): Boolean {")
            .substringBefore("\n    }")
        assertTrue("if (activity is SnapbugOwnUi) return false" in sdk, "автостарт с экрана SDK — не запуск")
    }

    @Test
    fun `a repeated service start does not drop the recording state`() {
        val service = code(
            "snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/overlay/FloatingBubbleService.kt",
        )
        assertTrue(
            "onServiceStartAction" !in service,
            "ACTION_START снова сбрасывает запись: пока идёт согласие, рекордера ещё нет, и пузырь пропадёт",
        )
    }

    @Test
    fun `leaving the consent without an answer returns the bubble to rest`() {
        val recorder = code("snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/video/RecorderActivity.kt")
            .substringAfter("override fun onDestroy()")
            .substringBefore("activityScope.cancel()")
        assertTrue(
            "isFinishing && startScreen && !finishedAfterStart && state == VideoState.Requesting" in recorder &&
                "FloatingBubbleService.recordingCancelled(this)" in recorder,
            "без сброса в onServiceStartAction незавершённое согласие обязано отменить запись само",
        )
    }

    private fun code(relative: String): String {
        val file = File(findRepoDir(), relative)
        if (!file.isFile) fail("нет файла: ${file.path}")
        return file.readText()
            .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
            .lineSequence()
            .joinToString("\n") { it.substringBefore("//") }
    }

    private fun findRepoDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "snapbug").isDirectory && File(dir, "snapbug-no-op").isDirectory) return dir
            dir = dir.parentFile
        }
        fail("не нашёл каталог SnapbugAndroid от ${File("").absolutePath}")
    }
}
