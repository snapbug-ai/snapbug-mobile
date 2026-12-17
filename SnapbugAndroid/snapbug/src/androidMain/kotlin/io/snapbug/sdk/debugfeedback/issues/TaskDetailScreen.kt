package io.snapbug.sdk.debugfeedback.issues

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import androidx.compose.runtime.rememberCoroutineScope
import io.snapbug.reportcore.ReportListing
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.StoredReport
import io.snapbug.sdk.debugfeedback.reports.ReportsRuntime
import io.snapbug.sdk.debugfeedback.reports.reportAutopilot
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
 * not-sent / offline / no-answer state otherwise (no infinite "Loading…").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(taskId: String, onBack: () -> Unit) = TaskDetailScreen(taskId, onBack, focusRun = false)

/** [focusRun]: opened from the "your decision needed" notification, so the card scrolls straight to the run. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskDetailScreen(taskId: String, onBack: () -> Unit, focusRun: Boolean) {
    val plugin = remember {
        runCatching { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) }.getOrNull()
    }
    val detail by (plugin?.taskDetail ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    val images by (plugin?.taskImages ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap())).collectAsState()

    // Local report content — the package in the report store, for reports opened from the list.
    // SDK not started: there is no local part, the screen shows only the inspector status.
    // Not remember: the runtime may start while the screen is open.
    val engine = ReportsRuntime.engineState.collectAsState().value
    val listing by remember(engine) { engine?.listing ?: MutableStateFlow<ReportListing?>(null) }.collectAsState()
    LaunchedEffect(engine) { engine?.refresh() }
    val report = listing?.reports?.firstOrNull { it.reportId == taskId }
    // The list isn't read yet (storage is opening): too early to show "not found".
    val localLoaded = engine == null || listing != null
    // One image per report (the package is immutable): loaded when the report appears in the list
    // and not re-read on every status change.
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
    // The runtime flow, not `Snapbug.instance` at the moment the screen opened: the SDK may start
    // or change while the screen is open.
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

    // Install without adb: the desktop built the APK, so download, verify and open the system installer.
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
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) FixApkInstall.onResumed(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // The fix run of this issue: questions, gates, chat, live from the desktop.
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

    // Project of this issue: the list comes from the desktop; a pick shows at once and is reverted
    // if the desktop refuses (a run started meanwhile, flow down).
    val projects by (flow?.projects ?: remember { MutableStateFlow<List<ProjectRef>?>(null) }).collectAsState()
    val projectDetail = detail?.takeIf { it.taskId == taskId }
    var pickedProject by remember(taskId) { mutableStateOf<ProjectRef?>(null) }
    var projectNotice by remember(taskId) { mutableStateOf<String?>(null) }
    LaunchedEffect(flow, isConnected) {
        if (isConnected) flow?.listProjects()
    }
    LaunchedEffect(flow, taskId) {
        flow?.projectMoves?.collect { move ->
            if (move.taskId != taskId) return@collect
            if (!move.ok && move.projectId != pickedProject?.id) return@collect
            if (move.ok) {
                projectNotice = null
                plugin?.requestTaskDetail(taskId)
                // The run is now looked up in the new project: an earlier "not found" no longer holds.
                flowNotice = null
                flow?.openRun(taskId)
            } else {
                pickedProject = null
                projectNotice = move.error?.let { Strings.flowError(it) } ?: Strings.projectMoveFailed
            }
        }
    }
    // The desktop's task detail now carries the new project: drop the optimistic value.
    LaunchedEffect(projectDetail?.projectId, pickedProject) {
        if (pickedProject != null && projectDetail?.projectId == pickedProject?.id) pickedProject = null
    }

    val flowActions = remember(flow) {
        FlowRunActions(
            answer = { flow?.answer(taskId, it) },
            gate = { action, comment -> flow?.gate(taskId, action, comment) },
            askManager = { flow?.askManager(taskId, it) },
            resolveManager = { msgId, apply -> flow?.resolveManager(taskId, msgId, apply) },
            startFix = { autopilot ->
                flowNotice = null
                reportAutopilot.setEnabled(autopilot)
                flow?.startFix(taskId, autopilot)
            },
            dismiss = {
                flowNotice = null
                flow?.dismiss(taskId)
            },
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
        projectName = currentProjectLabel(pickedProject, projectDetail?.projectId, projectDetail?.projectName),
        // Kept while offline: the row stays (read-only, `editable` checks the connection).
        projects = projects.takeIf { flow != null },
        projectNotice = projectNotice,
        onPickProject = { p ->
            if (p.id != (pickedProject?.id ?: projectDetail?.projectId)) {
                projectNotice = null
                pickedProject = p
                flow?.setProject(taskId, p.id)
            }
        },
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
    /** On-device stage screenshot by [FlowDeviceResult.shotRef]; the reply arrives in [images]. */
    onRequestShot: (String) -> Unit = {},
    /** Current project name of the issue; `null` = not determined. */
    projectName: String? = null,
    /** Desktop projects to pick from; `null` (the desktop never answered) hides the project row. */
    projects: List<ProjectRef>? = null,
    projectNotice: String? = null,
    onPickProject: (ProjectRef) -> Unit = {},
) {
    val composerRun = run?.takeIf { runActions != null }
    val analysisLog = detail?.log?.takeIf { it.isNotBlank() }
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
        // Bottom insets are handled below: the pinned composer rides the keyboard.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
        ) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TaskDetailBody(
                    taskId = taskId,
                    report = report,
                    localLoaded = localLoaded,
                    localImage = localImage,
                    detail = detail,
                    images = images,
                    installRun = installRun,
                    isConnected = isConnected,
                    awaitingInspector = awaitingInspector,
                    onRetry = onRetry,
                    onInstallFix = onInstallFix,
                    run = run,
                    runNotice = runNotice,
                    runActions = runActions,
                    focusRun = focusRun,
                    apkState = apkState,
                    onOpenInstaller = onOpenInstaller,
                    mediaSource = mediaSource,
                    onRequestShot = onRequestShot,
                    projectName = projectName,
                    projects = projects,
                    projectNotice = projectNotice,
                    onPickProject = onPickProject,
                )
            }
            // Chat-style bottom: the manager's composer, and under it the analysis log strip.
            if (composerRun != null || analysisLog != null) {
                HorizontalDivider(color = SnapbugColors.outlineVariant)
                if (composerRun != null && runActions != null) {
                    ManagerComposer(
                        composerRun,
                        runActions,
                        Modifier.background(SnapbugColors.surface).padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                analysisLog?.let { PinnedLogStrip(it) }
            }
        }
    }
}

/** Everything that scrolls above the pinned composer and log strip. */
@Composable
private fun ColumnScope.TaskDetailBody(
    taskId: String,
    report: StoredReport?,
    localLoaded: Boolean,
    localImage: ImageBitmap?,
    detail: TaskDetail?,
    images: Map<String, ByteArray>,
    installRun: InstallRun?,
    isConnected: Boolean,
    awaitingInspector: Boolean,
    onRetry: () -> Unit,
    onInstallFix: () -> Unit,
    run: FlowRunState?,
    runNotice: String?,
    runActions: FlowRunActions?,
    focusRun: Boolean,
    apkState: FixApkState?,
    onOpenInstaller: () -> Unit,
    mediaSource: ReportMediaSource?,
    onRequestShot: (String) -> Unit,
    projectName: String?,
    projects: List<ProjectRef>?,
    projectNotice: String?,
    onPickProject: (ProjectRef) -> Unit,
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

    // Project row: only for issues delivered to the inspector (there is a task on the desktop), and
    // only once the desktop answered projectList: an older desktop without the feature shows no row.
    if ((detail != null || run != null) && projects != null) {
        val changeable = projectChangeable(run?.flowStatus ?: detail?.flowStatus)
        ProjectRow(
            name = projectName,
            projects = projects,
            editable = isConnected && changeable,
            locked = !changeable,
            notice = projectNotice,
            onPick = onPickProject,
        )
    }

    // A ready fix is the card's main action, so it goes right under the header.
    if (fixInstallable(run?.flowStatus ?: detail?.flowStatus)) {
        FixInstallCard(
            installRun = installRun,
            onInstall = onInstallFix,
            apkState = apkState,
            onOpenInstaller = onOpenInstaller,
        )
    }

    // What was seen on the device: the bug before the fix and the screen with the fix build.
    run?.device?.let { DeviceEvidenceSection(taskId, it, images, onRequestShot) }

    // ── Flow run ──────────────────────────────────────────────
    // Questions / plan / accept need an answer: up here, not folded, not under long text.
    runNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.error) }
    if (runActions != null && isConnected && run?.canStartFix == true) {
        StartFixCard(runActions, initialAutopilot = remember { reportAutopilot.isEnabled() }, error = runNotice)
    }
    // Opened from a decision notification: scroll to the gate card (or to the chat), not the report.
    val runAnchor = remember { BringIntoViewRequester() }
    if (run != null && runActions != null) {
        var focused by remember { mutableStateOf(false) }
        LaunchedEffect(focusRun, run.waiting != null) {
            if (focusRun && !focused) {
                focused = true
                runAnchor.bringIntoView()
            }
        }
        run.waiting?.let { waiting ->
            Column(Modifier.bringIntoViewRequester(runAnchor)) { FlowWaitingSection(waiting, runActions) }
        }
    }

    if (r != null) {
        CollapsibleSection(key = "report", title = Strings.reportSectionTitle, initiallyOpen = true) {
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
    }

    // ── Inspector status ────────────────────────────────────────────
    CollapsibleSection(key = "analysis", title = Strings.inspectorStatusTitle, initiallyOpen = true) {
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

    // Manager messages last in the scroll, right above the pinned composer they belong to.
    if (run != null && runActions != null) {
        Column(
            Modifier.then(if (run.waiting == null) Modifier.bringIntoViewRequester(runAnchor) else Modifier),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { ManagerMessages(run, runActions) }
    }
}

/** "Project: <name | Not determined>" with a dropdown while no run has started, else a read-only reason. */
@Composable
private fun ProjectRow(
    name: String?,
    projects: List<ProjectRef>,
    editable: Boolean,
    locked: Boolean,
    notice: String?,
    onPick: (ProjectRef) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${Strings.projectLabel}: ${name?.takeIf { it.isNotBlank() } ?: Strings.projectNotDetermined}",
                style = MaterialTheme.typography.bodyMedium,
                color = SnapbugColors.textSecondary,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (editable && projects.isNotEmpty()) {
                Box {
                    TextButton(onClick = { open = true }) {
                        Text(Strings.projectChange)
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        projects.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(p.label) },
                                onClick = {
                                    open = false
                                    onPick(p)
                                },
                            )
                        }
                    }
                }
            }
        }
        if (locked) {
            Text(
                Strings.projectLocked,
                style = MaterialTheme.typography.bodySmall,
                color = SnapbugColors.textSecondary,
            )
        }
        notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.error) }
    }
}

/** A card whose body folds under its title; the open state survives rotation. */
@Composable
private fun CollapsibleSection(
    key: String,
    title: String,
    initiallyOpen: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable(key) { mutableStateOf(initiallyOpen) }
    val shape = RoundedCornerShape(SnapbugSdkRadii.card)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(SnapbugColors.surfaceContainer),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(
                if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (open) Strings.a11yCollapse else Strings.a11yExpand,
                tint = SnapbugColors.textSecondary,
            )
        }
        if (open) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { content() }
        }
    }
}

@Composable
private fun InspectorDetailSection(d: TaskDetail) {
    FlowStageBadge(stage = flowStage(d.flowStatus))
    d.title?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
    if (d.description.isNotBlank()) Text(d.description, style = MaterialTheme.typography.bodyMedium)
    // What was said by voice, the steps and the analysis QA notes.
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
    // The analysis log is not here: it is the pinned strip at the bottom of the screen.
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

