package io.snapbug.sdk.debugfeedback.issues

import androidx.compose.runtime.mutableStateMapOf
import io.snapbug.sdk.Protocol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.snapbug.sdk.R
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.platform.ShareManager
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkStatusPill
import io.snapbug.reportcore.ReportListing
import io.snapbug.sdk.debugfeedback.reports.ReportsEngine
import io.snapbug.sdk.debugfeedback.reports.ReportsRuntime
import io.snapbug.reportcore.StoredReport
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import io.snapbug.sdk.plugins.debugfeedback.TaskSummary
import io.snapbug.tokens.SnapbugColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * List of reports on the device: `.snapbug` packages from [ReportsRuntime]. The screen sends nothing
 * itself: "Send" triggers a queue pass ([ReportsEngine.resend]), statuses are written
 * by the queue, the list updates from [ReportsEngine.listing]. SDK not started: the list is empty.
 *
 * The screen handles "Share" itself, via the SDK file provider ([ShareManager]): "Share
 * report" is the whole package as an `sb_*.zip` file (after confirmation: it holds the original screenshots and
 * data), "Share screenshot" is the image without revealing blurred areas ([shareableScreenshotPath]).
 * The host doesn't need to pass anything.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IssuesScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val shareManager = remember(context) { ShareManager(context) }
    val plugin = remember {
        runCatching { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) }.getOrNull()
    }
    // The report for which the "Share report" confirmation is open; `null` means no dialog.
    var confirmShareOf by remember { mutableStateOf<StoredReport?>(null) }
    // Copying a package of up to 1 GiB takes seconds. While it runs, a new share is ignored: otherwise
    // a second call would wipe the copies directory under the first, which would then hand out a deleted file.
    var shareInProgress by remember { mutableStateOf(false) }
    fun launchShare(block: suspend () -> Unit) {
        if (shareInProgress) return
        shareInProgress = true
        scope.launch {
            try {
                block()
            } finally {
                shareInProgress = false
            }
        }
    }
    // Not remember: the runtime may start while the screen is open.
    val engine = ReportsRuntime.engineState.collectAsState().value
    val listingFlow = remember(engine) { engine?.listing ?: MutableStateFlow<ReportListing?>(null) }
    val listing by listingFlow.collectAsState()
    val reports = listing?.reports.orEmpty()
    // The list re-reads itself after every change; this is for the case when storage
    // changed without the engine (e.g. files deleted externally) while the screen was closed.
    LaunchedEffect(engine) { engine?.refresh() }

    // Header dot and send button. The runtime flow, not `Snapbug.instance` at the moment the screen
    // opened: the SDK may start or change while the screen is open.
    val connectionState by ReportsRuntime.connectionState
        .collectAsState(initial = SnapbugConnectionState.Disconnected)
    val isConnected = connectionState is SnapbugConnectionState.Connected
    // Fix-run stage for delivered reports, from the inspector task list; requested
    // again on every (re)connect.
    LaunchedEffect(isConnected) { if (isConnected) plugin?.requestTasks() }
    val tasks by (plugin?.tasks ?: MutableStateFlow<List<TaskSummary>?>(null)).collectAsState()
    // Live stages on top of the list: the desktop pushes runUpdate to devices that opened the list (listTasks subscribes).
    val liveStatuses = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(plugin) {
        plugin?.flowEvents?.collect { event ->
            if (event.method != Protocol.ToDevice.DebugFeedback.Method.RunUpdate) return@collect
            val body = runCatching { Json.parseToJsonElement(event.body).jsonObject }.getOrNull() ?: return@collect
            val taskId = body["taskId"]?.jsonPrimitive?.contentOrNull ?: return@collect
            body["flowStatus"]?.jsonPrimitive?.contentOrNull?.let { liveStatuses[taskId] = it }
        }
    }
    val flowStatuses = tasks.orEmpty().associate { it.id to it.flowStatus } + liveStatuses
    // Title from the inspector: video and voice notes have no text of their own, without it the row would say "Video".
    val titles = tasks.orEmpty().mapNotNull { t -> t.title?.takeIf { it.isNotBlank() }?.let { t.id to it } }.toMap()
    // Own runs awaiting a decision (questions, plan, acceptance): a red badge on the task.
    val waitingDecisions by io.snapbug.sdk.debugfeedback.flow.FlowDecisions.pending.collectAsState()

    IssuesContent(
        reports = reports,
        hasEngine = engine != null,
        lowSpaceWithPending = listing?.lowSpaceWithPending == true,
        connectionState = connectionState,
        shareInProgress = shareInProgress,
        flowStatuses = flowStatuses,
        titles = titles,
        waitingDecisions = waitingDecisions,
        onBack = onBack,
        onOpen = { report -> TaskDetailActivity.launch(context, report.reportId) },
        onShareReport = { report -> confirmShareOf = report },
        onShareScreenshot = { report, sharePath ->
            if (engine != null) {
                launchShare { shareScreenshot(context, shareManager, engine, report.reportId, sharePath) }
            }
        },
        // Report already pending: no rebuild, just a queue pass.
        onSend = { report -> engine?.resend(report.reportId) },
        // false for a report that went into sending between the frame and the tap;
        // the list will show "sending", nothing to delete.
        onDelete = { report -> scope.launch { engine?.delete(report.reportId) } },
    )

    val pendingShare = confirmShareOf
    if (pendingShare != null && engine != null) {
        AlertDialog(
            onDismissRequest = { confirmShareOf = null },
            title = { Text(Strings.issuesShareReportConfirmTitle) },
            text = { Text(packageShareWarning(pendingShare)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmShareOf = null
                    launchShare { sharePackage(context, shareManager, engine, pendingShare.reportId) }
                }) { Text(Strings.issuesShare) }
            },
            dismissButton = {
                TextButton(onClick = { confirmShareOf = null }) { Text(Strings.cancel) }
            },
        )
    }
}

/**
 * Stateless body of [IssuesScreen]: everything it shows comes in as arguments, every action goes
 * out as a callback. The wrapper owns the report engine, the connection flow and the share
 * plumbing; this function is what the screenshot tests render with fixtures.
 *
 * [hasEngine] — the reports runtime is up (`ReportsRuntime.engineState` non-null); without it the
 * list is empty whatever [reports] holds.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IssuesContent(
    reports: List<StoredReport>,
    hasEngine: Boolean,
    lowSpaceWithPending: Boolean,
    connectionState: SnapbugConnectionState,
    shareInProgress: Boolean,
    flowStatuses: Map<String, String?> = emptyMap(),
    titles: Map<String, String> = emptyMap(),
    waitingDecisions: Set<String> = emptySet(),
    onBack: () -> Unit,
    onOpen: (StoredReport) -> Unit,
    onShareReport: (StoredReport) -> Unit,
    onShareScreenshot: (report: StoredReport, sharePath: String) -> Unit,
    onSend: (StoredReport) -> Unit,
    onDelete: (StoredReport) -> Unit,
) {
    val isConnected = connectionState is SnapbugConnectionState.Connected

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(Strings.issuesTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = Strings.a11yBack)
                    }
                },
                actions = {
                    ConnectionStatusDot(
                        connectionState = connectionState,
                        modifier = Modifier.padding(end = 16.dp),
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        modifier = Modifier.systemBarsPadding(),
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (shareInProgress) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (lowSpaceWithPending) {
                LowSpaceBanner(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
            if (reports.isEmpty() || !hasEngine) {
                EmptyIssues()
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(reports, key = { it.reportId }) { report ->
                        val actions = shareActions(report)
                        // The rendered copy, or the original without it, only if the report has no
                        // blur: otherwise what the user hid would leak out.
                        val sharePath = shareableScreenshotPath(report)
                        IssueListItem(
                            report = report,
                            isConnected = isConnected,
                            flowStatus = flowStatuses[report.reportId],
                            aiTitle = titles[report.reportId],
                            needsDecision = report.reportId in waitingDecisions,
                            onOpen = { onOpen(report) },
                            onShareReport = if (ReportShareAction.PACKAGE in actions) {
                                { onShareReport(report) }
                            } else {
                                null
                            },
                            onShareScreenshot = if (ReportShareAction.SCREENSHOT in actions && sharePath != null) {
                                { onShareScreenshot(report, sharePath) }
                            } else {
                                null
                            },
                            onSend = { onSend(report) },
                            onDelete = { onDelete(report) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Previous signature for hosts that passed their own share. [onShareReport] is ignored: the screen
 * shares by itself, via the SDK file provider. `= null` is kept for binary compatibility:
 * code compiled against the previous SDK calls the synthetic `$default` of exactly this signature. A call
 * `IssuesScreen(onBack = …)` still resolves to the main overload: Kotlin prefers the one
 * that needs no default values.
 */
@Deprecated(
    "IssuesScreen shares reports itself through the SDK file provider; onShareReport is ignored.",
    ReplaceWith("IssuesScreen(onBack)"),
)
@Suppress("UNUSED_PARAMETER")
@Composable
fun IssuesScreen(
    onBack: () -> Unit,
    onShareReport: ((imageBytes: ByteArray, fileName: String, mimeType: String) -> Unit)? = null,
) {
    IssuesScreen(onBack = onBack)
}

/**
 * "Share report": a copy of the package in `cacheDir/snapbug_share/` (streamed, on the engine's IO
 * dispatcher) and the system sheet with an `sb_*.zip` file ([sharedPackageFileName]). The package itself is never handed out: the queue
 * may delete it after delivery. If the copy fails (no space, report deleted), a message is shown.
 */
private suspend fun sharePackage(context: Context, shareManager: ShareManager, engine: ReportsEngine, reportId: String) {
    val copy = engine.copyPackageForShare(
        reportId,
        Path(ShareManager.shareDir(context).absolutePath),
        sharedPackageFileName(reportId),
    )
    if (copy == null) {
        showShareFailed(context)
        return
    }
    startShare(context) { shareManager.shareFile(File(copy.toString()), SHARED_PACKAGE_MIME_TYPE) }
}

/** "Share screenshot": writes package entry [entryPath] to a temp JPEG and opens the system sheet. */
private suspend fun shareScreenshot(
    context: Context,
    shareManager: ShareManager,
    engine: ReportsEngine,
    reportId: String,
    entryPath: String,
) {
    val bytes = engine.readEntry(reportId, entryPath)
    val file = bytes?.let {
        withContext(Dispatchers.IO) { runCatching { shareManager.writeShareFile(it, sharedScreenshotFileName(reportId)) }.getOrNull() }
    }
    if (file == null) {
        showShareFailed(context)
        return
    }
    startShare(context) { shareManager.shareFile(file, "image/jpeg") }
}

/** Failure to open the "Share" sheet (no receivers, file outside the provider directory) shows a message, not a crash. */
private inline fun startShare(context: Context, block: () -> Unit) {
    try {
        block()
    } catch (e: Exception) {
        SnapbugLogger.logError("IssuesScreen: share failed", e)
        showShareFailed(context)
    }
}

private fun showShareFailed(context: Context) {
    Toast.makeText(context, Strings.issuesShareFailed, Toast.LENGTH_LONG).show()
}


@Composable
private fun EmptyIssues() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = FolderOpenIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = Strings.issuesEmpty,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = Strings.issuesEmptyHint,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
    }
}

/** "Low space, unsent reports exist": new reports may evict older unsent ones. */
@Composable
private fun LowSpaceBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SnapbugSdkRadii.small))
            .background(SnapbugColors.statusLocalContainer)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Info,
            contentDescription = null,
            tint = SnapbugColors.statusLocal,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = Strings.issuesLowSpaceWithPending,
            style = MaterialTheme.typography.bodySmall,
            color = SnapbugColors.statusLocal,
        )
    }
}

@Composable
private fun IssueListItem(
    report: StoredReport,
    isConnected: Boolean,
    flowStatus: String?,
    aiTitle: String? = null,
    needsDecision: Boolean = false,
    onOpen: () -> Unit,
    onShareReport: (() -> Unit)?,
    onShareScreenshot: (() -> Unit)?,
    onSend: () -> Unit,
    onDelete: () -> Unit,
) {
    // The package is immutable: the report thumbnail never changes, it's decoded once per id, off
    // the main thread, downscaled to the cell size.
    val thumbnailPx = with(LocalDensity.current) { THUMBNAIL_SIZE.roundToPx() }
    val thumbnail by produceState<ImageBitmap?>(null, report.reportId) {
        val bytes = report.thumbnail ?: return@produceState
        value = withContext(Dispatchers.Default) {
            decodeSampledBitmap(bytes, thumbnailPx, thumbnailPx)?.asImageBitmap()
        }
    }
    val isVideo = isVideoReport(report)
    val badge = reportBadge(report)
    val sendEnabled = isConnected && canResend(report)

    val cardShape = RoundedCornerShape(SnapbugSdkRadii.card)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(2.dp, cardShape)
            .clip(cardShape)
            .clickable(onClick = onOpen)
            .background(SnapbugColors.surfaceContainerLowest)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Thumbnail; a run awaiting a decision gets a red corner badge, like a chat in a messenger.
        Box {
            Box(
                modifier = Modifier
                    .size(THUMBNAIL_SIZE)
                    .clip(RoundedCornerShape(SnapbugSdkRadii.extraSmall))
                    .background(SnapbugColors.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = thumbnail
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        painter = painterResource(if (isVideo) R.drawable.snapbug_ic_video else R.drawable.snapbug_ic_camera),
                        contentDescription = null, // the row title names the type
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            io.snapbug.sdk.debugfeedback.theme.SnapbugCountBadge(
                count = if (needsDecision) 1 else 0,
                modifier = Modifier.align(Alignment.BottomStart).offset(x = (-4).dp, y = 4.dp),
            )
        }
        Spacer(Modifier.width(12.dp))

        // Info: three lines — title, timestamp, badge (delivery or fix-run stage).
        // NOTE: the report carries no per-report screen name worth a title, so the title falls
        // back to the report type when there is no description.
        val typeLabel = if (isVideo) Strings.issueTypeVideo else Strings.issueTypeScreenshot
        val manifest = report.manifest
        // The inspector's AI title is shorter and clearer than the raw text, and video and voice have no text at all.
        val title = aiTitle ?: if (manifest == null) Strings.issuesUnreadable else manifest.description.ifBlank { typeLabel }
        // The badge gets its own line. Sharing a line with the timestamp, a wide localized badge
        // squeezed the date down to a couple of letters in a ~170dp column at 360dp; as a sibling
        // of the column it squeezed the title instead. On its own line neither is truncated.
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatTime(report.state.createdAtMs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.height(4.dp))
            if (showsFlowStage(report)) {
                FlowStageBadge(stage = flowStage(flowStatus))
            } else {
                DeliveryBadge(badge = badge)
            }
            badge.detail?.let { detail ->
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = SnapbugColors.error,
                    // The reason is the actionable part of a failed send: wrap instead of "…";
                    // ellipsis only past three lines.
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(4.dp))

        // Send to Desktop — the primary inline affordance. Only for a report the queue will
        // actually send: pending and readable.
        if (!report.isDamaged) {
            IconButton(
                onClick = onSend,
                enabled = sendEnabled,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = Strings.a11ySend,
                    tint = if (sendEnabled) {
                        STATUS_CONNECTED
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                    },
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        // Overflow — Share report / screenshot + Delete tucked away so the card row never crowds.
        Box {
            var menuExpanded by remember { mutableStateOf(false) }
            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = Strings.a11yMore,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                if (onShareReport != null) {
                    DropdownMenuItem(
                        text = { Text(Strings.issuesShareReport) },
                        leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onShareReport()
                        },
                    )
                }
                if (onShareScreenshot != null) {
                    DropdownMenuItem(
                        text = { Text(Strings.issuesShareScreenshot) },
                        leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onShareScreenshot()
                        },
                    )
                }
                // A report being sent can't be deleted: the queue is reading the package right now.
                DropdownMenuItem(
                    text = { Text(Strings.issuesDelete) },
                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                    enabled = canDelete(report),
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    },
                )
            }
        }
    }
}

private val THUMBNAIL_SIZE = 56.dp

private fun formatTime(epochMs: Long): String {
    val sdf = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
    return sdf.format(Date(epochMs))
}

// Unified status semantics (design tokens): connected green, reconnecting amber,
// disconnected red. Reused by the top-bar dot and send affordance.
private val STATUS_CONNECTED = SnapbugColors.statusConnected
private val STATUS_RECONNECTING = SnapbugColors.statusReconnecting
private val STATUS_DISCONNECTED = SnapbugColors.statusDisconnected

// Material "folder" glyph (24×24 viewport) built inline: the SDK ships only
// material-icons-core (no Icons.Filled.FolderOpen), so the empty-state icon is
// drawn from path data rather than pulling in material-icons-extended.
private const val FOLDER_ICON_PATH =
    "M10,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 " +
        "2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z"

private val FolderOpenIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "FolderOpen",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        addPath(
            pathData = PathParser().parsePathString(FOLDER_ICON_PATH).toNodes(),
            fill = SolidColor(Color.White),
        )
    }.build()
}

/** Small connection dot for the top bar, using unified status colors. */
@Composable
private fun ConnectionStatusDot(
    connectionState: SnapbugConnectionState,
    modifier: Modifier = Modifier,
) {
    val color = when (connectionState) {
        is SnapbugConnectionState.Connected -> STATUS_CONNECTED
        is SnapbugConnectionState.Connecting -> STATUS_RECONNECTING
        else -> STATUS_DISCONNECTED
    }
    Box(
        modifier = modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(color),
    )
}

/**
 * Delivery badge as a [SnapbugSdkStatusPill] (design tokens, graphite "one accent per
 * screen"): neutral `surfaceContainerHigh` background, `onSurfaceVariant` label, and a small
 * 6dp colored dot carrying the one semantic signal —
 *  - sent to Inspector → `statusSent` (green) dot
 *  - on device / sending → `statusLocal` (amber) dot
 *  - not sent after a failed attempt / damaged package → `error` dot
 */
@Composable
internal fun DeliveryBadge(
    badge: ReportBadge,
    modifier: Modifier = Modifier,
) {
    SnapbugSdkStatusPill(
        text = badge.label,
        modifier = modifier,
        dotColor = badgeDotColor(badge.kind),
    )
}

private fun badgeDotColor(kind: ReportBadgeKind): Color = when (kind) {
    ReportBadgeKind.SENT -> SnapbugColors.statusSent
    ReportBadgeKind.SENDING, ReportBadgeKind.ON_DEVICE -> SnapbugColors.statusLocal
    ReportBadgeKind.NOT_SENT, ReportBadgeKind.CORRUPT -> SnapbugColors.error
}

/**
 * Fix-run stage for a delivered report, the same [SnapbugSdkStatusPill] as
 * [DeliveryBadge]: the dot carries one signal, its color depends on the stage ([flowStageDotColor]).
 */
@Composable
internal fun FlowStageBadge(
    stage: FlowStage,
    modifier: Modifier = Modifier,
) {
    SnapbugSdkStatusPill(
        text = flowStageLabel(stage),
        modifier = modifier,
        dotColor = flowStageDotColor(stage),
    )
}

// SnapbugColors has no standalone `onSurfaceVariant` token; the overlay theme maps Material's
// onSurfaceVariant to `textSecondary` (see SnapbugSdkTheme.kt) — same value, same intent here.
private fun flowStageDotColor(stage: FlowStage): Color = when (stage) {
    FlowStage.DONE -> SnapbugColors.statusSent
    FlowStage.INBOX, FlowStage.IN_PROGRESS -> SnapbugColors.statusLocal
    // The screen's only accent: where the person has to act.
    FlowStage.WAITING -> SnapbugColors.accent
    FlowStage.STOPPED -> SnapbugColors.error
    FlowStage.CANCELLED, FlowStage.DISMISSED, FlowStage.SENT -> SnapbugColors.textSecondary
}
