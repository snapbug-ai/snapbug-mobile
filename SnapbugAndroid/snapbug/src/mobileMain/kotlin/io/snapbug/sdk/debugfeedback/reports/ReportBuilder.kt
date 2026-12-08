package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.reportcore.ReportStore
import io.snapbug.reportpackage.PackageEntry
import io.snapbug.reportpackage.PackageLimits
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportPackageWriter
import io.snapbug.reportpackage.WrittenPackage
import io.snapbug.sdk.debugfeedback.consent.ScreenshotRetentionPolicy
import io.snapbug.sdk.plugins.debugfeedback.DebugFeedbackFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.withContext
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

internal sealed interface BuildResult {
    class Built(val reportId: String) : BuildResult
    /** Отчёт не создан; [reason] — для сообщения пользователю, временного пакета на диске нет. */
    class Failed(val reason: String, val cause: Throwable) : BuildResult
}

/**
 * Собирает пакет из черновика один раз: применяет согласия, пишет `<reportId>.snapbug`
 * в хранилище и регистрирует его как `pending`. Своей отправки нет — ею занимается очередь.
 */
internal class ReportBuilder(
    private val store: ReportStore,
    private val fs: FileSystem = SystemFileSystem,
    private val limits: PackageLimits = PackageLimits(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val writer = ReportPackageWriter(fs, limits)

    suspend fun build(draft: ReportDraft): BuildResult = withContext(io) {
        var written: WrittenPackage? = null
        try {
            // packagePath() внутри try: непригодный reportId (require() бросает
            // IllegalArgumentException) должен вернуть Failed, а не уронить build() исключением.
            val target = store.packagePath(draft.reportId)
            // Пакеты неизменяемы: повторный reportId не должен перезаписать уже собранный файл.
            // Проверяем сам файл, а не state — сирота (пакет есть, записи в state.json нет) тоже защищена.
            if (fs.exists(target)) {
                val reason = "report ${draft.reportId} already exists"
                return@withContext BuildResult.Failed(reason, IllegalStateException(reason))
            }
            written = writer.write(manifestOf(draft), entriesOf(draft), target)
            store.add(written)
            draft.temporaryFiles.forEach { runCatching { fs.delete(it, mustExist = false) } }
            BuildResult.Built(draft.reportId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Пакет мог быть успешно дописан до отказа (например, ReportStore.add из-за
            // незакрытого хранилища) — не оставляем его на диске без записи в state.json.
            if (written != null) runCatching { fs.delete(written.path, mustExist = false) }
            BuildResult.Failed(e.message ?: e::class.simpleName ?: "build failed", e)
        }
    }

    private fun manifestOf(draft: ReportDraft) = ReportManifest(
        reportId = draft.reportId,
        createdAtMs = draft.createdAtMs,
        source = draft.source,
        app = draft.app,
        screen = draft.screen,
        description = draft.description,
        // Аннотации ссылаются на screenshots/N.jpg по индексу: без согласия на скриншоты
        // сам файл в пакет не попадёт, а ManifestJson.validate() отклоняет осиротевшую
        // аннотацию — значит, аннотации тоже под этим согласием.
        annotations = if (ScreenshotRetentionPolicy.isScreenshotConsented(draft.consentCategories)) {
            // Ссылка на клип, которого нет в пакете, отклонилась бы читателем: теряется голос
            // этой отметки, а не весь отчёт.
            draft.annotations.map { a ->
                a.voiceClip?.takeIf { it !in draft.voiceClips.indices }?.let { a.copy(voiceClip = null) } ?: a
            }
        } else {
            emptyList()
        },
        keyPositionsMs = draft.keyPositionsMs,
        consentCategories = draft.consentCategories,
        autopilot = draft.autopilot,
    )

    private fun entriesOf(draft: ReportDraft): List<PackageEntry> = buildList {
        val consent = draft.consentCategories.toSet()
        // Скриншоты, их аннотированные копии и превью — только с явным согласием SCREENSHOT.
        if (ScreenshotRetentionPolicy.isScreenshotConsented(draft.consentCategories)) {
            // Превью — украшение списка: слишком большое выбрасывается, отчёт не падает.
            draft.thumbnail?.takeIf { it.size <= limits.maxThumbnailBytes }?.let {
                add(PackageEntry.FromBytes(PackagePaths.THUMBNAIL, it))
            }
            draft.screenshots.forEachIndexed { i, shot ->
                add(PackageEntry.FromFile(PackagePaths.screenshot(i), shot.original))
                shot.annotated?.let { add(PackageEntry.FromFile(PackagePaths.annotatedScreenshot(i), it)) }
            }
        }
        // Видео и звук согласием SCREENSHOT не режутся: пользователь запускает их запись
        // отдельным явным действием, а не получает как побочный снимок экрана.
        draft.video?.let { add(PackageEntry.FromFile(PackagePaths.VIDEO, it)) }
        draft.audio?.let { add(PackageEntry.FromFile(PackagePaths.AUDIO, it)) }
        // Клипы голоса — как звук: человек записал их явным действием, SCREENSHOT их не режет.
        draft.voiceClips.forEachIndexed { i, clip -> add(PackageEntry.FromFile(PackagePaths.voiceClip(i), clip)) }
        draft.timelineJson?.let { add(PackageEntry.FromBytes(PackagePaths.TIMELINE, it.encodeToByteArray())) }
        draft.deviceContextJson?.let { add(PackageEntry.FromBytes(PackagePaths.DEVICE_CONTEXT, it.encodeToByteArray())) }
        if (ReportDataCategory.CRASH.name in consent) {
            draft.stacktrace?.let { add(PackageEntry.FromBytes(PackagePaths.STACKTRACE, it.encodeToByteArray())) }
        }
        for (file in draft.extraFiles) {
            val (category, path) = EXTRA_FILES[file.remotePath] ?: continue
            if (category.name !in consent) continue
            val localPath = Path(file.localPath)
            // Продюсер мог отдать путь к файлу, который уже пропал: пропускаем, как и
            // слишком большое превью, отчёт из-за этого не проваливаем.
            if (fs.exists(localPath)) add(PackageEntry.FromFile(path, localPath))
        }
    }

    private companion object {
        /** Имя, под которым `ReportFileProducers` отдают файл → согласие и путь в пакете. */
        val EXTRA_FILES = mapOf(
            DebugFeedbackFiles.ANALYTICS to (ReportDataCategory.ANALYTICS to PackagePaths.EXTRA_ANALYTICS),
            DebugFeedbackFiles.LOGS to (ReportDataCategory.LOGS to PackagePaths.EXTRA_LOGS),
            DebugFeedbackFiles.NETWORK to (ReportDataCategory.NETWORK_BODIES to PackagePaths.EXTRA_NETWORK),
            DebugFeedbackFiles.PREFS to (ReportDataCategory.SHARED_PREFS to PackagePaths.EXTRA_PREFS),
        )
    }
}
