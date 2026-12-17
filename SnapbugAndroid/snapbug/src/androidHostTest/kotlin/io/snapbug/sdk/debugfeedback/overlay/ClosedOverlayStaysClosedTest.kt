package io.snapbug.sdk.debugfeedback.overlay

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * A bubble closed by the user must not come back after a screen rotation.
 *
 * The host calls `Snapbug.start()` from `Activity.onCreate`, and rotation recreates the
 * Activity, so a plain `startOverlay()` there would bring a closed bubble back.
 *
 * The behaviour relies on wiring between three places: closing in the service sets a flag,
 * `snapbug-all` starts through the variant that respects the flag, the no-op mirrors the API.
 * The Activity and the service cannot run in a host test, so this is a source-text check:
 * it catches the wiring being taken apart, not runtime behaviour.
 */
class ClosedOverlayStaysClosedTest {

    @Test
    fun `the automatic start in Snapbug start respects the user's close`() {
        val code = code("snapbug-all/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt")
        assertTrue(
            "SnapbugDebugFeedbackSdk.startOverlayUnlessDismissed(activity)" in code,
            "Snapbug.start() обязан поднимать пузырь через startOverlayUnlessDismissed",
        )
        assertTrue(
            "SnapbugDebugFeedbackSdk.startOverlay(activity)" !in code,
            "прямой startOverlay() из start() снова вернёт закрытый пузырь на повороте",
        )
    }

    @Test
    fun `the automatic start runs the overlay service and leaves the bubble to the mode`() {
        // The service is needed even without the bubble: it owns the notification entry and
        // recording. Bubble visibility is decided by the mode, not by shake.
        val code = code("snapbug-all/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt")
        val bubbleBranch = code.substringAfter("OverlayMode.BUBBLE -> {").substringBefore("OverlayMode.FAB")
        assertTrue(
            "SnapbugDebugFeedbackSdk.alwaysShowBubble = config.debugFeedbackBuilder.alwaysShowBubble" in bubbleBranch,
            "Snapbug.start() обязан передать режим пузыря в SDK до старта сервиса",
        )
        assertTrue(
            "canShakeRaiseOverlay" !in bubbleBranch,
            "старт сервиса снова зависит от шейка — без шейка пропадёт уведомление-вход",
        )
        assertTrue(
            bubbleBranch.indexOf("alwaysShowBubble =") < bubbleBranch.indexOf("startOverlayUnlessDismissed"),
            "режим должен быть задан до старта: сервис читает его при первом решении о видимости",
        )
    }

    @Test
    fun `entries without a shake open screens through the entry Activity`() {
        val service = code(
            "snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/overlay/FloatingBubbleService.kt",
        )
        assertTrue(
            "PendingIntent.getActivity(" in service && "SnapbugShortcutActivity.ENTRY_REPORT" in service,
            "кнопка «Скриншот» уведомления должна идти через Activity: сервис, запущенный " +
                "уведомлением, на Android 12+ без разрешения поверх окон экран не откроет",
        )
        val entry = code("snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/SnapbugShortcutActivity.kt")
        assertTrue(
            Regex("""class SnapbugShortcutActivity\s*:\s*Activity\(\),\s*SnapbugOwnUi""").containsMatchIn(entry),
            "трамплин — не экран хоста: без SnapbugOwnUi снимок брал бы его, а не приложение",
        )
        val sdk = code("snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/SnapbugDebugFeedbackSdk.kt")
        val ask = sdk.substringAfter("private fun askOverlayPermissionIfBubbleNeedsIt(").substringBefore("\n    }")
        assertTrue(
            "overlayPermissionNeededAtStart(alwaysShowBubble, shakeCanOpenReport = shake.canRaiseOverlay())" in ask,
            "разрешение поверх окон — только когда пузырь на экране в покое (alwaysShowBubble или без шейка)",
        )
    }

    @Test
    fun `the overlay service starts without the overlay permission`() {
        // With alwaysShowBubble and a denied permission, gating the service on it would keep
        // sending every entry to the permission screen and the report would never open.
        val sdk = code("snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/SnapbugDebugFeedbackSdk.kt")
        val service = sdk.substringAfter("private fun startOverlayService(activity: Activity): Boolean {").substringBefore("\n    }")
        assertTrue("FloatingBubbleService.start(activity)" in service, "сервис оверлея обязан стартовать")
        assertTrue("canDrawOverlays" !in service, "старт сервиса снова зависит от разрешения поверх окон")
        val raise = sdk.substringAfter("internal fun raiseOverlayAndOpenReport(activity: Activity) {").substringBefore("\n    }")
        assertTrue(
            "startOverlayService(activity)" in raise,
            "шейк/ярлык/уведомление не должны спрашивать разрешение — только открыть отчёт",
        )
    }

    @Test
    fun `the notification stop opens the recorder screen itself`() {
        // Android 10+: a service cannot open a screen from the background without "draw over other
        // apps", so a stop routed through the service gets lost. PendingIntent.getActivity on tap
        // is allowed.
        val service = code(
            "snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/overlay/FloatingBubbleService.kt",
        )
        val actions = service.substringAfter("override fun notificationActionIntent(action: String): PendingIntent {")
            .substringBefore("val entry =")
        assertTrue(
            "ACTION_NOTIFICATION_RECORD && isRecording" in actions && "RecorderActivity.stopIntent(this)" in actions,
            "«Стоп» уведомления во время записи обязан открывать RecorderActivity напрямую",
        )
        val stop = service.substringAfter("override fun stopRecording() {").substringBefore("\n    }")
        assertTrue(
            Regex("""if \(!capturing\) onRecordingStopped\(\)""").containsMatchIn(stop),
            "пузырь сбрасывается до подтверждения стопа, только если захвата и не было",
        )
    }

    @Test
    fun `both ways to close the bubble mark it as closed by the user`() {
        val code = code(
            "snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/overlay/BaseBubbleService.kt",
        )
        val marks = Regex("""SnapbugDebugFeedbackSdk\.onOverlayClosedByUser\(\)\s*\n\s*stopSelfService\(\)""")
            .findAll(code).count()
        // "Close" in the bubble menu and "Exit" in the notification. Other stopSelfService() calls
        // are not necessarily user closes, so count "flag + stop" pairs, not all stops.
        assertTrue(marks >= 2, "ожидались отметки закрытия у Close и у Exit, найдено $marks")

        val exitBranch = code.substringAfter("ACTION_NOTIFICATION_EXIT ->").substringBefore("}")
        assertTrue(
            "onOverlayClosedByUser()" in exitBranch,
            "Exit из уведомления закрывает пузырь, но не помечает это",
        )
    }

    @Test
    fun `an explicit startOverlay clears the close`() {
        val code = code(
            "snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/SnapbugDebugFeedbackSdk.kt",
        )
        val body = code.substringAfter("private fun startOverlayService(activity: Activity): Boolean {")
            .substringBefore("\n    }")
        assertTrue(
            "overlayClosedByUser.set(false)" in body,
            "шейк и ярлык идут через startOverlay(); без сброса флага закрытие " +
                "запомнилось бы навсегда и мешало бы следующему автостарту после них",
        )
    }

    @Test
    fun `no-op mirrors startOverlayUnlessDismissed`() {
        val code = code(
            "snapbug-no-op/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/SnapbugDebugFeedbackSdk.kt",
        )
        assertTrue(
            "fun startOverlayUnlessDismissed(activity: Activity): Boolean" in code,
            "snapbug-all-no-op/release-сборка хоста не соберётся без двойника",
        )
    }

    @Test
    fun `a declined recording consent takes the recording bubble down`() {
        // The bubble turns red before the system recording dialog; "Cancel" there must reach the
        // service, or a red bubble keeps timing a recording that never started.
        val activity = code("snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/video/RecorderActivity.kt")
        assertTrue(
            Regex("""FloatingBubbleService\.recordingCancelled\(this\)""").findAll(activity).count() >= 2,
            "отказ в записи экрана и в микрофоне обязаны вернуть пузырь из записи",
        )
        val base = code("snapbug/src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/overlay/BaseBubbleService.kt")
        assertTrue(
            Regex("""ACTION_RECORDING_CANCELLED -> \{\s*if \(isRecording\) onRecordingStopped\(\)""").containsMatchIn(base),
            "сервис обязан сбросить запись по ACTION_RECORDING_CANCELLED",
        )
    }

    /** Source without comments, so the guards don't match tokens in KDoc. */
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
            if (File(dir, "snapbug").isDirectory &&
                File(dir, "snapbug-no-op").isDirectory
            ) {
                return dir
            }
            dir = dir.parentFile
        }
        fail("не нашёл каталог SnapbugAndroid от ${File("").absolutePath}")
    }
}
