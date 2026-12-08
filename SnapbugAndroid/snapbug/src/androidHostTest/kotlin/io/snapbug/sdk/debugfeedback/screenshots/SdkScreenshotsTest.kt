package io.snapbug.sdk.debugfeedback.screenshots

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureRoboImage
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.preview.SdkFrame
import io.snapbug.sdk.debugfeedback.preview.SdkPreviews
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkTheme
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.Locale
import java.util.TimeZone

/**
 * Renders every SDK screen state from [SdkPreviews] to a PNG:
 *
 *     ./gradlew :snapbug:recordRoborazziAndroidHostTest --tests '*SdkScreenshotsTest*'
 *
 * Output: `snapbug/build/outputs/roborazzi/sdk/<group>__<name>.png` — `<group>` is the
 * screen (`issues`, `task_detail`, …), `<name>` the state; both snake_case, split on `__`.
 * Phone frame: 360 dp wide at xxhdpi (1080 px), 800 dp tall unless [SdkFrame.heightDp] says
 * otherwise; Russian UI, Europe/Moscow time. `SNAPBUG_SDK_SHOTS_LANG=en` records the English UI
 * into `sdk-en/` instead (the site's English screenshots; the fixtures' demo text stays as written).
 *
 * The frame is set into a plain [ComponentActivity] and the main looper is advanced by hand rather
 * than waiting for "idle": the screens decode thumbnails off the main thread (`produceState` +
 * `Dispatchers.Default`) and several show indeterminate spinners that never go idle.
 *
 * Runs ONLY under the record task: the Roborazzi Gradle plugin sets the system property
 * `roborazzi.test.record=true` on the test task for `recordRoborazzi*`, and [setUp]
 * `Assume`s it. A plain `testAndroidHostTest` (the module's routine gate) reports all frames as
 * skipped instead of spending ~10+ minutes composing them; no screenshot is ever compared.
 *
 * Fixtures are in the host-test source set ([SdkPreviews]) and carry no `@Preview`: consumers take
 * these PNGs, and `@Preview` would need
 * `ui-tooling-preview` on the SDK's runtime classpath plus ship the Russian demo text in the AAR.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w360dp-h800dp-xxhdpi")
class SdkScreenshotsTest(private val fileName: String) {

    private lateinit var savedLocale: Locale
    private lateinit var savedTimeZone: TimeZone
    private lateinit var savedFrameDelay: Duration

    @Before
    fun setUp() {
        // First, and in the same @Before: JUnit does not order separate @Before methods.
        assumeTrue(
            "SDK screenshots render only under :snapbug:recordRoborazziAndroidHostTest",
            System.getProperty(RECORD_PROPERTY).toBoolean(),
        )
        savedLocale = Locale.getDefault()
        savedTimeZone = TimeZone.getDefault()
        Locale.setDefault(Locale.forLanguageTag(if (ENGLISH) "en-US" else "ru-RU"))
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Moscow"))
        if (ENGLISH) RuntimeEnvironment.setQualifiers("+en-rUS")
        Strings.forceRussianForTests = !ENGLISH
        // Real-device frame pacing. Robolectric's default is a frame per 1 ms of fake time, so a
        // full-screen infinite animation (the annotation onboarding hint) rendered hundreds of
        // native-graphics frames per settle step and the capture took minutes.
        savedFrameDelay = ShadowChoreographer.getFrameDelay()
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME_MS))
    }

    @After
    fun tearDown() {
        if (!::savedLocale.isInitialized) return // skipped before setUp pinned anything
        Strings.forceRussianForTests = null
        ShadowChoreographer.setFrameDelay(savedFrameDelay)
        Locale.setDefault(savedLocale)
        TimeZone.setDefault(savedTimeZone)
    }

    @Test
    fun record() {
        val path = "$OUTPUT_DIR/$fileName"
        recordScreen(SdkPreviews.frames.first { it.fileName == fileName }, path)
    }

    private fun recordScreen(frame: SdkFrame, path: String) {
        if (frame.heightDp != PHONE_HEIGHT_DP) RuntimeEnvironment.setQualifiers("+h${frame.heightDp}dp")
        frame.setup(RuntimeEnvironment.getApplication())
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            var root: View? = null
            scenario.onActivity { activity ->
                activity.setContent { SnapbugSdkTheme { frame.content() } }
                root = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            }
            settle()
            root!!.captureRoboImage(path)
        }
    }

    /**
     * Lets off-main work (bitmap decoding on `Dispatchers.Default`) finish and the resulting
     * recompositions/layouts run, advancing the paused main looper in bounded steps so infinite
     * animations cannot stall the capture.
     */
    private fun settle() {
        val looper = shadowOf(Looper.getMainLooper())
        repeat(SETTLE_ROUNDS) {
            Thread.sleep(SETTLE_SLEEP_MS)
            looper.idleFor(Duration.ofMillis(SETTLE_STEP_MS))
        }
    }

    companion object {
        /** Set to `true` on the test task by the Roborazzi plugin for `recordRoborazzi*` tasks. */
        private const val RECORD_PROPERTY = "roborazzi.test.record"
        private val ENGLISH = System.getenv("SNAPBUG_SDK_SHOTS_LANG") == "en"
        private val OUTPUT_DIR = if (ENGLISH) "build/outputs/roborazzi/sdk-en" else "build/outputs/roborazzi/sdk"
        private const val PHONE_HEIGHT_DP = 800
        private const val FRAME_MS = 16L
        private const val SETTLE_ROUNDS = 6
        private const val SETTLE_SLEEP_MS = 40L
        private const val SETTLE_STEP_MS = 50L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun frames(): List<Array<Any>> =
            SdkPreviews.frames.map { arrayOf<Any>(it.fileName) }
    }
}
