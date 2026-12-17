package io.snapbug.sdk.debugfeedback.annotation

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import io.snapbug.annotation.report.ReportDataCategory
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * System back with the "Report data" sheet open closes the sheet; it must not reach the
 * Activity (AnnotationActivity would finish and the draft would be lost).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ReportDataSheetBackTest {

    @Test
    fun `back closes the open sheet instead of finishing the activity`() {
        // The one-time onboarding hint runs an infinite animation; mark it seen (key mirrors
        // AnnotationOnboarding.android.kt in :annotation).
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("snapbug_annotation_onboarding", Context.MODE_PRIVATE)
            .edit().putBoolean("arrow_hint_seen", true).commit()

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            var dismissed = false
            scenario.onActivity { activity ->
                activity.setContent {
                    AnnotationScreen(
                        screenshotBitmap = Bitmap.createBitmap(54, 117, Bitmap.Config.ARGB_8888),
                        description = "",
                        onDescriptionChange = {},
                        isRecording = false,
                        audioLabel = "",
                        onToggleRecord = {},
                        isTranscribing = false,
                        onRecordVideo = {},
                        categoryChecks = ReportDataCategory.entries.associateWith { true },
                        onCategoryToggle = { _, _ -> },
                        onSend = {},
                        onAskAi = {},
                        onDismiss = { dismissed = true },
                        initialReportDataSheetOpen = true,
                    )
                }
            }
            settle()
            scenario.onActivity { activity ->
                assertTrue(activity.onBackPressedDispatcher.hasEnabledCallbacks(), "sheet open → back is intercepted")
                activity.onBackPressedDispatcher.onBackPressed()
            }
            settle()
            scenario.onActivity { activity ->
                assertFalse(activity.isFinishing, "back with the sheet open must not finish the activity")
                assertFalse(dismissed, "back with the sheet open must not dismiss the annotation screen")
                assertFalse(activity.onBackPressedDispatcher.hasEnabledCallbacks(), "sheet closed → back goes to the host again")
            }
        }
    }

    /**
     * Editor over the sheet (SNA-268): Back with the "Report data" sheet open closes the
     * sheet and does not cancel the edit; the next Back cancels the edit. Previously the cancel
     * BackHandler came after the editor and always intercepted Back, so the marks were lost.
     */
    @Test
    fun `editor over the sheet - back closes the data sheet first, then cancels the edit`() {
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("snapbug_annotation_onboarding", Context.MODE_PRIVATE)
            .edit().putBoolean("arrow_hint_seen", true).commit()

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            var cancelled = 0
            scenario.onActivity { activity ->
                activity.setContent {
                    EditorOverSheet(onCancelEdit = { cancelled++ }) {
                        AnnotationScreen(
                            screenshotBitmap = Bitmap.createBitmap(54, 117, Bitmap.Config.ARGB_8888),
                            description = "",
                            onDescriptionChange = {},
                            isRecording = false,
                            audioLabel = "",
                            onToggleRecord = {},
                            isTranscribing = false,
                            onRecordVideo = {},
                            categoryChecks = ReportDataCategory.entries.associateWith { true },
                            onCategoryToggle = { _, _ -> },
                            onSend = {},
                            onAskAi = {},
                            onDismiss = {},
                            initialReportDataSheetOpen = true,
                        )
                    }
                }
            }
            settle()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            settle()
            scenario.onActivity { activity ->
                assertEquals(0, cancelled, "back with the data sheet open must not cancel the edit")
                assertFalse(activity.isFinishing)
                assertTrue(activity.onBackPressedDispatcher.hasEnabledCallbacks(), "edit still open → back still cancels it")
                activity.onBackPressedDispatcher.onBackPressed()
            }
            settle()
            scenario.onActivity { activity ->
                assertEquals(1, cancelled, "second back cancels the edit")
                assertFalse(activity.isFinishing)
            }
        }
    }

    private fun settle() {
        val looper = shadowOf(Looper.getMainLooper())
        repeat(4) { looper.idleFor(Duration.ofMillis(50)) }
    }
}
