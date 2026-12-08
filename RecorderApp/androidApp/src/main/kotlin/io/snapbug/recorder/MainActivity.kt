package io.snapbug.recorder


import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import io.snapbug.annotation.Annotation
import io.snapbug.annotation.AnnotationData
import io.snapbug.annotation.ToolChip
import io.snapbug.annotation.toAnnotationData
import io.snapbug.recorder.annotation.rememberRecorderAnnotationStrings
import io.github.jan.supabase.auth.handleDeeplinks
import io.snapbug.recorder.auth.SupabaseAuth
import io.snapbug.recorder.connection.RecorderSdkConnection
import io.snapbug.recorder.connection.RelayEnvironment
import io.snapbug.recorder.platform.markFirstScreenshot
import io.snapbug.sdk.debugfeedback.platform.ShareManager
import io.snapbug.sdk.SnapbugContext
import io.snapbug.recorder.video.VideoFlowScreen
import io.snapbug.sdk.debugfeedback.SnapbugReports
import io.snapbug.sdk.debugfeedback.issues.IssuesScreen
import io.snapbug.recorder.overlay.RecorderBubbleService
import io.snapbug.recorder.annotation.rememberAnnotationDoneLabel
import io.snapbug.recorder.theme.RecorderTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val TAG = "MainActivity"

class MainActivity : ComponentActivity() {

    private lateinit var shareManager: ShareManager
    private val mainScope = CoroutineScope(Dispatchers.Main)
    private val sdkConnection by lazy { RecorderSdkConnection(SnapbugContext(applicationContext)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        shareManager = ShareManager(this)
        SupabaseAuth.clientOrNull(RelayEnvironment.current)?.handleDeeplinks(intent)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        SupabaseAuth.clientOrNull(RelayEnvironment.current)?.handleDeeplinks(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val screenshotBytes = intent.getByteArrayExtra(RecorderBubbleService.EXTRA_SCREENSHOT_BYTES)
        val videoPath = intent.getStringExtra(RecorderBubbleService.EXTRA_VIDEO_PATH)

        when {
            screenshotBytes != null -> {
                intent.removeExtra(RecorderBubbleService.EXTRA_SCREENSHOT_BYTES)
                showAnnotationEditor(screenshotBytes)
            }
            videoPath != null -> {
                intent.removeExtra(RecorderBubbleService.EXTRA_VIDEO_PATH)
                showVideoFlow(videoPath)
            }
            else -> showHome()
        }
    }

    private fun showAnnotationEditor(screenshotBytes: ByteArray) {
        setContent {
            val bitmap = BitmapFactory.decodeByteArray(screenshotBytes, 0, screenshotBytes.size)
            val imageBitmap = bitmap.asImageBitmap()
            io.snapbug.annotation.AnnotationScreen(
                imageBitmap = imageBitmap,
                strings = rememberRecorderAnnotationStrings(),
                showArrowLabelDialog = true,
                colors = io.snapbug.annotation.AnnotationColorScheme.light(),
                bottomBar = { annotations ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Spacer(Modifier.weight(1f))
                        ToolChip(
                            text = rememberAnnotationDoneLabel(),
                            isActive = true,
                        ) {
                            val description = annotations.mapNotNull { ann ->
                                when (ann) {
                                    is Annotation.Arrow -> ann.label
                                    is Annotation.TextLabel -> ann.text
                                    else -> null
                                }
                            }.filter { it.isNotBlank() }.joinToString("\n").ifBlank { null }

                            val annotationData = annotations.mapIndexed { index, ann ->
                                ann.toAnnotationData(
                                    imageWidth = imageBitmap.width.toFloat(),
                                    imageHeight = imageBitmap.height.toFloat(),
                                    id = "ann-$index",
                                )
                            }

                            saveToIssues(
                                screenshots = listOf(screenshotBytes),
                                description = description,
                                audioPath = null,
                                annotations = annotationData,
                                imageWidth = imageBitmap.width,
                                imageHeight = imageBitmap.height,
                            )
                            showHome()
                        }
                    }
                },
                onDismiss = { showHome() },
            )
        }
    }

    /**
     * Отчёт всегда сохраняется пакетом в хранилище SDK — с подключением или без: очередь SDK
     * отправит его, когда инспектор будет на связи, а экран «Issues» покажет его сразу.
     * [annotations] — разметка первой картинки, нормализованная; [imageWidth]×[imageHeight] —
     * размер этой картинки.
     */
    private fun saveToIssues(
        screenshots: List<ByteArray>,
        description: String?,
        audioPath: String?,
        annotations: List<AnnotationData> = emptyList(),
        imageWidth: Int = 0,
        imageHeight: Int = 0,
        videoPath: String? = null,
    ) {
        val appContext = applicationContext
        // До launch: вызывающий сразу делает showHome(), и главный экран должен уже видеть отметку.
        markFirstScreenshot(appContext)
        mainScope.launch {
            Log.d(
                TAG,
                "saveToIssues(screenshots=${screenshots.size}, hasDescription=${!description.isNullOrBlank()}, hasAudio=${audioPath != null}, hasVideo=${videoPath != null}, annotations=${annotations.size})"
            )
            val result = sdkConnection.sendBugReport(
                screenshots = screenshots,
                description = description,
                audioPath = audioPath,
                annotations = annotations,
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                videoPath = videoPath,
            )
            val message = when (result) {
                is SnapbugReports.Result.Saved ->
                    if (sdkConnection.isConnected()) R.string.report_saved_sending else R.string.report_saved_offline
                is SnapbugReports.Result.Failed -> {
                    // Причина — сырой текст исключения: только в лог, пользователю — своя строка.
                    Log.e(TAG, "Report not saved: ${result.reason}")
                    R.string.report_save_failed
                }
            }
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    /** Размер картинки по заголовку, без декодирования пикселей; `0 to 0`, если не читается. */
    private fun imageSizeOf(bytes: ByteArray): Pair<Int, Int> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        return bounds.outWidth.coerceAtLeast(0) to bounds.outHeight.coerceAtLeast(0)
    }

    private fun showVideoFlow(videoPath: String) {
        setContent {
            VideoFlowScreen(
                videoPath = videoPath,
                onDone = { path, description, annotatedFrames ->
                    // Every reviewed frame goes into the report, and so does the recording
                    // itself: the arrows live on the frames, but the spoken narration lives
                    // in the video's audio track and is what the inspector transcribes.
                    // Кадры уже с нарисованной разметкой. Без выбранных кадров отчёт всё равно
                    // сохраняется: запись с озвучкой — самостоятельная часть отчёта.
                    saveToIssues(
                        screenshots = annotatedFrames,
                        description = description,
                        audioPath = null,
                        videoPath = path,
                    )
                    showHome()
                },
                onDismiss = { showHome() },
            )
        }
    }

    private fun showIssues() {
        setContent {
            RecorderTheme {
                // «Поделиться» отчётом и скриншотом экран SDK делает сам, через свой провайдер файлов.
                IssuesScreen(onBack = { showHome() })
            }
        }
    }

    private fun showHome() {
        setContent {
            App(
                onAnnotationDone = { imageBytes, description, audioPath, annotations ->
                    val (width, height) = imageSizeOf(imageBytes)
                    saveToIssues(
                        screenshots = listOf(imageBytes),
                        description = description,
                        audioPath = audioPath,
                        annotations = annotations,
                        imageWidth = width,
                        imageHeight = height,
                    )
                },
                onShareVideo = { bytes ->
                    // Подпись под видео в мессенджере: каждое отправленное видео ведёт на snapbug.ai/get.
                    shareManager.share(
                        bytes,
                        "recorder_${System.currentTimeMillis()}.mp4",
                        "video/mp4",
                        text = getString(R.string.share_video_caption),
                    )
                },
                onOpenIssues = { showIssues() },
                connectionState = sdkConnection.state,
                onConnect = { info -> sdkConnection.connectWithInfo(info) },
                onDisconnect = { sdkConnection.disconnect() },
            )
        }
    }
}
