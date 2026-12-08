package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.PackagePaths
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
    }

    @Test
    fun `taskId источника остаётся идентификатором отчёта`() {
        assertEquals("fb-1727430000000-a1b2c3", AndroidReportSubmission.reportIdFor("fb-1727430000000-a1b2c3"))
    }

    @Test
    fun `негодный для имени пакета taskId заменяется новым идентификатором`() {
        val id = AndroidReportSubmission.reportIdFor("../escape")
        assertNotEquals("../escape", id)
        assertTrue(PackagePaths.isValidReportId(id), "новый id не годится в имя пакета: $id")
    }

    @Test
    fun `при выключенном SDK отчёт не собирается и временные файлы удаляются`() = runTest {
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
    fun `исключение при подготовке черновика не вылетает и накопленные файлы удаляются`() = runTest {
        val audio = File.createTempFile("snapbug-test-audio", ".m4a").apply { writeText("audio") }

        val result = AndroidReportSubmission.buildAndSubmit { temporary ->
            temporary.add(audio)
            error("screenNameProvider хоста упал")
        }

        assertIs<BuildResult.Failed>(result)
        assertFalse(audio.exists(), "временный файл остался после сбоя подготовки")
    }

    @Test
    fun `отмена во время подготовки пробрасывается и накопленные файлы удаляются`() = runTest {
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
    fun `голосовая заметка без снимка уходит одним звуком, а звук становится временным файлом`() = runTest {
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
