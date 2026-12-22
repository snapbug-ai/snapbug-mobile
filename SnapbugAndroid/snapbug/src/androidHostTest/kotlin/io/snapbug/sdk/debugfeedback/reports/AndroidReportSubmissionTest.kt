package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportRunMode
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.internal.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AndroidReportSubmissionTest {

    @AfterTest
    fun reset() {
        ReportsRuntime.installForTest(null)
        Strings.forceRussianForTests = null
    }

    @Test
    fun `the confirmation ends with how the report will be fixed and verified`() {
        Strings.forceRussianForTests = true
        val built = BuildResult.Built("fb-1-abcdef")

        val message = AndroidReportSubmission.messageFor(built, ReportRunOptions(ReportRunMode.QUICK), verifyOff = true)

        assertTrue(message.endsWith(" · Быстро · без проверки"), message)
        assertEquals(AndroidReportSubmission.messageFor(built), message.substringBefore(" · "))
    }

    @Test
    fun `without run options the confirmation is unchanged`() {
        Strings.forceRussianForTests = true

        assertEquals(Strings.issueSavedNotConnected, AndroidReportSubmission.messageFor(BuildResult.Built("fb-1-abcdef")))
    }

    @Test
    fun `source taskId stays the report id`() {
        assertEquals("fb-1727430000000-a1b2c3", AndroidReportSubmission.reportIdFor("fb-1727430000000-a1b2c3"))
    }

    @Test
    fun `a taskId unfit for a package name is replaced with a new id`() {
        val id = AndroidReportSubmission.reportIdFor("../escape")
        assertNotEquals("../escape", id)
        assertTrue(PackagePaths.isValidReportId(id), "новый id не годится в имя пакета: $id")
    }

    @Test
    fun `with the SDK disabled no report is built and temp files are deleted`() = runTest {
        ReportsRuntime.installForTest(null)
        val video = File.createTempFile("snapbug-test-video", ".mp4").apply { writeText("video") }
        val draft = ReportDraft(
            reportId = "fb-1-abcdef",
            createdAtMs = 1L,
            source = ReportSource.ANDROID_SDK,
            video = Path(video.absolutePath),
            temporaryFiles = listOf(Path(video.absolutePath)),
        )

        val result = AndroidReportSubmission.submit(draft)

        assertIs<BuildResult.Failed>(result)
        assertFalse(video.exists(), "временная запись осталась в кэше после неудачной сборки")
    }

    @Test
    fun `an exception while preparing the draft does not escape and collected files are deleted`() = runTest {
        val audio = File.createTempFile("snapbug-test-audio", ".m4a").apply { writeText("audio") }

        val result = AndroidReportSubmission.buildAndSubmit { temporary ->
            temporary.add(audio)
            error("screenNameProvider хоста упал")
        }

        assertIs<BuildResult.Failed>(result)
        assertFalse(audio.exists(), "временный файл остался после сбоя подготовки")
    }

    @Test
    fun `cancellation during preparation is rethrown and collected files are deleted`() = runTest {
        val frame = File.createTempFile("snapbug-test-frame", ".jpg").apply { writeText("frame") }

        assertFailsWith<CancellationException> {
            AndroidReportSubmission.buildAndSubmit { temporary ->
                temporary.add(frame)
                throw CancellationException("экран закрыт во время загрузки кадра")
            }
        }
        assertFalse(frame.exists(), "временный файл остался после отмены подготовки")
    }

    @Test
    fun `voice note without a screenshot is sent as audio only and the audio becomes a temp file`() = runTest {
        val audio = File.createTempFile("snapbug-test-voice", ".m4a").apply { writeText("voice") }
        val temporary = TemporaryFiles()

        val draft = AndroidReportSubmission.voiceNoteDraft(
            context = android.content.ContextWrapper(null),
            temporary = temporary,
            taskId = "fb-1727430000000-a1b2c3",
            config = DebugFeedbackConfig(),
            consentCategories = emptyList(),
            screenshot = null,
            audio = audio,
        )

        assertEquals("fb-1727430000000-a1b2c3", draft.reportId)
        assertEquals(Strings.voiceNoteDescription, draft.description)
        assertTrue(draft.screenshots.isEmpty())
        assertEquals(audio.absolutePath, assertNotNull(draft.audio).toString())
        assertTrue(Path(audio.absolutePath) in draft.temporaryFiles, "звук не удалится после сборки")
        audio.delete()
    }
}
