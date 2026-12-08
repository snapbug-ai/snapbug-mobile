package io.snapbug.sdk.lite

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import io.snapbug.annotation.Annotation
import io.snapbug.annotation.editorColors
import io.snapbug.annotation.AnnotationScreen
import io.snapbug.annotation.AnnotationScreenStrings
import io.snapbug.annotation.ReportSheet
import io.snapbug.annotation.ReportSheetStrings
import io.snapbug.annotation.drawAnnotations
import io.snapbug.annotation.toAnnotationData
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.ManifestGeometry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

private const val TAG = "SnapbugLite"

/** Fallback quality when a PNG-encoded package is too big to send — see `LiteReportActivity.sendReport`. */
private const val JPEG_FALLBACK_QUALITY = 85

/** Width of the sheet's annotated preview: ~92 dp at up to xxxhdpi. */
private const val THUMBNAIL_WIDTH_PX = 400

/**
 * The entire `snapbug-lite` reporting UI: a transparent window with the shared [ReportSheet]
 * (thumbnail of the screenshot, a description field, Send — lite passes none of the full SDK's
 * extra slots) over the app, and the shared [AnnotationScreen]
 * as an optional second step behind the thumbnail (Done keeps the marks, ✕/Back drops that edit).
 * Opened only via [launch] (from [LiteController.report]) or by the system recreating it after
 * process death — never constructed directly.
 *
 * Deliberately internal/exported=false (see the module's `AndroidManifest.xml` and
 * `LiteManifestGuardTest`) — nothing outside this app process ever starts it.
 */
internal class LiteReportActivity : ComponentActivity() {

    /** The temporary PNG [LiteController.report] wrote to `cacheDir`. Deleted once nothing will
     *  read it again: after a successful send (see [sendReport]) or on dismiss/cancel without
     *  sending (see `onDismiss` below) — never on `onDestroy`, which can fire while a send that
     *  still needs the decoded [Bitmap] is in flight (see [LiteController.launchInProcessScope]). */
    private var screenshotFile: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Process death: the system can recreate this activity (task resumed from recents)
        // in a fresh process where nothing has called Snapbug.start() yet.
        if (!LiteController.ensureStartedForProcessDeath(applicationContext)) {
            Log.w(TAG, "LiteReportActivity: snapbug-lite could not be started; closing")
            finish()
            return
        }

        val reportId = intent.getStringExtra(EXTRA_REPORT_ID)
        val path = intent.getStringExtra(EXTRA_PATH)
        val screen = intent.getStringExtra(EXTRA_SCREEN)
        val file = path?.let(::File)
        if (reportId == null || file == null || !file.isFile) {
            Log.w(TAG, "LiteReportActivity: screenshot is gone or extras are missing; closing")
            finish()
            return
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
        if (bitmap == null) {
            Log.w(TAG, "LiteReportActivity: screenshot could not be decoded; closing")
            finish()
            return
        }
        screenshotFile = file

        enableEdgeToEdge()
        setContent {
            // rememberSaveable: belt-and-suspenders for the description text. Rotation itself
            // is already handled without recreating this activity at all (see the manifest's
            // `android:configChanges` on LiteReportActivity, which is also why the annotations
            // held by the shared AnnotationScreen — plain `remember`, not saveable — survive
            // rotation too: there is no recreation for them to lose state across).
            var description by rememberSaveable { mutableStateOf("") }
            var sending by remember { mutableStateOf(false) }
            // The marks outlive the editor (it is composed only while marking up): the sheet's
            // thumbnail and Send read them. [beforeEdit] lets ✕ throw the session's changes away.
            val marks = remember { mutableStateListOf<Annotation>() }
            var beforeEdit by remember { mutableStateOf<List<Annotation>>(emptyList()) }
            var editing by remember { mutableStateOf(false) }
            var preview by remember { mutableStateOf(bitmap) }
            val sheetTheme = remember { LiteController.sheetTheme() }
            val editorColors = remember { sheetTheme.editorColors() }

            LaunchedEffect(editing) {
                if (editing) return@LaunchedEffect
                val drawn = marks.toList()
                preview = if (drawn.isEmpty()) bitmap else withContext(Dispatchers.Default) { thumbnailWith(bitmap, drawn) }
            }

            fun send() {
                if (sending) return
                sending = true
                val pending = marks.toList()
                // LiteController's own process-scoped coroutine, NOT a composition-scoped one:
                // leaving this screen (back press, onDismiss, the activity finishing for any
                // reason) must not be able to cancel an in-flight package write/upload halfway —
                // see LiteController.launchInProcessScope's KDoc.
                val job = LiteController.launchInProcessScope {
                    val ok = sendReport(reportId, screen, description, bitmap, pending)
                    withContext(Dispatchers.Main) {
                        if (ok) {
                            finish()
                        } else {
                            sending = false
                            Toast.makeText(
                                applicationContext,
                                getString(R.string.snapbug_lite_send_failed),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
                if (job == null) {
                    // snapbug-lite is somehow not started at this point — should not happen
                    // (ensureStartedForProcessDeath already ran in onCreate), but never leave the
                    // button permanently disabled.
                    sending = false
                    Toast.makeText(
                        applicationContext,
                        getString(R.string.snapbug_lite_send_failed),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                if (editing) {
                    AnnotationScreen(
                        imageBitmap = bitmap.asImageBitmap(),
                        strings = liteAnnotationStrings(),
                        colors = editorColors,
                        annotations = marks,
                        // ✕ = cancel: the marks go back to what they were before this edit.
                        onDismiss = {
                            marks.clear()
                            marks.addAll(beforeEdit)
                            editing = false
                        },
                        bottomBar = {
                            Button(
                                onClick = { editing = false },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = editorColors.ctaFill,
                                    contentColor = editorColors.onCta,
                                ),
                                modifier = Modifier.fillMaxWidth().padding(16.dp).height(48.dp),
                            ) { Text(getString(R.string.snapbug_lite_done)) }
                        },
                    )
                }
                if (editing) {
                    BackHandler {
                        marks.clear()
                        marks.addAll(beforeEdit)
                        editing = false
                    }
                } else {
                    ReportSheet(
                        preview = preview,
                        markCount = marks.size,
                        description = description,
                        onDescriptionChange = { description = it },
                        sending = sending,
                        strings = ReportSheetStrings(
                            title = getString(R.string.snapbug_lite_sheet_title),
                            describe = getString(R.string.snapbug_lite_describe),
                            markUp = getString(R.string.snapbug_lite_mark_up),
                            send = getString(R.string.snapbug_lite_send),
                        ),
                        onMarkUp = {
                            if (!sending) {
                                beforeEdit = marks.toList()
                                editing = true
                            }
                        },
                        onSend = ::send,
                        theme = sheetTheme,
                        onDismiss = {
                            // Dismissing without sending — nothing more will ever read this file.
                            screenshotFile?.delete()
                            finish()
                        },
                    )
                }
            }
        }
    }

    /**
     * Renders the annotated copy (off the main thread), writes the `.snapbug` package directly
     * into [LiteController]'s [io.snapbug.reportcore.ReportStore] directory (its path must equal
     * `ReportStore.packagePath(reportId)` — see [LiteReportWriter]/`ReportStore.add`), and hands
     * it to [LiteRuntime.submit]. Returns `false` (never throws) on any failure — the Send button
     * re-enables so the user can try again rather than the screen silently doing nothing.
     *
     * Screenshots go in as PNG, and as JPEG at [JPEG_FALLBACK_QUALITY] if that is over the inbox
     * limit — see [LiteReportWriter.writeWithinLimit]; still too big → `false`, the failure Toast.
     */
    private suspend fun sendReport(
        reportId: String,
        screen: String?,
        description: String,
        original: Bitmap,
        annotations: List<Annotation>,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val dir = LiteController.awaitUsableStoreDir()
            val runtime = LiteController.awaitUsableRuntime()
            if (dir == null || runtime == null) {
                Log.w(TAG, "sendReport: snapbug-lite is not started")
                return@withContext false
            }

            val pkg = LiteReportWriter().writeWithinLimit(
                dir = dir,
                reportId = reportId,
                createdAtMs = System.currentTimeMillis(),
                description = description,
                annotations = toManifestAnnotations(annotations, original.width, original.height),
                meta = buildMeta(screen),
                log = { Log.w(TAG, "sendReport: $it") },
            ) { asJpeg ->
                EncodedScreenshots(
                    screenshot = encodeScreenshot(original, asJpeg),
                    annotated = annotatedScreenshotOrNull(original, annotations, asJpeg),
                )
            } ?: return@withContext false

            runtime.submit(pkg)

            // Unconditional on whether the activity/screen is still alive — this coroutine now
            // runs in LiteController's own process scope (see the Send button's onClick), not a
            // composition-scoped one, specifically so it keeps running (and still cleans up the
            // cache file) even if the user has already left this screen.
            screenshotFile?.delete()

            withContext(Dispatchers.Main) {
                Toast.makeText(applicationContext, getString(R.string.snapbug_lite_sent), Toast.LENGTH_SHORT).show()
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "sendReport failed", e)
            false
        }
    }

    /** A small copy of the screenshot with [annotations] drawn on: the marks are drawn at full
     *  size (their coordinates are the screenshot's pixels), then scaled down to thumbnail size
     *  and the full-size copy is recycled at once — the sheet shows ~92 dp of it. */
    private fun thumbnailWith(original: Bitmap, annotations: List<Annotation>): Bitmap {
        val full = original.copy(Bitmap.Config.ARGB_8888, true) ?: return original
        drawAnnotations(full, annotations)
        val scale = THUMBNAIL_WIDTH_PX.toFloat() / full.width
        if (scale >= 1f) return full
        val thumb = Bitmap.createScaledBitmap(full, THUMBNAIL_WIDTH_PX, (full.height * scale).toInt().coerceAtLeast(1), true)
        full.recycle()
        return thumb
    }

    private fun annotatedScreenshotOrNull(original: Bitmap, annotations: List<Annotation>, asJpeg: Boolean): ByteArray? {
        if (annotations.isEmpty()) return null
        val copy = original.copy(Bitmap.Config.ARGB_8888, true) ?: return null
        return try {
            drawAnnotations(copy, annotations)
            encodeScreenshot(copy, asJpeg)
        } finally {
            copy.recycle()
        }
    }

    private fun toManifestAnnotations(annotations: List<Annotation>, imageWidth: Int, imageHeight: Int): List<ManifestAnnotation> =
        annotations.mapIndexed { index, annotation ->
            val data = annotation.toAnnotationData(
                imageWidth = imageWidth.toFloat(),
                imageHeight = imageHeight.toFloat(),
                id = "ann_0_$index",
            )
            ManifestAnnotation(
                screenshot = 0,
                type = data.type.name.lowercase(),
                id = data.id,
                label = data.label,
                text = data.text,
                color = data.color,
                geometry = ManifestGeometry(
                    normalized = true,
                    fromX = data.geometry.fromX,
                    fromY = data.geometry.fromY,
                    toX = data.geometry.toX,
                    toY = data.geometry.toY,
                ),
            )
        }

    /** PNG (lossless) by default; JPEG at [JPEG_FALLBACK_QUALITY] when [asJpeg] — the fallback
     *  encoding `sendReport` retries with once a PNG-encoded package is too big to send. */
    private fun encodeScreenshot(bitmap: Bitmap, asJpeg: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        if (asJpeg) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_FALLBACK_QUALITY, out)
        } else {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return out.toByteArray()
    }

    private fun buildMeta(screen: String?): LiteMeta {
        var versionName: String? = null
        var versionCode: Long? = null
        try {
            val info = packageManager.getPackageInfo(packageName, 0)
            versionName = info.versionName
            versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION") info.versionCode.toLong()
            }
        } catch (e: PackageManager.NameNotFoundException) {
            // Left null — an unidentifiable package name is not worth failing the report over.
        }
        val orientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            "landscape"
        } else {
            "portrait"
        }
        return LiteMeta(
            source = ReportSource.ANDROID_SDK,
            platform = "android",
            appPackage = packageName,
            versionName = versionName,
            versionCode = versionCode?.toString(),
            screen = screen,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            osVersion = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            locale = Locale.getDefault().toString(),
            orientation = orientation,
        )
    }

    /** Every field of [AnnotationScreenStrings], in both `values/` and `values-ru/` — see the
     *  module's `strings.xml` and AGENTS.md's "i18n-обёртки заполняй целиком". */
    private fun liteAnnotationStrings(): AnnotationScreenStrings = AnnotationScreenStrings(
        editCommentTitle = getString(R.string.snapbug_lite_annotation_edit_comment_title),
        commentPlaceholder = getString(R.string.snapbug_lite_annotation_comment_placeholder),
        save = getString(R.string.snapbug_lite_annotation_save),
        cancel = getString(R.string.snapbug_lite_annotation_cancel),
        arrowCommentTitle = getString(R.string.snapbug_lite_annotation_arrow_comment_title),
        addCommentPlaceholder = getString(R.string.snapbug_lite_annotation_add_comment_placeholder),
        add = getString(R.string.snapbug_lite_annotation_add),
        skip = getString(R.string.snapbug_lite_annotation_skip),
        dontAskAgain = getString(R.string.snapbug_lite_annotation_dont_ask_again),
        addTextTitle = getString(R.string.snapbug_lite_annotation_add_text_title),
        enterTextPlaceholder = getString(R.string.snapbug_lite_annotation_enter_text_placeholder),
        typeArrow = getString(R.string.snapbug_lite_annotation_type_arrow),
        typeRectangle = getString(R.string.snapbug_lite_annotation_type_rectangle),
        typeBlur = getString(R.string.snapbug_lite_annotation_type_blur),
        typeText = getString(R.string.snapbug_lite_annotation_type_text),
        addLabel = getString(R.string.snapbug_lite_annotation_add_label),
        edit = getString(R.string.snapbug_lite_annotation_edit),
        annotationListTitle = { count -> getString(R.string.snapbug_lite_annotation_list_title, count) },
        hintTitle = getString(R.string.snapbug_lite_annotation_hint_title),
        hintSubtitle = getString(R.string.snapbug_lite_annotation_hint_subtitle),
        hintDismiss = getString(R.string.snapbug_lite_annotation_hint_dismiss),
        commentOptionalPlaceholder = getString(R.string.snapbug_lite_annotation_comment_optional_placeholder),
    )

    companion object {
        private const val EXTRA_REPORT_ID = "io.snapbug.sdk.lite.REPORT_ID"
        private const val EXTRA_PATH = "io.snapbug.sdk.lite.PATH"
        private const val EXTRA_SCREEN = "io.snapbug.sdk.lite.SCREEN"

        /** Always launched with `FLAG_ACTIVITY_NEW_TASK` — the caller is [LiteController],
         *  holding only an application [Context], never the originating `Activity` (that
         *  activity's own screenshot is already captured to [path] by the time this runs on
         *  the main thread; starting it from the app context avoids any lifetime assumption
         *  about the activity that triggered the report). */
        fun launch(context: Context, reportId: String, path: String, screen: String?) {
            val intent = Intent(context, LiteReportActivity::class.java).apply {
                putExtra(EXTRA_REPORT_ID, reportId)
                putExtra(EXTRA_PATH, path)
                putExtra(EXTRA_SCREEN, screen)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
