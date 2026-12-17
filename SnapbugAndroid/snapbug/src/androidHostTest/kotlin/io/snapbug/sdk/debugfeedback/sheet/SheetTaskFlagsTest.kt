package io.snapbug.sdk.debugfeedback.sheet

import android.app.Application
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import io.snapbug.sdk.debugfeedback.internal.askai.AskAiActivity
import io.snapbug.sdk.debugfeedback.issues.IssuesActivity
import io.snapbug.sdk.debugfeedback.overlay.AnnotationActivity
import io.snapbug.sdk.debugfeedback.overlay.RoomCodeActivity
import io.snapbug.sdk.debugfeedback.video.RecorderActivity
import io.snapbug.sdk.debugfeedback.video.RecordingSession
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The report sheet lives in its own task. Links from it must land on top of it
 * (Back returns to the sheet), while a new snapshot / recording stop must open a fresh screen rather
 * than wake the old sheet with the old screenshot from a hidden task.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SheetTaskFlagsTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test
    fun `links from an activity stack in its task - no NEW_TASK`() {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                IssuesActivity.launch(activity)
                AskAiActivity.launch(activity)
                RoomCodeActivity.launch(activity)
                repeat(3) {
                    val started = assertNotNull(shadowOf(activity).nextStartedActivity)
                    assertEquals(0, started.flags and Intent.FLAG_ACTIVITY_NEW_TASK, "${started.component} must stack on the sheet")
                }
            }
        }
    }

    @Test
    fun `links from a service context still get NEW_TASK`() {
        IssuesActivity.launch(app)
        val started = assertNotNull(shadowOf(app).nextStartedActivity)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun `a new screenshot clears the old sheet task`() {
        AnnotationActivity.launch(app, "t1", "/tmp/shot.png")
        val started = assertNotNull(shadowOf(app).nextStartedActivity)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
    }

    @Test
    fun `stop opens a fresh recorder screen`() {
        assertTrue(RecorderActivity.STOP_FLAGS and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
        assertFalse(RecorderActivity.STOP_FLAGS and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
    }

    @Test
    fun `a closing recorder screen does not unsubscribe the new one`() {
        val events = mutableListOf<String>()
        val old: (RecordingSession.Event) -> Unit = { events += "old" }
        val fresh: (RecordingSession.Event) -> Unit = { events += "fresh" }
        RecordingSession.setListener(old)
        RecordingSession.setListener(fresh)
        RecordingSession.clearListener(old)
        RecordingSession.notifyMaxDurationReached()
        assertEquals(listOf("fresh"), events)
        RecordingSession.clearListener(fresh)
        RecordingSession.notifyMaxDurationReached()
        assertEquals(listOf("fresh"), events)
    }
}
