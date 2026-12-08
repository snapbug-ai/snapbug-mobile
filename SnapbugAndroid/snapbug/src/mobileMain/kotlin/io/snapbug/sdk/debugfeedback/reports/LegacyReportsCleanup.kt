package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.sdk.SnapbugLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Где лежат отчёты старого пути (до пакетов `.snapbug`) и как их можно убирать.
 */
internal sealed interface LegacyReportsLocation {
    val dir: Path

    /**
     * Каталог целиком принадлежит Snapbug (Android `filesDir/snapbug_issues`) — удаляется
     * рекурсивно.
     */
    data class WholeDir(override val dir: Path) : LegacyReportsLocation

    /**
     * Каталог с общим именем в чужом месте (iOS `Documents/bug_reports`: `Documents`
     * принадлежит хозяину, виден в «Файлах», бэкапится). Удаляется только то, что перечислено
     * в `index.json` старого хранилища, затем сам индекс, затем каталог — если опустел.
     * Индекс не разбирается по старой схеме — не трогается ничего.
     */
    data class IndexedStore(override val dir: Path) : LegacyReportsLocation
}

/**
 * Каталог старых отчётов этой платформы. `null` — путь сейчас не вычислить (Android: не
 * вызван `initFileSystem`). Платформа только называет путь и стратегию, удаляет
 * [LegacyReportsCleanup].
 */
internal expect fun legacyReportsLocation(): LegacyReportsLocation?

/**
 * Является ли запись символической ссылкой (саму ссылку, не цель). kotlinx-io `FileMetadata`
 * ссылки не различает, а спускаться по ссылке при рекурсивном удалении нельзя: так можно
 * стереть чужой каталог, на который она указывает.
 */
internal expect fun isSymlink(path: Path): Boolean

/**
 * Одноразовая уборка брошенного каталога старых отчётов (`index.json`, скриншоты, видео).
 * Старый путь удалён в плане 4: этот каталог больше никто не читает и не чистит, без уборки
 * он навсегда занимал бы место у приложения-хозяина.
 *
 * Временная мера: убрать эту чистку через пару релизов, когда старых установок не останется.
 *
 * Запускается из [ReportsRuntime.start], то есть при `init`/`start` и при `updateConfig`
 * с включённым SDK (RecorderApp включает SDK только через `updateConfig`), — один раз на
 * процесс, на фоне. Ошибки в лог, наружу не выходят; лог — только если что-то удалено.
 */
@OptIn(ExperimentalAtomicApi::class)
internal object LegacyReportsCleanup {

    private const val TAG = "LegacyReportsCleanup"
    private const val INDEX_FILE = "index.json"

    private val done = AtomicInt(0)

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Запись индекса старого хранилища (схема `BugReport`): `id`, `type`, `createdAt`
     * обязательны, имена файлов — те, что хранилище писало рядом с индексом.
     */
    @Serializable
    private class LegacyIndexEntry(
        val id: String,
        val type: String,
        val createdAt: Long,
        val imageFileName: String? = null,
        val thumbnailFileName: String? = null,
        val videoFileName: String? = null,
        val audioFileName: String? = null,
    )

    private val LEGACY_TYPES = setOf("SCREENSHOT", "VIDEO")

    fun runOnce(
        scope: CoroutineScope,
        location: () -> LegacyReportsLocation? = ::legacyReportsLocation,
        fs: FileSystem = SystemFileSystem,
        isLink: (Path) -> Boolean = ::isSymlink,
    ) {
        if (done.load() != 0) return
        // Путь не вычислить (Android без initFileSystem) — попытка не расходуется.
        val target = runCatching { location() }.getOrNull() ?: return
        if (!done.compareAndSet(0, 1)) return
        scope.launch {
            runCatching {
                val deleted = when (target) {
                    is LegacyReportsLocation.WholeDir -> deleteTree(fs, target.dir, isLink)
                    is LegacyReportsLocation.IndexedStore -> deleteIndexedStore(fs, target.dir, isLink)
                }
                if (deleted > 0) SnapbugLogger.log("$TAG: removed legacy reports at ${target.dir} ($deleted entries)")
            }.onFailure { SnapbugLogger.logError("$TAG: legacy reports cleanup failed", it) }
        }
    }

    /** Только для тестов: снова разрешить [runOnce] в этом процессе. */
    internal fun resetForTest() {
        done.store(0)
    }

    /**
     * Рекурсивно удаляет [path]; возвращает число удалённых записей (файлов и каталогов).
     * По символическим ссылкам не спускается: ссылка удаляется как файл, её цель не трогается.
     */
    internal fun deleteTree(fs: FileSystem, path: Path, isLink: (Path) -> Boolean = ::isSymlink): Int {
        val link = isLink(path)
        val meta = fs.metadataOrNull(path)
        if (meta == null && !link) return 0
        var count = 0
        if (!link && meta?.isDirectory == true) fs.list(path).forEach { count += deleteTree(fs, it, isLink) }
        fs.delete(path, mustExist = false)
        return count + 1
    }

    /**
     * Удаляет из [dir] только файлы, перечисленные в `index.json` старого хранилища, затем сам
     * индекс, затем каталог, если он опустел. Индекса нет, он ссылка или не разбирается как
     * массив записей старой схемы — не удаляется ничего. Имена из индекса принимаются только
     * как простые имена файлов внутри [dir] (без `/`, `\`, `.`, `..`); каталоги по ним не
     * удаляются. Возвращает число удалённых записей.
     */
    internal fun deleteIndexedStore(fs: FileSystem, dir: Path, isLink: (Path) -> Boolean = ::isSymlink): Int {
        if (isLink(dir)) return 0
        if (fs.metadataOrNull(dir)?.isDirectory != true) return 0
        val index = Path(dir, INDEX_FILE)
        if (isLink(index)) return 0
        if (fs.metadataOrNull(index)?.isRegularFile != true) return 0
        val entries = runCatching {
            val raw = fs.source(index).buffered().use { it.readByteArray() }.decodeToString()
            json.decodeFromString(ListSerializer(LegacyIndexEntry.serializer()), raw)
        }.getOrNull() ?: return 0
        if (entries.any { it.type !in LEGACY_TYPES }) return 0

        var count = 0
        entries
            .flatMap { listOfNotNull(it.imageFileName, it.thumbnailFileName, it.videoFileName, it.audioFileName) }
            .filter(::isPlainFileName)
            .distinct()
            .forEach { name ->
                val file = Path(dir, name)
                val link = isLink(file)
                val meta = fs.metadataOrNull(file)
                // Ссылку удаляем как файл; каталог с таким именем — не наш, не трогаем.
                if (link || meta?.isRegularFile == true) {
                    fs.delete(file, mustExist = false)
                    count++
                }
            }
        fs.delete(index, mustExist = false)
        count++
        if (fs.list(dir).isEmpty()) {
            fs.delete(dir, mustExist = false)
            count++
        }
        return count
    }

    private fun isPlainFileName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\\' !in name
}
