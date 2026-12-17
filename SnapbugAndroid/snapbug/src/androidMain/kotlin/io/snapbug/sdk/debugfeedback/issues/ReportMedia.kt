package io.snapbug.sdk.debugfeedback.issues

import android.media.MediaPlayer
import android.view.ViewGroup
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.snapbug.reportcore.StoredReport
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.sdk.debugfeedback.flow.FlowDeviceResult
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.reports.ReportsEngine
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.tokens.SnapbugColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "ReportMedia"
private val TILE = 88.dp

/** Report media on the task screen: a thumbnail in the strip; tapping opens it full screen or plays it. */
internal sealed interface ReportMedia {
    data class Screenshot(val index: Int) : ReportMedia
    data object Video : ReportMedia
    /** A voice note ([mark] = null) or the voice of an annotation mark. */
    data class Voice(val path: String, val mark: Int?) : ReportMedia
}

/** What the report package contains, from the manifest file list, ordered "screenshots, video, voice". */
internal fun reportMediaOf(report: StoredReport): List<ReportMedia> {
    val paths = report.manifest?.files.orEmpty().map { it.path }
    val shots = paths.mapNotNull { PackagePaths.screenshotIndex(it) }.distinct().sorted().map { ReportMedia.Screenshot(it) }
    val video = listOfNotNull(ReportMedia.Video.takeIf { PackagePaths.VIDEO in paths })
    val voice = listOfNotNull(ReportMedia.Voice(PackagePaths.AUDIO, null).takeIf { PackagePaths.AUDIO in paths }) +
        paths.mapNotNull { p -> PackagePaths.voiceClipIndex(p)?.let { ReportMedia.Voice(p, it + 1) } }.sortedBy { it.mark }
    return shots + video + voice
}

/** Reads media from the package: images of the needed size and files for the player (in the app cache). */
internal class ReportMediaSource(private val engine: ReportsEngine, private val report: StoredReport, private val cacheDir: File) {

    suspend fun image(index: Int, maxWidthPx: Int): ImageBitmap? =
        loadReportImage(engine, report, maxWidthPx, index)?.asImageBitmap()

    suspend fun videoThumb(maxWidthPx: Int): ImageBitmap? {
        val bytes = engine.readEntry(report.reportId, PackagePaths.THUMBNAIL) ?: return null
        return withContext(Dispatchers.Default) { decodeSampledBitmap(bytes, maxWidthPx)?.asImageBitmap() }
    }

    /** Android players read a file, not bytes: the package entry is copied to the cache once per report. */
    suspend fun file(path: String): File? = withContext(Dispatchers.IO) {
        val out = File(cacheDir, "snapbug-media/${report.reportId}/$path")
        if (out.isFile && out.length() > 0) return@withContext out
        val bytes = engine.readEntry(report.reportId, path) ?: return@withContext null
        runCatching { out.parentFile?.mkdirs(); out.writeBytes(bytes); out }
            .onFailure { logError(TAG, "cache $path failed", it) }.getOrNull()
    }
}

/**
 * A thumbnail strip: a screenshot opens full screen, a video in the player,
 * voice plays right from the tile. [first] is the already loaded first image (the screen loads it itself).
 */
@Composable
internal fun ReportMediaStrip(media: List<ReportMedia>, source: ReportMediaSource?, first: ImageBitmap?) {
    if (media.isEmpty() && first == null) return
    val items = media.ifEmpty { listOf(ReportMedia.Screenshot(0)) }
    var opened by remember { mutableStateOf<ReportMedia?>(null) }
    val player = rememberVoicePlayer()
    val scope = rememberCoroutineScope()
    val thumbPx = with(LocalDensity.current) { (TILE * 2).roundToPx() }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            when (item) {
                is ReportMedia.Screenshot -> {
                    val thumb by produceState(if (item.index == 0) first else null, source, item) {
                        if (value == null) value = source?.image(item.index, thumbPx)
                    }
                    Tile(onClick = { opened = item }) { ThumbImage(thumb) }
                }
                ReportMedia.Video -> {
                    val thumb by produceState<ImageBitmap?>(null, source) { value = source?.videoThumb(thumbPx) }
                    Tile(onClick = { opened = item }) {
                        ThumbImage(thumb)
                        PlayBadge()
                    }
                }
                is ReportMedia.Voice -> {
                    val playing = player.playing == item.path
                    Tile(onClick = {
                        scope.launch { if (playing) player.stop() else source?.file(item.path)?.let { player.play(item.path, it) } }
                    }) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                if (playing) Icons.Filled.Close else Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = SnapbugColors.accent,
                            )
                            Text(
                                if (item.mark == null) Strings.mediaVoice else Strings.mediaVoiceMark(item.mark),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }
    }
    when (val o = opened) {
        is ReportMedia.Screenshot -> FullscreenImage(o, source, if (o.index == 0) first else null) { opened = null }
        ReportMedia.Video -> FullscreenVideo(source) { opened = null }
        else -> Unit
    }
}

/**
 * On-device stages of a fix run: the bug before the fix and the same screen with the fix build, as
 * thumbnails. Images are requested on demand ([onRequestShot]) and arrive in [images] under `taskId:ref`.
 */
@Composable
internal fun DeviceEvidenceSection(
    taskId: String,
    results: List<FlowDeviceResult>,
    images: Map<String, ByteArray>,
    onRequestShot: (String) -> Unit,
) {
    val shown = results.filter { it.verdict != "skipped" }
    if (shown.isEmpty()) return
    var opened by remember { mutableStateOf<Pair<String, String>?>(null) }
    val thumbPx = with(LocalDensity.current) { (TILE * 2).roundToPx() }
    shown.forEach { r ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val title = if (r.kind == "verify") Strings.deviceVerifyTitle else Strings.deviceReproTitle
            Text("$title · ${Strings.deviceVerdict(r.verdict)}", style = MaterialTheme.typography.titleSmall)
            r.reason?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (r.shots.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    r.shots.forEachIndexed { i, caption ->
                        val ref = r.shotRef(i)
                        val bytes = images["$taskId:$ref"]
                        LaunchedEffect(taskId, ref) { if (bytes == null) onRequestShot(ref) }
                        val thumb = remember(bytes) { bytes?.let { decodeSampledBitmap(it, thumbPx)?.asImageBitmap() } }
                        Tile(onClick = { if (bytes != null) opened = ref to caption }) { ThumbImage(thumb) }
                    }
                }
            }
        }
    }
    opened?.let { (ref, caption) ->
        val img = remember(ref) { images["$taskId:$ref"]?.let { decodeSampledBitmap(it, 0)?.asImageBitmap() } }
        FullscreenFrame(onClose = { opened = null }) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                img?.let { Image(it, contentDescription = caption, modifier = Modifier.fillMaxWidth().weight(1f, fill = false), contentScale = ContentScale.Fit) }
                if (caption.isNotBlank()) Text(caption, color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            }
        }
    }
}

@Composable
private fun Tile(onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(SnapbugSdkRadii.card / 2)
    Box(
        Modifier.size(TILE).clip(shape).background(SnapbugColors.surfaceContainer)
            .border(1.dp, SnapbugColors.outlineVariant, shape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun ThumbImage(img: ImageBitmap?) {
    if (img == null) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
    else Image(img, contentDescription = Strings.a11yAttachedScreenshot, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

@Composable
private fun PlayBadge() {
    Box(Modifier.size(32.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White)
    }
}

@Composable
private fun FullscreenFrame(onClose: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            content()
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                Icon(Icons.Filled.Close, contentDescription = Strings.a11yBack, tint = Color.White)
            }
        }
    }
}

@Composable
private fun FullscreenImage(shot: ReportMedia.Screenshot, source: ReportMediaSource?, fallback: ImageBitmap?, onClose: () -> Unit) {
    val widthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    val img by produceState(fallback, source, shot) { source?.image(shot.index, widthPx)?.let { value = it } }
    FullscreenFrame(onClose) {
        Box(Modifier.fillMaxSize().clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            img?.let { Image(it, contentDescription = Strings.a11yAttachedScreenshot, modifier = Modifier.fillMaxWidth(), contentScale = ContentScale.Fit) }
                ?: CircularProgressIndicator()
        }
    }
}

@Composable
private fun FullscreenVideo(source: ReportMediaSource?, onClose: () -> Unit) {
    val file by produceState<File?>(null, source) { value = source?.file(PackagePaths.VIDEO) }
    FullscreenFrame(onClose) {
        val f = file
        if (f == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        } else {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                        setVideoPath(f.absolutePath)
                        setOnPreparedListener { start() }
                    }
                },
                onRelease = { it.stopPlayback() },
                modifier = Modifier.fillMaxWidth().height(LocalConfiguration.current.screenHeightDp.dp).align(Alignment.Center),
            )
        }
    }
}

/** One voice at a time: a new tile stops the previous one, leaving the screen stops all. */
private class VoicePlayer {
    var playing by mutableStateOf<String?>(null)
        private set
    private var player: MediaPlayer? = null

    fun play(key: String, file: File) {
        stop()
        player = runCatching {
            MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener { stop() }
                prepare()
                start()
            }
        }.onFailure { logError(TAG, "voice playback failed", it) }.getOrNull()
        playing = if (player != null) key else null
    }

    fun stop() {
        player?.runCatching { release() }
        player = null
        playing = null
    }
}

@Composable
private fun rememberVoicePlayer(): VoicePlayer {
    val p = remember { VoicePlayer() }
    DisposableEffect(p) { onDispose { p.stop() } }
    return p
}
