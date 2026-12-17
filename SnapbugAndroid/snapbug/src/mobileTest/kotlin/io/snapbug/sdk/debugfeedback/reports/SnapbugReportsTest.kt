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

    /** A caller file (video or audio) that the SDK owns by the facade's contract. */
    private fun callerFile(name: String, bytes: ByteArray): Path =
        Path(dir, name).apply { writeBytes(bytes) }

    /**
     * Engine on the test scheduler, with no connection: the queue sends nothing, so the package stays
     * in the store. Its scope is cancelled at the end.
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
    fun `without a started SDK the report is not saved and caller files are deleted`() = runTest {
        ReportsRuntime.installForTest(null)
        val video = callerFile("video.mp4", byteArrayOf(1, 2, 3))

        val result = SnapbugReports.submit(description = "баг", videoPath = video.toString())

        assertEquals(SnapbugReports.Result.Failed(SnapbugReports.REASON_NOT_STARTED), result)
        assertFalse(SystemFileSystem.exists(video))
    }

    @Test
    fun `report is stored as a wrapper-app package with screenshot and video`() = runtimeTest { store ->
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
        // The caller's video is deleted after the build: the package has its own copy.
        assertFalse(SystemFileSystem.exists(video))
    }

    @Test
    fun `markup without image size is dropped and the report is still saved`() = runtimeTest { store ->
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
    fun `failed assembly returns Failed and deletes the caller files`() =
        // The store can't open: a regular file sits where its directory should be.
        runtimeTest(storeDir = callerFile("not-a-dir", byteArrayOf(0))) {
            val audio = callerFile("audio.m4a", byteArrayOf(4, 4))

            val result = SnapbugReports.submit(description = "баг", audioPath = audio.toString())

            assertIs<SnapbugReports.Result.Failed>(result)
            assertFalse(SystemFileSystem.exists(audio))
        }

    @Test
    fun `the captured app replaces the calling app in the manifest`() = runtimeTest { store ->
        val result = SnapbugReports.submit(
            description = "чужое приложение",
            app = io.snapbug.reportpackage.AppInfo(packageName = "com.acme.wallet", versionName = "2.1"),
        )

        val saved = assertIs<SnapbugReports.Result.Saved>(result)
        val manifest = assertNotNull(store.list().reports.single { it.reportId == saved.reportId }.manifest)
        assertEquals("com.acme.wallet", manifest.app?.packageName)
        assertEquals("2.1", manifest.app?.versionName)
    }
}
