package io.snapbug.sdk.debugfeedback.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import io.snapbug.annotation.Annotation as Mark
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.reportcore.ReportState
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.StoredReport
import io.snapbug.reportpackage.AppInfo
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ManifestFile
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.R
import io.snapbug.sdk.debugfeedback.annotation.AnnotationScreen
import io.snapbug.sdk.debugfeedback.builds.BuildsContent
import io.snapbug.sdk.debugfeedback.builds.NoPluginScreen
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.askai.AskAiContent
import io.snapbug.sdk.debugfeedback.internal.askai.ChatMessage
import io.snapbug.sdk.debugfeedback.internal.askai.Role
import io.snapbug.sdk.debugfeedback.issues.IssuesContent
import io.snapbug.sdk.debugfeedback.issues.TaskDetailContent
import io.snapbug.sdk.debugfeedback.issues.FlowRunActions
import io.snapbug.sdk.debugfeedback.flow.FlowClarifyQuestion
import io.snapbug.sdk.debugfeedback.flow.FlowManagerMessage
import io.snapbug.sdk.debugfeedback.flow.FlowRunState
import io.snapbug.sdk.debugfeedback.flow.FlowWaiting
import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import io.snapbug.sdk.debugfeedback.sheet.ShakeChooserSheet
import io.snapbug.annotation.ReportSheet
import io.snapbug.annotation.ReportSheetExtras
import io.snapbug.annotation.ReportSheetIcons
import io.snapbug.annotation.ReportSheetLink
import io.snapbug.annotation.ReportSheetMic
import io.snapbug.annotation.ReportSheetRecordVideo
import io.snapbug.annotation.ReportSheetShake
import io.snapbug.annotation.ReportSheetMode
import io.snapbug.annotation.ReportSheetTheme
import io.snapbug.sdk.debugfeedback.sheet.SheetLink
import io.snapbug.sdk.debugfeedback.sheet.sdkSheetStrings
import io.snapbug.sdk.debugfeedback.sheet.sheetLinks
import io.snapbug.sdk.plugins.debugfeedback.BuildData
import io.snapbug.sdk.plugins.debugfeedback.BuildDetailData
import io.snapbug.sdk.plugins.debugfeedback.InstallRun
import io.snapbug.sdk.plugins.debugfeedback.TaskDetail
import java.io.ByteArrayOutputStream

/**
 * Every in-app screen state of the Android SDK, as screenshot fixtures.
 * [io.snapbug.sdk.debugfeedback.screenshots.SdkScreenshotsTest]
 * renders each [SdkFrame] to `build/outputs/roborazzi/sdk/<group>__<name>.png`.
 *
 * Lives in the host-test source set on purpose (no `@Preview`): the fixtures (demo text,
 * generated bitmaps) must not ship in the published AAR, and `@Preview` would need
 * `ui-tooling-preview` on the SDK's runtime classpath.
 *
 * Fixtures only build values and call the stateless `…Content` composables — no plugin, no
 * `Snapbug.instance`, no network, no ExoPlayer. Text is Russian: the frames render with
 * `Strings.forceRussianForTests = true`.
 */
internal class SdkFrame(
    /** Screen id — the gallery groups frames by it. snake_case, no `__`. */
    val group: String,
    /** State id within the screen. snake_case, no `__`. */
    val name: String,
    /** Frame height; taller than the 800 dp phone for scrolling screens, so all of it shows. */
    val heightDp: Int = 800,
    /** Runs before the frame is composed (e.g. to seed SharedPreferences). */
    val setup: (Context) -> Unit = {},
    val content: @Composable () -> Unit,
) {
    val fileName: String get() = "${group}__${name}.png"
}

internal object SdkPreviews {

    // The tests pin the Europe/Moscow time zone.
    private const val NOW_MS = 1_795_260_720_000L
    private const val MINUTE = 60_000L

    private const val APP_PACKAGE = "ru.initech.app"

    /** A stand-in for a host-app screenshot, drawn with plain rectangles. */
    fun fakeScreenshot(
        width: Int = 540,
        height: Int = 1170,
        accent: Int = 0xFF2E7D6B.toInt(),
        annotated: Boolean = false,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val u = width / 27f // grid unit (20 px at 540)
        c.drawColor(0xFFF5F5F2.toInt())
        // status + app bar
        p.color = accent
        c.drawRect(0f, 0f, width.toFloat(), 4.5f * u, p)
        p.color = 0x66FFFFFF
        c.drawRoundRect(RectF(u, 2.2f * u, 12f * u, 3.4f * u), u / 2, u / 2, p)
        // hero
        p.color = 0xFFD8E4DF.toInt()
        c.drawRoundRect(RectF(u, 5.5f * u, width - u, 17f * u), u, u, p)
        p.color = 0xFFB4CCC3.toInt()
        c.drawCircle(width * 0.72f, 9.5f * u, 2.4f * u, p)
        // cards
        var top = 18.5f * u
        repeat(2) {
            p.color = 0xFFFFFFFF.toInt()
            c.drawRoundRect(RectF(u, top, width - u, top + 9f * u), u, u, p)
            p.color = 0xFF2B2B2B.toInt()
            c.drawRoundRect(RectF(2f * u, top + 1.4f * u, 16f * u, top + 2.6f * u), u / 2, u / 2, p)
            p.color = 0xFFBDBDBD.toInt()
            c.drawRoundRect(RectF(2f * u, top + 3.8f * u, width - 3f * u, top + 4.6f * u), u / 2, u / 2, p)
            c.drawRoundRect(RectF(2f * u, top + 5.6f * u, 18f * u, top + 6.4f * u), u / 2, u / 2, p)
            top += 10.5f * u
        }
        // primary button
        p.color = accent
        c.drawRoundRect(RectF(u, height - 6f * u, width - u, height - 3.2f * u), 1.4f * u, 1.4f * u, p)
        if (annotated) {
            // Baked annotations: a red frame around the button and an arrow pointing at it.
            p.style = Paint.Style.STROKE
            p.strokeWidth = u / 3
            p.color = 0xFFE5484D.toInt()
            c.drawRoundRect(RectF(0.6f * u, height - 6.6f * u, width - 0.6f * u, height - 2.6f * u), 1.6f * u, 1.6f * u, p)
            p.strokeWidth = u / 2.5f
            c.drawLine(width * 0.3f, height - 16f * u, width * 0.45f, height - 7.4f * u, p)
            c.drawLine(width * 0.45f, height - 7.4f * u, width * 0.38f, height - 8.6f * u, p)
            c.drawLine(width * 0.45f, height - 7.4f * u, width * 0.47f, height - 9f * u, p)
            p.style = Paint.Style.FILL
        }
        return bmp
    }

    private fun jpeg(bmp: Bitmap): ByteArray =
        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()

    private val accents = intArrayOf(
        0xFF2E7D6B.toInt(), 0xFF3F51B5.toInt(), 0xFFB5632E.toInt(), 0xFF6A4FB3.toInt(), 0xFF2E6FB5.toInt(),
    )

    private fun file(path: String, size: Long) = ManifestFile(path, size, "0".repeat(64))

    private fun manifest(
        id: String,
        createdAtMs: Long,
        description: String,
        screen: String,
        video: Boolean = false,
        annotations: List<ManifestAnnotation> = emptyList(),
    ) = ReportManifest(
        reportId = id,
        createdAtMs = createdAtMs,
        source = ReportSource.ANDROID_SDK,
        app = AppInfo(APP_PACKAGE, "2.4.1", "241"),
        screen = screen,
        description = description,
        annotations = annotations,
        consentCategories = listOf("SCREENSHOT", "LOGS", "NETWORK_BODIES"),
        files = buildList {
            if (video) add(file(PackagePaths.VIDEO, 8_400_000))
            add(file(PackagePaths.screenshot(0), 310_000))
            if (annotations.isNotEmpty()) add(file(PackagePaths.annotatedScreenshot(0), 320_000))
            add(file(PackagePaths.EXTRA_LOGS, 42_000))
        },
    )

    private fun report(
        id: String,
        minutesAgo: Long,
        status: ReportStatus,
        manifest: ReportManifest?,
        accent: Int,
        lastError: String? = null,
        thumbnail: Boolean = true,
    ): StoredReport {
        val createdAt = NOW_MS - minutesAgo * MINUTE
        return StoredReport(
            reportId = id,
            state = ReportState(
                status = status,
                size = 1_200_000,
                sha256 = "0".repeat(64),
                createdAtMs = createdAt,
                sentAtMs = if (status == ReportStatus.SENT) createdAt + MINUTE else null,
                attempts = if (lastError != null) 2 else 0,
                lastError = lastError,
            ),
            manifest = manifest,
            thumbnail = if (thumbnail) jpeg(fakeScreenshot(width = 168, height = 364, accent = accent)) else null,
        )
    }

    private val payButtonAnnotations = listOf(
        ManifestAnnotation(screenshot = 0, type = "arrow", id = "a1", label = "Кнопка не нажимается", color = "#E5484D"),
        ManifestAnnotation(screenshot = 0, type = "rect", id = "a2", label = "Сумма не обновилась после промокода", color = "#F5A524"),
    )

    /**
     * One report per delivery badge. The `SENT` row carries no `flowStatus` on purpose:
     * [showsFlowStage] swaps the delivery badge for the stage badge once a report is delivered,
     * so this row is the "delivered, stage unknown" example. Known stages are shown in
     * [flowStageReports] instead.
     */
    val issuesReports: List<StoredReport> by lazy {
        listOf(
            report(
                "fb-7c1e2a", 3, ReportStatus.PENDING,
                manifest("fb-7c1e2a", NOW_MS - 3 * MINUTE, "Кнопка «Оплатить» не реагирует после ввода промокода", "CheckoutFragment", annotations = payButtonAnnotations),
                accents[0],
            ),
            report(
                "fb-5d90b4", 18, ReportStatus.SENDING,
                manifest("fb-5d90b4", NOW_MS - 18 * MINUTE, "", "ScheduleFragment", video = true),
                accents[1],
            ),
            report(
                "fb-3a7f11", 64, ReportStatus.SENT,
                manifest("fb-3a7f11", NOW_MS - 64 * MINUTE, "В расписании мастера пропадает слот на 18:00", "ScheduleFragment"),
                accents[2],
            ),
            report(
                "fb-29c4e8", 190, ReportStatus.PENDING,
                manifest("fb-29c4e8", NOW_MS - 190 * MINUTE, "Аватар профиля растянут на планшете", "ProfileFragment", video = true),
                accents[3],
                lastError = "too_large",
            ),
            report("fb-1b0d73", 1_500, ReportStatus.PENDING, manifest = null, accent = accents[4], thumbnail = false),
        )
    }

    private val sentReport: StoredReport by lazy {
        report(
            "fb-3a7f11", 64, ReportStatus.SENT,
            manifest("fb-3a7f11", NOW_MS - 64 * MINUTE, "Кнопка «Оплатить» не реагирует после ввода промокода «ОСЕНЬ25»", "CheckoutFragment", annotations = payButtonAnnotations),
            accents[0],
        )
    }

    /**
     * One delivered report per known stage, so every label/color [flowStage] maps to actually
     * renders: [showsFlowStage] only shows the stage badge for a delivered report.
     */
    val flowStageReports: List<StoredReport> by lazy {
        listOf(
            report(
                "fb-flow-new", 2, ReportStatus.SENT,
                manifest("fb-flow-new", NOW_MS - 2 * MINUTE, "Пропадает фото профиля после смены аватара", "ProfileFragment"),
                accents[0],
            ),
            report(
                "fb-flow-started", 12, ReportStatus.SENT,
                manifest("fb-flow-started", NOW_MS - 12 * MINUTE, "Не применяется промокод на итоговую сумму", "CheckoutFragment"),
                accents[1],
            ),
            report(
                "fb-flow-done", 64, ReportStatus.SENT,
                manifest("fb-flow-done", NOW_MS - 64 * MINUTE, "В расписании мастера пропадает слот на 18:00", "ScheduleFragment"),
                accents[2],
            ),
            report(
                "fb-flow-failed", 95, ReportStatus.SENT,
                manifest("fb-flow-failed", NOW_MS - 95 * MINUTE, "Сборка фикса падает на тестах оплаты", "CheckoutFragment"),
                accents[3],
            ),
            report(
                "fb-flow-cancelled", 130, ReportStatus.SENT,
                manifest("fb-flow-cancelled", NOW_MS - 130 * MINUTE, "Дубликат — уже чинили на прошлой неделе", "ScheduleFragment"),
                accents[4],
            ),
            report(
                "fb-flow-dismissed", 200, ReportStatus.SENT,
                manifest("fb-flow-dismissed", NOW_MS - 200 * MINUTE, "Опечатка в подсказке, не стоит фикса", "ProfileFragment"),
                accents[0],
            ),
        )
    }

    private val flowStageStatuses: Map<String, String?> = mapOf(
        "fb-flow-new" to "new",
        "fb-flow-started" to "started",
        "fb-flow-done" to "done",
        "fb-flow-failed" to "failed",
        "fb-flow-cancelled" to "cancelled",
        "fb-flow-dismissed" to "dismissed",
    )

    private val connected = SnapbugConnectionState.Connected(viaRelay = true, viaWebRtc = true)

    @Composable
    private fun Issues(
        reports: List<StoredReport>,
        connection: SnapbugConnectionState = connected,
        lowSpace: Boolean = false,
        shareInProgress: Boolean = false,
        flowStatuses: Map<String, String?> = emptyMap(),
    ) = IssuesContent(
        reports = reports,
        hasEngine = true,
        lowSpaceWithPending = lowSpace,
        connectionState = connection,
        shareInProgress = shareInProgress,
        flowStatuses = flowStatuses,
        onBack = {},
        onOpen = {},
        onShareReport = {},
        onShareScreenshot = { _, _ -> },
        onSend = {},
        onDelete = {},
    )

    private const val ANALYSIS_TEXT =
        "Шаги воспроизведения:\n" +
            "1. Добавить в корзину «Стрижка мужская» (1 800 ₽).\n" +
            "2. Ввести промокод «ОСЕНЬ25» и нажать «Применить».\n" +
            "3. Нажать «Оплатить».\n\n" +
            "Ожидаемо: открывается экран оплаты. Фактически: кнопка не реагирует, " +
            "сумма в корзине остаётся без скидки."

    @Composable
    private fun TaskDetailFrame(
        detail: TaskDetail?,
        report: StoredReport? = sentReport,
        isConnected: Boolean = true,
        awaiting: Boolean = false,
        installRun: InstallRun? = null,
        run: FlowRunState? = null,
        projectName: String? = null,
        projects: List<ProjectRef>? = null,
        projectNotice: String? = null,
    ) = TaskDetailContent(
        taskId = report?.reportId ?: "fb-3a7f11",
        report = report,
        localLoaded = true,
        localImage = fakeScreenshot(annotated = true).asImageBitmap(),
        detail = detail,
        images = emptyMap(),
        installRun = installRun,
        isConnected = isConnected,
        awaitingInspector = awaiting,
        onBack = {},
        onRetry = {},
        onInstallFix = {},
        run = run,
        runActions = noRunActions,
        projectName = projectName,
        projects = projects,
        projectNotice = projectNotice,
    )

    private val demoProjects = listOf(ProjectRef("p1", "abooka-android"), ProjectRef("p2", "abooka-ios"))

    private val noRunActions = FlowRunActions(answer = {}, gate = { _, _ -> }, askManager = {}, resolveManager = { _, _ -> })

    private val runWithChat = FlowRunState(
        flowStatus = "waiting",
        waiting = FlowWaiting(gate = "gate1", message = "План: поправить пересчёт скидки в CartViewModel и добавить тест.", questions = emptyList()),
        manager = listOf(
            FlowManagerMessage("m1", fromUser = true, text = "Почему скидка не применяется?", action = null, actionState = null, error = false),
            FlowManagerMessage(
                "m2", fromUser = false,
                text = "Промокод проверяется до загрузки корзины, поэтому сумма не пересчитывается.",
                action = null, actionState = null, error = false,
            ),
        ),
        managerThinking = false,
    )

    private val runWithQuestions = FlowRunState(
        flowStatus = "waiting",
        waiting = FlowWaiting(
            gate = "gate0",
            message = null,
            questions = listOf(
                FlowClarifyQuestion(
                    "Где должна пересчитываться сумма после промокода?",
                    listOf(
                        "В CartViewModel сразу после ответа /api/promo/apply, до обновления экрана",
                        "На сервере: клиент только показывает итог из ответа корзины",
                        "Оба варианта: клиент показывает предварительную сумму, сервер подтверждает",
                    ),
                ),
            ),
        ),
        manager = emptyList(),
        managerThinking = false,
    )

    private val dialog = listOf(
        ChatMessage("user-1", Role.USER, "Почему кнопка «Оплатить» не срабатывает после промокода?", timestamp = NOW_MS),
        ChatMessage(
            "1", Role.ASSISTANT,
            "Похоже, после применения промокода `CheckoutViewModel` пересчитывает сумму, " +
                "но не снимает флаг **isRecalculating**, и кнопка остаётся заблокированной.\n\n" +
                "Что проверить:\n" +
                "- приходит ли ответ `/api/promo/apply` (вкладка «Сеть»);\n" +
                "- не падает ли пересчёт с ошибкой в логах.",
            timestamp = NOW_MS,
        ),
        ChatMessage("user-2", Role.USER, "А на iOS так же?", timestamp = NOW_MS),
        ChatMessage("2", Role.ASSISTANT, "", timestamp = NOW_MS, isLoading = true),
    )

    @Composable
    private fun AskAi(
        messages: List<ChatMessage>,
        connected: Boolean = true,
        question: String = "",
        sending: Boolean = false,
        attachment: Boolean = false,
    ) = AskAiContent(
        messages = messages,
        question = question,
        onQuestionChange = {},
        branchOptions = listOf("develop", "main", "feature/promo-codes"),
        selectedBranch = "develop",
        defaultBranch = "develop",
        onBranchChange = {},
        sending = sending,
        connected = connected,
        attachedPreview = if (attachment) fakeScreenshot(width = 132, height = 286, annotated = true).asImageBitmap() else null,
        onRemoveAttachment = {},
        onSend = {},
        onBack = {},
    )

    private val builds = listOf(
        BuildData("b-412", "initech 2.4.1 (241)", "21 ноя, 13:05", "develop", "SUCCESS", "Промокоды в корзине, исправлен пересчёт суммы"),
        BuildData("b-411", "initech 2.4.1 (240)", "21 ноя, 11:40", "feature/promo-codes", "RUNNING", "Сборка идёт: assembleDebug"),
        BuildData("b-409", "initech 2.4.0 (238)", "20 ноя, 19:12", "develop", "FAILED", "Ошибка компиляции в ScheduleAdapter.kt"),
        BuildData("b-405", "initech 2.4.0 (236)", "19 ноя, 16:30", "main", "SUCCESS", "Релиз-кандидат: расписание мастеров, push-уведомления"),
    )

    private val buildDetail = BuildDetailData(
        id = "b-412",
        title = "initech 2.4.1 (241)",
        timestamp = "21 ноя, 13:05",
        branch = "develop",
        status = "SUCCESS",
        changelog = "• Промокоды в корзине\n• Исправлен пересчёт суммы после скидки\n• Слот 18:00 больше не пропадает из расписания",
        artifactUrl = "https://builds.initech.ru/android/initech-2.4.1-241.apk",
        commitHash = "9f3c2e1",
        duration = "4 мин 12 с",
    )

    @Composable
    private fun Builds(list: List<BuildData>?, detail: BuildDetailData? = null) = BuildsContent(
        builds = list,
        selectedBuild = detail,
        onBack = {},
        onBuildClick = {},
        onRefresh = {},
        onCloseDetail = {},
        onBuildApk = {},
    )

    private val hintSeen: (Context) -> Unit = { ctx ->
        // Key/prefs name mirror AnnotationOnboarding.android.kt in :annotation.
        ctx.getSharedPreferences("snapbug_annotation_onboarding", Context.MODE_PRIVATE)
            .edit().putBoolean("arrow_hint_seen", true).commit()
    }

    private val allCategories = ReportDataCategory.entries.associateWith { true }

    @Composable
    private fun Annotation(
        description: String = "",
        recording: Boolean = false,
        attachedAudio: String? = null,
        transcribing: Boolean = false,
        marks: List<Mark> = emptyList(),
        reportDataSheetOpen: Boolean = false,
        categories: Map<ReportDataCategory, Boolean> = allCategories,
    ) = AnnotationScreen(
        screenshotBitmap = fakeScreenshot(),
        description = description,
        onDescriptionChange = {},
        isRecording = recording,
        audioLabel = "",
        onToggleRecord = {},
        isTranscribing = transcribing,
        onRecordVideo = {},
        categoryChecks = categories,
        onCategoryToggle = { _, _ -> },
        onSend = {},
        onAskAi = {},
        onDismiss = {},
        recordingSeconds = if (recording) 12 else 0,
        recordingLevels = if (recording) speechLevels else emptyList(),
        attachedAudioLabel = attachedAudio,
        currentVoiceClip = if (recording) 0 else null,
        // The shared screen takes no initial marks; the fixture seeds them once through the live
        // list it hands to bindAnnotations.
        bindAnnotations = { live ->
            if (marks.isNotEmpty() && live.isEmpty()) @Suppress("UNCHECKED_CAST") (live as? MutableList<Mark>)?.addAll(marks)
        },
        initialReportDataSheetOpen = reportDataSheetOpen,
        doneLabel = Strings.sheetDone,
        showDescription = false,
    )

    private val speechLevels = listOf(
        0f, 0f, 0.05f, 0.1f, 0.35f, 0.6f, 0.82f, 0.55f, 0.3f, 0.7f, 0.95f, 0.76f, 0.4f,
        0.2f, 0.48f, 0.66f, 0.88f, 0.62f, 0.35f, 0.15f, 0.42f, 0.71f, 0.53f, 0.28f, 0.6f, 0.45f,
    )

    private val emptyCommentArrow = Mark.Arrow(
        fromX = 162f, fromY = 850f, toX = 243f, toY = 1020f,
        label = null,
        colorArgb = 0xFFFF3B30.toInt(),
    )

    /** Report data with two categories switched off — the count in the menu reads "· 4". */
    private val someCategoriesOff = ReportDataCategory.entries.associateWith {
        it != ReportDataCategory.NETWORK_BODIES && it != ReportDataCategory.SHARED_PREFS
    }

    /**
     * The report sheet over the host app, built by hand like `rememberSdkSheetExtras` (which reads
     * the live SDK, which fixtures must not touch); the links come from the same [sheetLinks], so
     * the row cannot drift from the real one.
     */
    @Composable
    private fun Sheet(
        connected: Boolean,
        description: String = "",
        marks: Int = 0,
        micRecording: Boolean = false,
        audio: String? = null,
        video: Boolean = false,
        pendingDecisions: Int = 0,
        theme: ReportSheetTheme = ReportSheetTheme.Dark,
    ) {
        Box(Modifier.fillMaxSize()) {
            Image(
                bitmap = fakeScreenshot().asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            ReportSheet(
                preview = fakeScreenshot(width = 270, height = 585, accent = accents[if (video) 1 else 0], annotated = marks > 0),
                markCount = marks,
                description = description,
                onDescriptionChange = {},
                sending = false,
                strings = sdkSheetStrings(video = video),
                onMarkUp = if (video) null else ({}),
                onSend = {},
                onDismiss = {},
                previewIsVideo = video,
                theme = theme,
                extras = ReportSheetExtras(
                    icons = ReportSheetIcons(
                        close = painterResource(R.drawable.snapbug_ic_close),
                        mic = painterResource(R.drawable.snapbug_ic_mic),
                        stop = painterResource(R.drawable.snapbug_ic_stop),
                        video = painterResource(R.drawable.snapbug_ic_record),
                        issues = painterResource(R.drawable.snapbug_ic_clipboard),
                        askAi = painterResource(R.drawable.snapbug_ic_bot),
                        connect = painterResource(R.drawable.snapbug_ic_link),
                    ),
                    closeDescription = Strings.menuClose,
                    recordVideo = if (video) null else ReportSheetRecordVideo(Strings.sheetRecordVideo) {},
                    mic = if (video) {
                        null
                    } else {
                        ReportSheetMic(
                            recording = micRecording,
                            attachedLabel = audio,
                            startDescription = Strings.a11yRecordVoice,
                            stopDescription = Strings.a11yStopVoice,
                            onClick = {},
                            recordingLabel = Strings.voiceRecording,
                            elapsedSeconds = if (micRecording) 7 else 0,
                            levels = if (micRecording) speechLevels else emptyList(),
                        )
                    },
                    shake = ReportSheetShake(Strings.sheetShake, enabled = true) {},
                    links = sheetLinks(connected).map { link ->
                        when (link) {
                            SheetLink.ISSUES -> ReportSheetLink(Strings.menuIssues, badge = pendingDecisions, kind = link.kind) {}
                            SheetLink.ASK_AI -> ReportSheetLink(Strings.menuAskAi, kind = link.kind) {}
                            SheetLink.CONNECT -> ReportSheetLink(Strings.menuConnect, kind = link.kind) {}
                        }
                    },
                ),
            )
        }
    }

    private const val TASK_DETAIL_HEIGHT = 1700

    private const val FLOW_STAGES_HEIGHT = 1000

    val frames: List<SdkFrame> by lazy {
        listOf(
            SdkFrame("report_sheet", "screenshot") { Sheet(connected = true) },
            SdkFrame("report_sheet", "disconnected") { Sheet(connected = false, pendingDecisions = 2) },
            SdkFrame("report_sheet", "marks_audio") {
                Sheet(connected = true, description = "Кнопка «Оплатить» не реагирует после промокода", marks = 2, audio = "Аудио 0:08")
            },
            SdkFrame("report_sheet", "mic_recording") { Sheet(connected = true, micRecording = true, audio = "Аудио 0:03") },
            SdkFrame("report_sheet", "mic_recording_accent_light") {
                Sheet(connected = true, micRecording = true, theme = ReportSheetTheme.fromAccent(0xFF0A84FFL, ReportSheetMode.LIGHT))
            },
            SdkFrame("report_sheet", "video") { Sheet(connected = true, video = true) },
            SdkFrame("report_sheet", "light") {
                Sheet(connected = false, pendingDecisions = 2, description = "Кнопка «Оплатить» не реагирует", theme = ReportSheetTheme.Light)
            },
            SdkFrame("report_sheet", "light_connected") { Sheet(connected = true, marks = 1, theme = ReportSheetTheme.Light) },
            SdkFrame("report_sheet", "custom_accent") {
                Sheet(connected = false, pendingDecisions = 1, theme = ReportSheetTheme.fromAccent(0xFFFF9F0AL))
            },
            SdkFrame("report_sheet", "custom_accent_light") {
                Sheet(connected = true, marks = 2, theme = ReportSheetTheme.fromAccent(0xFF0A84FFL, ReportSheetMode.LIGHT))
            },

            SdkFrame("issues", "empty") { Issues(emptyList()) },
            SdkFrame("issues", "list") { Issues(issuesReports) },
            SdkFrame("issues", "list_disconnected") { Issues(issuesReports, connection = SnapbugConnectionState.Disconnected) },
            SdkFrame("issues", "low_space_sharing") { Issues(issuesReports, lowSpace = true, shareInProgress = true) },
            SdkFrame("issues", "flow_stages", heightDp = FLOW_STAGES_HEIGHT) {
                Issues(flowStageReports, flowStatuses = flowStageStatuses)
            },

            SdkFrame("task_detail", "analysis_done", heightDp = TASK_DETAIL_HEIGHT) {
                TaskDetailFrame(TaskDetail("fb-3a7f11", "DONE", description = ANALYSIS_TEXT))
            },
            SdkFrame("task_detail", "project_change", heightDp = TASK_DETAIL_HEIGHT) {
                TaskDetailFrame(
                    TaskDetail("fb-3a7f11", "DONE", description = ANALYSIS_TEXT, flowStatus = "new"),
                    projectName = "abooka-android",
                    projects = demoProjects,
                )
            },
            SdkFrame("task_detail", "project_locked", heightDp = TASK_DETAIL_HEIGHT) {
                TaskDetailFrame(
                    TaskDetail("fb-3a7f11", "DONE", description = ANALYSIS_TEXT, flowStatus = "started"),
                    projectName = "abooka-android",
                    projects = demoProjects,
                )
            },
            SdkFrame("task_detail", "project_change_failed", heightDp = TASK_DETAIL_HEIGHT) {
                TaskDetailFrame(
                    TaskDetail("fb-3a7f11", "DONE", description = ANALYSIS_TEXT, flowStatus = "new"),
                    projectName = null,
                    projects = demoProjects,
                    projectNotice = "Not allowed from the phone — do it on the computer.",
                )
            },
            SdkFrame("task_detail", "analysis_running", heightDp = TASK_DETAIL_HEIGHT) {
                TaskDetailFrame(TaskDetail("fb-3a7f11", "PROCESSING"))
            },
            SdkFrame("task_detail", "analysis_error", heightDp = TASK_DETAIL_HEIGHT) {
                TaskDetailFrame(
                    TaskDetail(
                        "fb-3a7f11", "ERROR",
                        log = "Анализ прерван: провайдер AI не ответил за 180 с. Проверьте ключ в настройках AI на десктопе.",
                    ),
                )
            },
            SdkFrame("task_detail", "run_chat", heightDp = TASK_DETAIL_HEIGHT) {
                TaskDetailFrame(
                    TaskDetail("fb-3a7f11", "DONE", description = ANALYSIS_TEXT, log = "[12:01:03] analysis started\n[12:01:41] analysis done"),
                    run = runWithChat,
                )
            },
            SdkFrame("task_detail", "run_questions", heightDp = TASK_DETAIL_HEIGHT) {
                TaskDetailFrame(
                    TaskDetail("fb-3a7f11", "DONE", description = ANALYSIS_TEXT, log = "[12:01:03] analysis started\n[12:01:41] analysis done"),
                    run = runWithQuestions,
                )
            },
            SdkFrame("shake_chooser", "default") {
                ShakeChooserSheet(onChoice = {}, onDismiss = {}, connected = true, connectLabel = Strings.menuConnect)
            },
            SdkFrame("shake_chooser", "disconnected") {
                ShakeChooserSheet(onChoice = {}, onDismiss = {}, connected = false, connectLabel = Strings.menuConnect)
            },
            SdkFrame("shake_chooser", "lobby_waiting") {
                ShakeChooserSheet(onChoice = {}, onDismiss = {}, connected = false, connectLabel = Strings.lobbyWaitingShort)
            },
            SdkFrame("task_detail", "requesting_status", heightDp = TASK_DETAIL_HEIGHT) { TaskDetailFrame(detail = null, awaiting = true) },
            SdkFrame("task_detail", "not_sent", heightDp = TASK_DETAIL_HEIGHT) { TaskDetailFrame(detail = null, report = issuesReports[3]) },

            SdkFrame("ask_ai", "empty") { AskAi(emptyList()) },
            SdkFrame("ask_ai", "dialog") { AskAi(dialog, sending = true) },
            SdkFrame("ask_ai", "with_screenshot") {
                AskAi(emptyList(), question = "Что не так на этом экране?", attachment = true)
            },
            SdkFrame("ask_ai", "disconnected") { AskAi(dialog.take(2), connected = false) },

            SdkFrame("builds", "no_plugin") { NoPluginScreen(onBack = {}) },
            SdkFrame("builds", "loading") { Builds(null) },
            SdkFrame("builds", "empty") { Builds(emptyList()) },
            SdkFrame("builds", "list") { Builds(builds) },
            SdkFrame("builds", "detail") { Builds(builds, buildDetail) },
            SdkFrame("builds", "detail_no_artifact") {
                Builds(builds, buildDetail.copy(id = "b-409", title = "initech 2.4.0 (238)", status = "FAILED", artifactUrl = null, changelog = null))
            },

            // No "first_time_hint" frame: the hint's infinite transition keeps the paused
            // Robolectric looper dispatching frames inside idleFor() and the capture never
            // returns. Every annotation frame marks the hint as seen.
            SdkFrame("annotation", "empty", setup = hintSeen) { Annotation() },
            SdkFrame("annotation", "with_description", setup = hintSeen) {
                Annotation(description = "Кнопка «Оплатить» не реагирует после промокода", attachedAudio = "Аудио 0:12")
            },
            SdkFrame("annotation", "voice_recording", setup = hintSeen) { Annotation(recording = true) },
            SdkFrame("annotation", "transcribing", setup = hintSeen) { Annotation(transcribing = true) },
            SdkFrame("annotation", "mark_empty_comment", setup = hintSeen) { Annotation(marks = listOf(emptyCommentArrow)) },
            SdkFrame("annotation", "report_data_sheet", setup = hintSeen) { Annotation(reportDataSheetOpen = true, categories = someCategoriesOff) },
        )
    }
}
