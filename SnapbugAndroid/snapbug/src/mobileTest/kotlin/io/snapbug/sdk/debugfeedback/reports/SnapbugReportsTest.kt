package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.annotation.Annotation
import io.snapbug.reportcore.DeliveryOutcome
import io.snapbug.reportcore.PackageTransport
import io.snapbug.reportcore.ReportQueue
import io.snapbug.reportcore.ReportStore
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.debugfeedback.SnapbugReports
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull

class SnapbugReportsTest {
    private val dir = newTempDir()

    @AfterTest
    fun cleanup() {
        ReportsRuntime.installForTest(null)
        dir.deleteRecursively()
    }

    /** Файл вызывающего (видео или звук), которым по контракту фасада распоряжается SDK. */
    private fun callerFile(name: String, bytes: ByteArray): Path =
        Path(dir, name).apply { writeBytes(bytes) }

    /**
     * Движок на планировщике теста (как в `ReportsRuntimeTest`), без подключения: очередь
     * ничего не отправляет, пакет остаётся в хранилище. Свой scope гасится в конце.
     */
    private fun runtimeTest(
        storeDir: Path = Path(dir, "reports"),
        body: suspend TestScope.(ReportStore) -> Unit,
    ) = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val store = ReportStore(storeDir, io = io)
        val transport = PackageTransport { _, _, _, _ -> DeliveryOutcome.Failed("offline") }
        val engine = ReportsEngine(store, ReportBuilder(store, io = io), ReportQueue(store, transport), scope, io = io)
        try {
            engine.start(MutableStateFlow(false))
            ReportsRuntime.installForTest(engine)
            body(store)
        } finally {
            ReportsRuntime.installForTest(null)
            scope.cancel()
        }
    }

    @Test
    fun `без запущенного SDK отчёт не сохраняется и файлы вызывающего удаляются`() = runTest {
        ReportsRuntime.installForTest(null)
        val video = callerFile("video.mp4", byteArrayOf(1, 2, 3))

        val result = SnapbugReports.submit(description = "баг", videoPath = video.toString())

        assertEquals(SnapbugReports.Result.Failed(SnapbugReports.REASON_NOT_STARTED), result)
        assertFalse(SystemFileSystem.exists(video))
    }

    @Test
    fun `отчёт ложится в хранилище пакетом приложения-обёртки со скриншотом и видео`() = runtimeTest { store ->
        val shot = byteArrayOf(9, 8, 7, 6)
        val videoBytes = byteArrayOf(5, 5, 5)
        val video = callerFile("video.mp4", videoBytes)

        val result = SnapbugReports.submit(
            description = "кнопка не нажимается",
            screenshots = listOf(shot),
            annotations = listOf(Annotation.Arrow(fromX = 10f, fromY = 10f, toX = 50f, toY = 50f, label = "тут")),
            imageWidth = 100,
            imageHeight = 100,
            videoPath = video.toString(),
            keyPositionsMs = listOf(1_500L),
        )

        val saved = assertIs<SnapbugReports.Result.Saved>(result)
        val stored = store.list().reports.single { it.reportId == saved.reportId }
        val manifest = assertNotNull(stored.manifest)
        assertEquals(ReportSource.RECORDER_APP, manifest.source)
        assertEquals("кнопка не нажимается", manifest.description)
        assertEquals(listOf(1_500L), manifest.keyPositionsMs)
        assertEquals("тут", manifest.annotations.single().label)
        assertContentEquals(shot, ReportsRuntime.engine.readEntry(saved.reportId, PackagePaths.screenshot(0)))
        assertContentEquals(videoBytes, ReportsRuntime.engine.readEntry(saved.reportId, PackagePaths.VIDEO))
        // Видео вызывающего удалено после сборки: в пакете своя копия.
        assertFalse(SystemFileSystem.exists(video))
    }

    @Test
    fun `разметка без размера картинки отбрасывается а отчёт сохраняется`() = runtimeTest { store ->
        val result = SnapbugReports.submit(
            description = "без размера",
            screenshots = listOf(byteArrayOf(1)),
            annotations = listOf(Annotation.Rect(x = 0f, y = 0f, width = 10f, height = 10f)),
        )

        val saved = assertIs<SnapbugReports.Result.Saved>(result)
        val manifest = assertNotNull(store.list().reports.single { it.reportId == saved.reportId }.manifest)
        assertEquals(emptyList(), manifest.annotations)
    }

    @Test
    fun `неудачная сборка возвращает Failed и удаляет файлы вызывающего`() =
        // Хранилище не открывается: на месте его каталога лежит обычный файл.
        runtimeTest(storeDir = callerFile("not-a-dir", byteArrayOf(0))) {
            val audio = callerFile("audio.m4a", byteArrayOf(4, 4))

            val result = SnapbugReports.submit(description = "баг", audioPath = audio.toString())

            assertIs<SnapbugReports.Result.Failed>(result)
            assertFalse(SystemFileSystem.exists(audio))
        }
}
