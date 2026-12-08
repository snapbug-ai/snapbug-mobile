package io.snapbug.reportpackage

import kotlinx.io.EOFException
import kotlinx.io.Sink
import kotlinx.io.Source
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.io.readIntLe
import kotlinx.io.readShortLe

/**
 * Манифест и превью, прочитанные за один проход [ReportPackageReader.readHead]. Обычный
 * класс, а не data: [ByteArray] в data-классе даёт ложное `equals` (сравнение по ссылке).
 */
class PackageHead(val manifest: ReportManifest, val thumbnail: ByteArray?)

/**
 * Строгий читатель пакета. Идёт по файлу один раз от начала до конца: локальные записи
 * подряд, центральный каталог, конец архива — и ровно конец файла. Принимает только ту
 * раскладку, которую пишет [ReportPackageWriter]; всё остальное отклоняет. Пакет —
 * недоверенный вход (он приходит с устройства или файлом от кого угодно), поэтому
 * здесь нет «терпимости» распаковщиков общего назначения.
 */
class ReportPackageReader(
    private val fs: FileSystem = SystemFileSystem,
    private val limits: PackageLimits = PackageLimits(),
) {

    private class LocalEntry(val name: String, val crc: Long, val size: Long, val offset: Long)

    private class Cursor(val src: Source) {
        var position = 0L

        fun u16(): Int { position += 2; return src.readShortLe().toInt() and 0xFFFF }
        fun u32(): Long { position += 4; return src.readIntLe().toLong() and 0xFFFFFFFFL }
        fun bytes(count: Int): ByteArray { position += count; return src.readByteArray(count) }
        fun skip(count: Long) { position += count; src.skip(count) }
    }

    /** Читает только заголовок пакета — манифест. Остальные записи, центральный каталог и конец архива не проверяются. */
    fun readManifest(pkg: Path): ReportManifest = open(pkg) { cursor ->
        readManifestEntry(cursor)
    }

    /** Читает только первые две записи — манифест и превью. Остальной пакет (видео, скриншоты, центральный каталог) не проверяется. */
    fun readThumbnail(pkg: Path): ByteArray? = open(pkg) { cursor ->
        readThumbnailEntry(cursor, readManifestEntry(cursor))
    }

    /** Манифест и превью за один проход — для списка отчётов. Остальной пакет не проверяется. */
    fun readHead(pkg: Path): PackageHead = open(pkg) { cursor ->
        val manifest = readManifestEntry(cursor)
        PackageHead(manifest, readThumbnailEntry(cursor, manifest))
    }

    private fun readThumbnailEntry(cursor: Cursor, manifest: ReportManifest): ByteArray? {
        val listed = manifest.files.firstOrNull { it.path == PackagePaths.THUMBNAIL } ?: return null
        if (listed.size > limits.maxThumbnailBytes) invalid(InvalidPackageReason.TOO_LARGE, "thumbnail ${listed.size} bytes")
        if (cursor.u32() != ZipFormat.LOCAL_HEADER.toLong()) invalid(InvalidPackageReason.BAD_ORDER, "thumb.jpg must be the second entry")
        val entry = readLocalHeader(cursor)
        if (entry.name != PackagePaths.THUMBNAIL) invalid(InvalidPackageReason.BAD_ORDER, "thumb.jpg must be the second entry")
        if (entry.size != listed.size) invalid(InvalidPackageReason.MANIFEST_MISMATCH, "thumb.jpg size")
        val bytes = cursor.bytes(entry.size.toInt())
        if (Crc32.of(bytes) != entry.crc) invalid(InvalidPackageReason.CHECKSUM_MISMATCH, "thumb.jpg crc")
        if (Sha256Hasher().apply { update(bytes) }.hexDigest() != listed.sha256) {
            invalid(InvalidPackageReason.CHECKSUM_MISMATCH, "thumb.jpg sha256")
        }
        return bytes
    }

    /** Проверяет структуру, манифест и содержимое. Не привязывает `manifest.reportId` ни
     *  к имени файла пакета, ни к предложению передачи (`packageOffer`) — это сверяет
     *  вызывающий: `reportId` обязан совпасть и с `<reportId>.snapbug`, и с reportId
     *  из офера. */
    fun verify(pkg: Path): ReportManifest = scan(pkg, sinkFor = null)

    /**
     * Проверяет и распаковывает в [targetDir]. При отказе в каталоге остаются частично
     * записанные файлы — вызывающий распаковывает во временный каталог и удаляет его.
     * [targetDir] обязан быть свежим пустым временным каталогом, который создаёт сам
     * вызывающий: символические ссылки внутри него будут разрешены при записи.
     * [targetName] обязателен: у путей пакета (`screenshots/…`, `context/…`, `extra/…`)
     * нет безопасного плоского имени по умолчанию — молчаливый дефолт `{ it }` упал бы
     * на любом настоящем пакете уже после того, как часть файлов записана на диск.
     * Как и [verify], не привязывает `manifest.reportId` к имени файла или офферу передачи —
     * эту проверку делает вызывающий.
     */
    fun extract(pkg: Path, targetDir: Path, targetName: (String) -> String): ReportManifest {
        val used = HashSet<String>()
        return scan(pkg) { path ->
            val name = targetName(path)
            require(FLAT_NAME.matches(name) && name != "." && name != "..") { "mapped name '$name' for $path is not a flat file name" }
            // APFS и большинство файловых систем на iOS не различают регистр — 'a' и 'A' это один файл.
            require(used.add(name.lowercase())) { "two entries map to '$name'" }
            fs.sink(Path(targetDir, name)).buffered()
        }
    }

    private fun scan(pkg: Path, sinkFor: ((String) -> Sink)?): ReportManifest = open(pkg) { cursor ->
        val seen = mutableListOf<LocalEntry>()

        val manifest = readManifestEntry(cursor, seen, sinkFor)
        val expected = manifest.files.associateBy { it.path }

        var signature = cursor.u32()
        while (signature == ZipFormat.LOCAL_HEADER.toLong()) {
            if (seen.size >= limits.maxEntries) invalid(InvalidPackageReason.TOO_LARGE, "more than ${limits.maxEntries} entries")
            val entry = readLocalHeader(cursor)
            if (!PackagePaths.isAllowed(entry.name) || entry.name == PackagePaths.MANIFEST) invalid(InvalidPackageReason.BAD_PATH, entry.name)
            if (seen.any { it.name == entry.name }) invalid(InvalidPackageReason.BAD_PATH, "duplicate ${entry.name}")
            if (entry.name == PackagePaths.THUMBNAIL) {
                if (seen.size != 1) invalid(InvalidPackageReason.BAD_ORDER, "thumb.jpg must be the second entry")
                // Тот же предел, что readThumbnail: прошедший verify пакет не должен потом падать на readThumbnail по размеру.
                if (entry.size > limits.maxThumbnailBytes) invalid(InvalidPackageReason.TOO_LARGE, "thumbnail ${entry.size} bytes")
            }
            val listed = expected[entry.name] ?: invalid(InvalidPackageReason.MANIFEST_MISMATCH, "${entry.name} is not in the manifest")
            if (listed.size != entry.size) invalid(InvalidPackageReason.MANIFEST_MISMATCH, "${entry.name} size")
            val sha = sinkFor?.invoke(entry.name).useOrNull { sink -> stream(cursor, entry, sink) }
            if (sha != listed.sha256) invalid(InvalidPackageReason.CHECKSUM_MISMATCH, "${entry.name} sha256")
            seen += entry
            signature = cursor.u32()
        }

        val missing = expected.keys - seen.map { it.name }.toSet()
        if (missing.isNotEmpty()) invalid(InvalidPackageReason.MANIFEST_MISMATCH, "missing $missing")

        readCentralDirectory(cursor, signature, seen)
        if (!cursor.src.exhausted()) invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "bytes after the end of the archive")
        manifest
    }

    private fun readManifestEntry(
        cursor: Cursor,
        seen: MutableList<LocalEntry>? = null,
        sinkFor: ((String) -> Sink)? = null,
    ): ReportManifest {
        if (cursor.u32() != ZipFormat.LOCAL_HEADER.toLong()) invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "not a zip")
        val entry = readLocalHeader(cursor)
        if (entry.name != PackagePaths.MANIFEST) {
            if (PackagePaths.isAllowed(entry.name)) invalid(InvalidPackageReason.BAD_ORDER, "manifest.json must be the first entry")
            invalid(InvalidPackageReason.BAD_PATH, entry.name)
        }
        if (entry.size > limits.maxManifestBytes) invalid(InvalidPackageReason.BAD_MANIFEST, "manifest ${entry.size} bytes")
        val bytes = cursor.bytes(entry.size.toInt())
        if (Crc32.of(bytes) != entry.crc) invalid(InvalidPackageReason.CHECKSUM_MISMATCH, "manifest crc")
        sinkFor?.invoke(PackagePaths.MANIFEST)?.use { it.write(bytes) }
        seen?.add(entry)
        return ManifestJson.decode(bytes)
    }

    /** Читает локальный заголовок после сигнатуры. Всё, чего не пишет наш писатель, — отказ. */
    private fun readLocalHeader(cursor: Cursor): LocalEntry {
        val offset = cursor.position - 4
        val version = cursor.u16()
        val flags = cursor.u16()
        val method = cursor.u16()
        cursor.skip(4) // время и дата записи не проверяем
        val crc = cursor.u32()
        val compressed = cursor.u32()
        val size = cursor.u32()
        val nameLength = cursor.u16()
        val extraLength = cursor.u16()
        if (version != ZipFormat.VERSION || flags != 0 || method != ZipFormat.METHOD_STORE || extraLength != 0 || compressed != size) {
            invalid(InvalidPackageReason.UNSUPPORTED_ENTRY, "version=$version flags=$flags method=$method extra=$extraLength")
        }
        if (nameLength == 0 || nameLength > MAX_NAME) invalid(InvalidPackageReason.BAD_PATH, "name length $nameLength")
        val raw = cursor.bytes(nameLength)
        if (raw.any { it < 0x20 || it > 0x7E }) invalid(InvalidPackageReason.BAD_PATH, "non-ASCII name")
        return LocalEntry(raw.decodeToString(), crc, size, offset)
    }

    /** Данные записи: CRC сверяется с заголовком здесь, sha256 возвращается для сверки с манифестом. */
    private fun stream(cursor: Cursor, entry: LocalEntry, sink: Sink?): String {
        val crc = Crc32()
        val sha = Sha256Hasher()
        val buffer = ByteArray(COPY_BUFFER)
        var left = entry.size
        while (left > 0) {
            val n = cursor.src.readAtMostTo(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (n == -1) throw EOFException("entry ${entry.name} is truncated")
            crc.update(buffer, 0, n)
            sha.update(buffer, 0, n)
            sink?.write(buffer, 0, n)
            left -= n
        }
        cursor.position += entry.size
        if (crc.value != entry.crc) invalid(InvalidPackageReason.CHECKSUM_MISMATCH, "${entry.name} crc")
        return sha.hexDigest()
    }

    /** Центральный каталог обязан повторить локальные заголовки один в один. */
    private fun readCentralDirectory(cursor: Cursor, firstSignature: Long, seen: List<LocalEntry>) {
        val start = cursor.position - 4
        var signature = firstSignature
        for (entry in seen) {
            if (signature != ZipFormat.CENTRAL_HEADER.toLong()) invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "central directory is short")
            cursor.skip(2) // made by
            val version = cursor.u16()
            val flags = cursor.u16()
            val method = cursor.u16()
            cursor.skip(4)
            val crc = cursor.u32()
            val compressed = cursor.u32()
            val size = cursor.u32()
            val nameLength = cursor.u16()
            val extraLength = cursor.u16()
            val commentLength = cursor.u16()
            val disk = cursor.u16()
            val internal = cursor.u16()
            val external = cursor.u32()
            val offset = cursor.u32()
            if (version != ZipFormat.VERSION || flags != 0 || method != ZipFormat.METHOD_STORE ||
                extraLength != 0 || commentLength != 0 || disk != 0 || internal != 0 || external != 0L
            ) {
                invalid(InvalidPackageReason.UNSUPPORTED_ENTRY, "central entry attributes")
            }
            val name = cursor.bytes(nameLength).decodeToString()
            if (name != entry.name || crc != entry.crc || size != entry.size || compressed != entry.size || offset != entry.offset) {
                invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "central entry for ${entry.name} disagrees with its local header")
            }
            signature = cursor.u32()
        }
        val centralSize = cursor.position - 4 - start
        if (signature != ZipFormat.END_OF_CENTRAL_DIRECTORY.toLong()) invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "central directory has extra entries")
        val disk = cursor.u16()
        val centralDisk = cursor.u16()
        val onDisk = cursor.u16()
        val total = cursor.u16()
        val size = cursor.u32()
        val offset = cursor.u32()
        val comment = cursor.u16()
        if (disk != 0 || centralDisk != 0 || onDisk != seen.size || total != seen.size ||
            size != centralSize || offset != start || comment != 0
        ) {
            invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "end of central directory disagrees with the archive")
        }
    }

    private fun <T> open(pkg: Path, block: (Cursor) -> T): T {
        val metadata = fs.metadataOrNull(pkg) ?: invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "no file $pkg")
        if (!metadata.isRegularFile) invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "not a regular file $pkg")
        if (metadata.size > limits.maxPackageBytes) invalid(InvalidPackageReason.TOO_LARGE, "${metadata.size} bytes")
        return try {
            fs.source(pkg).buffered().use { block(Cursor(it)) }
        } catch (e: EOFException) {
            invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "unexpected end of file")
        }
    }

    private inline fun <T> Sink?.useOrNull(block: (Sink?) -> T): T =
        if (this == null) block(null) else use { block(it) }

    private companion object {
        const val MAX_NAME = 255
        val FLAT_NAME = Regex("""[A-Za-z0-9._-]{1,255}""")
    }
}
