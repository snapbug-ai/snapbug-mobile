package io.snapbug.sdk.debugfeedback.builds

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.theme.SnapbugNeutralButton
import io.snapbug.sdk.debugfeedback.theme.SnapbugPrimaryButton
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkStatusPill
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkMonoFamily
import io.snapbug.sdk.plugins.debugfeedback.BuildData
import io.snapbug.sdk.plugins.debugfeedback.BuildDetailData
import io.snapbug.tokens.SnapbugColors

@Composable
internal fun BuildsScreen(onBack: () -> Unit) {
    val plugin = remember {
        runCatching { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) }.getOrNull()
    }

    if (plugin == null) {
        NoPluginScreen(onBack)
        return
    }

    val builds by plugin.builds.collectAsState()
    val selectedBuild by plugin.selectedBuild.collectAsState()

    // Request builds on first open
    LaunchedEffect(Unit) { plugin.requestBuilds() }

    BuildsContent(
        builds = builds,
        selectedBuild = selectedBuild,
        onBack = onBack,
        onBuildClick = { id -> plugin.requestBuildDetail(id) },
        onRefresh = { plugin.requestBuilds() },
        onCloseDetail = { plugin.clearSelectedBuild() },
        onBuildApk = { id -> plugin.requestBuildApk(id) },
    )
}

/**
 * Stateless body of [BuildsScreen] once the plugin is there: the list ([builds] `null` — still
 * waiting for the desktop, empty — no builds) or, with [selectedBuild], its detail. The
 * no-plugin state is [NoPluginScreen].
 */
@Composable
internal fun BuildsContent(
    builds: List<BuildData>?,
    selectedBuild: BuildDetailData?,
    onBack: () -> Unit,
    onBuildClick: (String) -> Unit,
    onRefresh: () -> Unit,
    onCloseDetail: () -> Unit,
    onBuildApk: (String) -> Unit,
) {
    AnimatedContent(targetState = selectedBuild, label = "builds_nav") { detail ->
        if (detail != null) {
            BuildDetailScreen(
                detail = detail,
                onBack = onCloseDetail,
                onBuildApk = { onBuildApk(detail.id) },
            )
        } else {
            BuildListScreen(
                builds = builds,
                onBuildClick = onBuildClick,
                onRefresh = onRefresh,
                onBack = onBack,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoPluginScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(Strings.builds) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = Strings.a11yBack)
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = Strings.notInitialized,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BuildListScreen(
    builds: List<BuildData>?,
    onBuildClick: (String) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(Strings.builds) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = Strings.a11yBack)
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = Strings.a11yRefresh)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        when {
            builds == null -> {
                // Not loaded yet — waiting for Desktop response
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = Strings.connectingDesktop,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            builds.isEmpty() -> {
                // Response received but no builds
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = Strings.noBuilds,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = Strings.noBuildsHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items = builds, key = { it.id }) { build ->
                        BuildCard(build = build, onClick = { onBuildClick(build.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun BuildCard(build: BuildData, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = build.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                StatusBadge(status = build.status)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${build.timestamp}  •  ${build.branch}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = build.preview,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StatusBadge(status: String) {
    val dot = when (status.uppercase()) {
        "SUCCESS" -> SnapbugColors.statusSent
        "FAILED" -> SnapbugColors.statusDisconnected
        "RUNNING", "BUILDING" -> SnapbugColors.accent
        "PENDING" -> SnapbugColors.statusLocal
        "CANCELLED" -> SnapbugColors.statusLocal
        else -> SnapbugColors.statusLocal
    }
    SnapbugSdkStatusPill(
        text = status.lowercase().replaceFirstChar { it.uppercase() },
        dotColor = dot,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BuildDetailScreen(
    detail: BuildDetailData,
    onBack: () -> Unit,
    onBuildApk: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(detail.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = Strings.a11yBack)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Status + metadata
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(status = detail.status)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = detail.timestamp,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Info rows
            InfoRow(label = Strings.buildBranch, value = detail.branch)
            detail.commitHash?.let { InfoRow(label = Strings.buildCommit, value = it) }
            detail.duration?.let { InfoRow(label = Strings.buildDuration, value = it) }

            // Download / Build button
            val url = detail.artifactUrl
            if (url != null && detail.status.uppercase() == "SUCCESS") {
                DownloadInstallButton(
                    artifactUrl = url,
                    fileName = "${detail.title.replace(" ", "_")}.apk",
                )
            } else {
                var isBuilding by remember { mutableStateOf(false) }
                SnapbugNeutralButton(
                    onClick = {
                        isBuilding = true
                        onBuildApk()
                    },
                    enabled = !isBuilding,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isBuilding) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(Strings.buildingApk)
                    } else {
                        Text(Strings.buildApk)
                    }
                }
            }

            // Changelog
            detail.changelog?.let { changelog ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = Strings.changelog,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = changelog,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Default,
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row {
        Text(
            text = "$label: ",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = SnapbugSdkMonoFamily,
        )
    }
}

@Composable
private fun DownloadInstallButton(artifactUrl: String, fileName: String) {
    val context = LocalContext.current
    var downloadId by remember { mutableStateOf<Long?>(null) }

    // Listen for download completion to trigger install
    downloadId?.let { id ->
        DisposableEffect(id) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val completedId = intent.getLongExtra(
                        DownloadManager.EXTRA_DOWNLOAD_ID, -1,
                    )
                    if (completedId == id) {
                        installDownloadedApk(ctx, id)
                        downloadId = null
                    }
                }
            }
            val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            onDispose { context.unregisterReceiver(receiver) }
        }
    }

    SnapbugPrimaryButton(
        onClick = {
            downloadId = startDownload(context, artifactUrl, fileName)
            Toast.makeText(context, Strings.downloadingFile(fileName), Toast.LENGTH_SHORT).show()
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(Strings.downloadInstall)
    }
}

private fun startDownload(context: Context, url: String, fileName: String): Long {
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val request = DownloadManager.Request(Uri.parse(url))
        .setTitle(fileName)
        .setDescription(Strings.downloadingBuild)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
    return dm.enqueue(request)
}

private fun installDownloadedApk(context: Context, downloadId: Long) {
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val uri = dm.getUriForDownloadedFile(downloadId)
    if (uri == null) {
        Toast.makeText(context, Strings.downloadFailed, Toast.LENGTH_SHORT).show()
        return
    }
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}
