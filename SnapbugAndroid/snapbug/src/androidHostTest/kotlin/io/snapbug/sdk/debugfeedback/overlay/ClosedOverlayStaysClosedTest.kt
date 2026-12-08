package io.snapbug.sdk.debugfeedback.overlay

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Закрытый пользователем пузырь не должен возвращаться от поворота экрана.
 *
 * Хост зовёт `Snapbug.start()` из `Activity.onCreate`, поворот пересоздаёт Activity,
 * и раньше каждый такой вызов поднимал пузырь заново через `startOverlay()`. Пузырь,
 * закрытый через «Close», возвращался от одного поворота телефона — и это выглядело
 * как сработавший шейк.
 *
 * Поведение держится на проводке между тремя местами: закрытие в сервисе ставит флаг,
 * `snapbug-all` стартует через вариант, который флаг уважает, no-op повторяет API.
 * Поднять `Activity` и сервис в host-тесте нечем (Robolectric в модуле нет), поэтому
 * это проверка исходного текста, как `ConfigNoOpParityTest`: она ловит, что проводку
 * разобрали, но не проверяет рантайм. Рантайм проверен на устройстве (SM-G973F).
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
        // SNA-271: сервис нужен и без пузыря — уведомление с кнопками (вход без шейка) и запись.
        // Гейт «пока шейк умеет поднять пузырь — не стартовать» убран: пузырь решает режим.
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
        // Ревью SNA-271: при alwaysShowBubble и отказе в разрешении сервис не стартовал вовсе —
        // шейк, ярлык и уведомление снова и снова уводили на экран разрешения, отчёт не открывался.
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
        // Android 10+: сервис не может открыть экран из фона без «поверх окон» — стоп из уведомления
        // через сервис терялся, а запись шла дальше. PendingIntent.getActivity по нажатию разрешён.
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
        // «Close» в меню пузыря и «Exit» в уведомлении. Третий stopSelfService()
        // (если появится) — не обязательно закрытие пользователем, поэтому считаем
        // именно пары «флаг + остановка», а не все остановки.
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
        // SNA-271: пузырь краснеет до системного диалога записи; «Отмена» в нём без сигнала
        // сервису оставляла красный пузырь с таймером несуществующей записи (Galaxy S10).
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

    /** Исходник без комментариев: иначе сторож находил бы токены в KDoc. */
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
