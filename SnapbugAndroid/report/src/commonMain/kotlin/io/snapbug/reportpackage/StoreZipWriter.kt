package io.snapbug.reportpackage

import kotlinx.io.Buffer
import kotlinx.io.Sink
import kotlinx.io.readByteArray
import kotlinx.io.writeIntLe
import kotlinx.io.writeShortLe

internal object ZipFormat {
    const val LOCAL_HEADER = 0x04034b50
    const val CENTRAL_HEADER = 0x02014b50
    const val END_OF_CENTRAL_DIRECTORY = 0x06054b50
    const val VERSION = 10
    const val METHOD_STORE = 0
    /** 1980-01-01: время записи в пакет не пишем, чтобы одинаковый вход давал одинаковые байты. */
    const val DOS_DATE = (1 shl 5) or 1
    const val MAX_ENTRY_BYTES = 0xFFFFFFFFL - 1
    /** Фиксированная часть локального заголовка без имени файла и данных: сигнатура..extra length. */
    const val LOCAL_HEADER_SIZE = 30L
    /** Фиксированная часть записи центрального каталога без имени файла. */
    const val CENTRAL_HEADER_SIZE = 46L
    /** Размер записи «конец центрального каталога» без комментария (мы его не пишем). */
    const val EOCD_SIZE = 22L
    /** Верхняя граница беззнакового 32-битного поля zip. */
    const val MAX_UINT32 = 0xFFFFFFFFL
}

/**
 * Низкоуровневый писатель STORE-zip. Имена не проверяет: этим занимается
 * [ReportPackageWriter], а тесты читателя через этот класс собирают заведомо плохие архивы.
 * Всё, что уходит в [out], попутно хешируется — дайджест готового файла получается без
 * второго прохода.
 */
internal class StoreZipWriter(private val out: Sink) {

    private class CentralEntry(val name: ByteArray, val crc: Long, val size: Long, val offset: Long)

    inner class EntryOutput internal constructor() {
        internal val crc = Crc32()
        internal var count = 0L

        fun write(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
            crc.update(bytes, offset, length)
            count += length
            emit(bytes, offset, length)
        }
    }

    private val entries = mutableListOf<CentralEntry>()
    private val sha = Sha256Hasher()
    private var written = 0L
    private var finished = false

    fun addEntry(name: String, size: Long, crc: Long, data: (EntryOutput) -> Unit) {
        check(!finished) { "archive already finished" }
        require(size in 0..ZipFormat.MAX_ENTRY_BYTES) { "entry $name: size $size" }
        val nameBytes = name.encodeToByteArray()
        val offset = written
        emit(header {
            writeIntLe(ZipFormat.LOCAL_HEADER)
            writeShortLe(ZipFormat.VERSION.toShort())
            writeShortLe(0) // flags
            writeShortLe(ZipFormat.METHOD_STORE.toShort())
            writeShortLe(0) // time
            writeShortLe(ZipFormat.DOS_DATE.toShort())
            writeIntLe(crc.toInt())
            writeIntLe(size.toInt())
            writeIntLe(size.toInt())
            writeShortLe(nameBytes.size.toShort())
            writeShortLe(0) // extra
            write(nameBytes)
        })
        val output = EntryOutput()
        data(output)
        // Файл мог поменяться между замером и копированием: такой пакет врал бы в
        // манифесте, поэтому сборка падает, а не пишет несовпадающие данные.
        check(output.count == size) { "entry $name: declared $size bytes, wrote ${output.count}" }
        check(output.crc.value == crc) { "entry $name: content changed while writing" }
        entries += CentralEntry(nameBytes, crc, size, offset)
    }

    fun finish(): PackageDigest {
        check(!finished) { "archive already finished" }
        finished = true
        val centralStart = written
        for (e in entries) {
            emit(header {
                writeIntLe(ZipFormat.CENTRAL_HEADER)
                writeShortLe(ZipFormat.VERSION.toShort()) // made by
                writeShortLe(ZipFormat.VERSION.toShort()) // needed
                writeShortLe(0) // flags
                writeShortLe(ZipFormat.METHOD_STORE.toShort())
                writeShortLe(0)
                writeShortLe(ZipFormat.DOS_DATE.toShort())
                writeIntLe(e.crc.toInt())
                writeIntLe(e.size.toInt())
                writeIntLe(e.size.toInt())
                writeShortLe(e.name.size.toShort())
                writeShortLe(0) // extra
                writeShortLe(0) // comment
                writeShortLe(0) // disk
                writeShortLe(0) // internal attributes
                writeIntLe(0) // external attributes
                writeIntLe(u32(e.offset))
                write(e.name)
            })
        }
        val centralSize = written - centralStart
        emit(header {
            writeIntLe(ZipFormat.END_OF_CENTRAL_DIRECTORY)
            writeShortLe(0)
            writeShortLe(0)
            writeShortLe(entries.size.toShort())
            writeShortLe(entries.size.toShort())
            writeIntLe(u32(centralSize))
            writeIntLe(u32(centralStart))
            writeShortLe(0)
        })
        out.flush()
        return PackageDigest(written, sha.hexDigest())
    }

    /** Проверенное сужение до беззнакового 32-битного поля zip: молчаливый .toInt() на переполнении
     *  писал бы битую запись каталога вместо отказа. */
    private fun u32(value: Long): Int {
        require(value in 0..ZipFormat.MAX_UINT32) { "value $value does not fit in a 32-bit zip field" }
        return value.toInt()
    }

    private fun header(block: Buffer.() -> Unit): ByteArray = Buffer().apply(block).readByteArray()

    private fun emit(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
        out.write(bytes, offset, offset + length)
        sha.update(bytes, offset, length)
        written += length
    }
}
