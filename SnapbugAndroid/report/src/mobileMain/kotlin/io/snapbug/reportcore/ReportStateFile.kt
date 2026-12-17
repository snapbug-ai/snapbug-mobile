package io.snapbug.reportcore

import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * `state.json`: reportId → [ReportState]. Written to a temp file and renamed. An unreadable file
 * yields an empty map: on open the store rebuilds state from the packages themselves (all become
 * `pending`; the desktop is idempotent by reportId, so a resend is harmless).
 */
@InternalSnapbugApi
class ReportStateFile(private val fs: FileSystem, private val file: Path) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    fun load(): Map<String, ReportState> {
        if (!fs.exists(file)) return emptyMap()
        return try {
            json.decodeFromString<Map<String, ReportState>>(fs.source(file).buffered().use { it.readString() })
        } catch (e: SerializationException) {
            emptyMap()
        } catch (e: IllegalArgumentException) {
            emptyMap()
        } catch (e: IOException) {
            // The file exists but can't be read (race with delete, damaged file system): same as
            // broken JSON, an empty map; state is rebuilt from the packages.
            emptyMap()
        }
    }

    fun save(states: Map<String, ReportState>) {
        val parent = requireNotNull(file.parent) { "state file $file has no parent" }
        val temp = Path(parent, file.name + ".tmp")
        try {
            fs.sink(temp).buffered().use { it.writeString(json.encodeToString(states)) }
            fs.atomicMove(temp, file)
        } catch (e: Throwable) {
            runCatching { fs.delete(temp, mustExist = false) }
            throw e
        }
    }
}
