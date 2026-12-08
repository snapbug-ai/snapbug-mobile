package io.snapbug.sdk.debugfeedback.issues

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.debugfeedback.install.FixApkInstall
import io.snapbug.sdk.debugfeedback.install.FixApkState
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.flow.FlowChatClient
import io.snapbug.sdk.debugfeedback.flow.FlowRunState
import androidx.compose.runtime.rememberCoroutineScope
import io.snapbug.reportcore.ReportListing
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.StoredReport
import io.snapbug.sdk.debugfeedback.reports.ReportsRuntime
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import io.snapbug.sdk.plugins.debugfeedback.InstallRun
import io.snapbug.sdk.plugins.debugfeedback.TaskDetail
import io.snapbug.tokens.SnapbugColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Task detail = local report content first, inspector status second.
 *
 * The screen is reachable for every locally stored report, including ones never
 * delivered to the inspector — so it must never depend on a `taskDetailResponse`
 * to render. The screenshot with baked annotations, the description and the
 * annotation comments come from the report package ([ReportsRuntime]); the inspector section
 * shows the analysis status when a response arrives, and an honest
 * not-sent / offline / no-answer state otherwise (no infinite "Загрузка…").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(taskId: String, onBack: () -> Unit) = TaskDetailScreen(taskId, onBack, focusRun = false)

/** [focusRun] — открыто из уведомления «нужно ваше решение»: карточка сразу прокручивается к прогону. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskDetailScreen(taskId: String, onBack: () -> Unit, focusRun: Boolean) {
    val plugin = remember {
        runCatching { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) }.getOrNull()
    }
    val detail by (plugin?.taskDetail ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    val images by (plugin?.taskImages ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap())).collectAsState()

    // Local report content — the package in the report store, for reports opened from the list.
    // SDK не запущен — локальной части нет, экран показывает только статус инспектора.
    // Не remember: рантайм может запуститься, пока экран открыт.
    val engine = ReportsRuntime.engineState.collectAsState().value
    val listing by remember(engine) { engine?.listing ?: MutableStateFlow<ReportListing?>(null) }.collectAsState()
    LaunchedEffect(engine) { engine?.refresh() }
    val report = listing?.reports?.firstOrNull { it.reportId == taskId }
    // Список ещё не прочитан (хранилище открывается) — «не найдено» показывать рано.
    val localLoaded = engine == null || listing != null
    // Картинка — одна на отчёт (пакет неизменяем): грузится, когда отчёт появился в списке,
    // и не перечитывается на каждое изменение статуса.
    val maxImageWidthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    val hasLocalReport = report != null
    val localImage by produceState<ImageBitmap?>(null, taskId, hasLocalReport) {
        val eng = engine ?: return@produceState
        val r = report ?: return@produceState
        value = loadReportImage(eng, r, maxImageWidthPx)?.asImageBitmap()
    }
    val cacheDir = LocalContext.current.cacheDir
    val mediaSource = remember(engine, taskId, hasLocalReport) {
        val eng = engine ?: return@remember null
        report?.let { ReportMediaSource(eng, it, cacheDir) }
    }

    // Inspector status: request once per attempt, stop waiting after a timeout.
    // Поток рантайма, а не `Snapbug.instance` на момент открытия экрана: SDK может стартовать
    // или смениться, пока экран открыт.
    val isConnected by ReportsRuntime.connected.collectAsState(initial = false)
    var attempt by remember { mutableStateOf(0) }
    var awaitingInspector by remember { mutableStateOf(true) }
    LaunchedEffect(taskId, attempt) {
        awaitingInspector = true
        plugin?.requestTaskDetail(taskId)
        delay(INSPECTOR_TIMEOUT_MS)
        awaitingInspector = false
    }
    DisposableEffect(Unit) {
        onDispose { plugin?.clearTaskDetail() }
    }

    val installRun by (plugin?.installRun ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()

    // Установка без adb: демон собрал APK — качаем, проверяем и открываем системный установщик.
    val context = LocalContext.current
    val apkState by FixApkInstall.state.collectAsState()
    val apkReady = installRun?.apkReady
    LaunchedEffect(installRun?.runId, apkReady) {
        val run = installRun
        if (plugin != null && run != null && apkReady != null) FixApkInstall.download(context, plugin, run.runId, apkReady)
    }
    LaunchedEffect(apkState) {
        val s = apkState
        if (s is FixApkState.Ready && !s.installerShown && s.runId == installRun?.runId) FixApkInstall.openInstaller(context)
    }
    // Вернулись из настроек «Установка неизвестных приложений» — продолжить установку.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) FixApkInstall.onResumed(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Прогон Flow этого issue: вопросы, гейты, чат менеджера — живьём, через демон.
    val scope = rememberCoroutineScope()
    val flow = remember(plugin) {
        plugin?.let { p -> FlowChatClient({ method, body -> p.sendFlow(method, body) }, p.flowEvents, scope) }
    }
    val runs by (flow?.runs ?: remember { MutableStateFlow(emptyMap()) }).collectAsState()
    val sent = report?.state?.status == ReportStatus.SENT
    LaunchedEffect(flow, sent, isConnected) {
        if (sent && isConnected) flow?.openRun(taskId)
    }
    var flowNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(flow) { flow?.errors?.collect { flowNotice = Strings.flowError(it) } }
    val flowActions = remember(flow) {
        FlowRunActions(
            answer = { flow?.answer(taskId, it) },
            gate = { action, comment -> flow?.gate(taskId, action, comment) },
            askManager = { flow?.askManager(taskId, it) },
            resolveManager = { msgId, apply -> flow?.resolveManager(taskId, msgId, apply) },
        )
    }

    TaskDetailContent(
        taskId = taskId,
        report = report,
        localLoaded = localLoaded,
        localImage = localImage,
        mediaSource = mediaSource,
        onRequestShot = { ref -> plugin?.requestTaskImage(taskId, ref) },
        detail = detail,
        images = images,
        installRun = installRun,
        isConnected = isConnected,
        awaitingInspector = awaitingInspector,
        onBack = onBack,
        onRetry = { attempt++ },
        onInstallFix = {
            FixApkInstall.reset()
            plugin?.installTask(taskId)
        },
        apkState = apkState,
        onOpenInstaller = { FixApkInstall.openInstaller(context) },
        run = runs[taskId],
        runNotice = flowNotice,
        runActions = flowActions,
        focusRun = focusRun,
    )
}

/**
 * Stateless body of [TaskDetailScreen]: local report content ([report], [localImage]) plus the
 * inspector section ([detail], [images], [installRun]). The wrapper owns the plugin, the report
 * engine and the request/timeout loop; the screenshot tests render this with fixtures.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskDetailContent(
    taskId: String,
    report: StoredReport?,
    localLoaded: Boolean,
    localImage: ImageBitmap?,
    detail: TaskDetail?,
    images: Map<String, ByteArray>,
    installRun: InstallRun?,
    isConnected: Boolean,
    awaitingInspector: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onInstallFix: () -> Unit,
    run: FlowRunState? = null,
    runNotice: String? = null,
    runActions: FlowRunActions? = null,
    focusRun: Boolean = false,
    apkState: FixApkState? = null,
    onOpenInstaller: () -> Unit = {},
    mediaSource: ReportMediaSource? = null,
    /** Скриншот стадии на устройстве по [FlowDeviceResult.shotRef] — ответ приходит в [images]. */
    onRequestShot: (String) -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(Strings.taskDetailTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = Strings.a11yBack)
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val r = report
            if (r == null && localLoaded && detail == null) {
                Text(
                    Strings.taskNotFoundOnDevice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ── Local report content ────────────────────────────────────────
            if (r != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DeliveryBadge(badge = reportBadge(r))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        formatCreatedAt(r.state.createdAtMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Готовый фикс — главное действие карточки, поэтому сразу под шапкой.
            if (fixInstallable(run?.flowStatus ?: detail?.flowStatus)) {
                FixInstallCard(
                    installRun = installRun,
                    onInstall = onInstallFix,
                    apkState = apkState,
                    onOpenInstaller = onOpenInstaller,
                )
            }

            // Что увидели на устройстве: баг до исправления и экран со сборкой фикса — как в прогоне на десктопе.
            run?.device?.let { DeviceEvidenceSection(taskId, it, images, onRequestShot) }

            if (r != null) {

                ReportMediaStrip(media = reportMediaOf(r), source = mediaSource, first = localImage)

                reportBadge(r).detail?.let { reason ->
                    Text(reason, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.error)
                }

                val manifest = r.manifest
                if (manifest == null) {
                    Text(
                        Strings.issuesUnreadable,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (manifest.description.isNotBlank()) {
                    Text(manifest.description, style = MaterialTheme.typography.bodyMedium)
                }

                val comments = manifest?.annotations.orEmpty().filter {
                    !it.label.isNullOrBlank() || !it.text.isNullOrBlank()
                }
                if (comments.isNotEmpty()) {
                    Text(Strings.annotationsHeader, style = MaterialTheme.typography.titleSmall)
                    comments.forEach { ann ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier.size(10.dp).clip(CircleShape)
                                    .background(parseHexColor(ann.color) ?: SnapbugColors.accent),
                            )
                            Text(
                                ann.label ?: ann.text.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            // ── Прогон Flow ───────────────────────────────────────────
            runNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.error) }
            if (run != null && runActions != null) {
                // Из уведомления — сразу к вопросам/плану/чату прогона, а не к началу отчёта.
                val runAnchor = remember { BringIntoViewRequester() }
                var focused by remember { mutableStateOf(false) }
                LaunchedEffect(focusRun, run.waiting != null) {
                    if (focusRun && !focused) {
                        focused = true
                        runAnchor.bringIntoView()
                    }
                }
                Column(Modifier.bringIntoViewRequester(runAnchor)) { FlowRunSection(run, runActions) }
            }

            // ── Inspector status ────────────────────────────────────────────
            Text(Strings.inspectorStatusTitle, style = MaterialTheme.typography.titleSmall)
            val d = detail
            when {
                d != null -> InspectorDetailSection(d = d)
                r != null && r.state.status != ReportStatus.SENT -> Text(
                    Strings.reportNotSentYet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                !isConnected -> Text(
                    Strings.noInspectorConnection,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                awaitingInspector -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(Strings.requestingStatus, style = MaterialTheme.typography.bodySmall)
                }
                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        Strings.inspectorNoResponse,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onRetry) { Text(Strings.retry) }
                }
            }
        }
    }
}

@Composable
private fun InspectorDetailSection(d: TaskDetail) {
    FlowStageBadge(stage = flowStage(d.flowStatus))
    d.title?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
    if (d.description.isNotBlank()) Text(d.description, style = MaterialTheme.typography.bodyMedium)
    // То же, что видно во «Входящих» десктопа: что сказано голосом, шаги и QA-заметки анализа.
    d.transcript?.takeIf { it.isNotBlank() }?.let {
        Text(Strings.transcriptTitle, style = MaterialTheme.typography.titleSmall)
        Text(it, style = MaterialTheme.typography.bodySmall)
    }
    if (d.stepsToReproduce.isNotBlank()) {
        Text(Strings.stepsToReproduceTitle, style = MaterialTheme.typography.titleSmall)
        Text(d.stepsToReproduce, style = MaterialTheme.typography.bodySmall)
    }
    d.qaNotes?.takeIf { it.isNotBlank() }?.let {
        Text(Strings.qaNotesTitle, style = MaterialTheme.typography.titleSmall)
        Text(it, style = MaterialTheme.typography.bodySmall)
    }
    if (d.diffSummary.isNotBlank()) {
        Text(Strings.changesTitle, style = MaterialTheme.typography.titleSmall)
        Text(d.diffSummary, style = MaterialTheme.typography.bodySmall)
    }
    if (d.log.isNotBlank()) CollapsibleLog(Strings.logTitle, d.log)
}

private const val INSPECTOR_TIMEOUT_MS = 6_000L

private fun formatCreatedAt(epochMs: Long): String =
    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(epochMs))

private fun parseHexColor(hex: String?): Color? {
    val h = hex?.removePrefix("#") ?: return null
    if (h.length != 6) return null
    val v = h.toLongOrNull(16) ?: return null
    return Color(0xFF000000 or v)
}

