package io.snapbug.sdk.plugins.crashreporter

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.plugins.crashreporter.model.CrashReportDataModel
import io.snapbug.sdk.plugins.crashreporter.model.crashReportFromJson
import io.snapbug.sdk.plugins.crashreporter.model.toJson
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

internal interface SnapbugCrashReporterDataSource {
    fun saveCrash(crash: CrashReportDataModel)
    fun loadPendingCrashes(): List<CrashReportDataModel>
    fun deleteCrash(crashId: String)
}

/**
 * The raw file operations of the crash directory, one file per crash.
 * [writeAtomically] must never leave a half written file under [name]: a crash is written while
 * the process is being torn down, and the next launch has to either see the whole crash or none.
 */
internal interface CrashFileIo {
    fun list(): List<String>
    fun read(name: String): String?
    fun writeAtomically(name: String, text: String)
    fun delete(name: String)
}

internal class CrashFileStore(private val io: CrashFileIo) : SnapbugCrashReporterDataSource {

    override fun saveCrash(crash: CrashReportDataModel) {
        try {
            io.writeAtomically(fileName(crash.crashId), crash.toJson())
        } catch (t: Throwable) {
            SnapbugLogger.logError("Error saving crash", t)
        }
    }

    override fun loadPendingCrashes(): List<CrashReportDataModel> = try {
        io.list()
            .filter { it.endsWith(SUFFIX) }
            .mapNotNull { name ->
                // A read that fails is not a broken crash: the file may just be unavailable right
                // now (iOS keeps Documents locked until the first unlock after a reboot). Keep it
                // for the next connection.
                val text = try {
                    io.read(name)
                } catch (t: Throwable) {
                    null
                } ?: return@mapNotNull null
                crashReportFromJson(text).also { crash ->
                    if (crash == null) {
                        // Read fine but does not decode: it would fail every connection from now
                        // on and never be sent, so it goes.
                        SnapbugLogger.log("Dropping undecodable crash report: $name")
                        runCatching { io.delete(name) }
                    }
                }
            }
    } catch (t: Throwable) {
        SnapbugLogger.logError("Error loading pending crashes", t)
        emptyList()
    }

    override fun deleteCrash(crashId: String) {
        try {
            io.delete(fileName(crashId))
        } catch (t: Throwable) {
            SnapbugLogger.logError("Failed to delete crash report: $crashId", t)
        }
    }

    private fun fileName(crashId: String) = "$crashId$SUFFIX"

    private companion object {
        const val SUFFIX = ".json"
    }
}

internal expect fun buildSnapbugCrashReporterDataSource(context: SnapbugContext): SnapbugCrashReporterDataSource

internal data class CrashInfo(
    val type: String,
    val message: String,
    val stackTrace: String,
    val threadName: String? = null,
    val screen: String? = null,
)

/** What the device was running when it crashed; gathered once at install, not in the dying process. */
internal data class CrashEnvironment(
    val appVersion: String? = null,
    val deviceModel: String? = null,
    val osVersion: String? = null,
)

internal expect fun crashEnvironment(context: SnapbugContext): CrashEnvironment

/**
 * Installs the platform crash handlers. Called at most once per process — see
 * [CrashHandlerInstallation]; implementations may assume it.
 */
internal expect fun setupUncaughtExceptionHandler(
    context: SnapbugContext,
    onCrash: (CrashInfo) -> Unit,
)

/** `1.2.0 (42)`; either part may be missing, and a missing part is left out, never printed as `null`. */
internal fun formatAppVersion(name: String?, build: String?): String? {
    val version = name?.takeIf { it.isNotBlank() }
    val code = build?.takeIf { it.isNotBlank() }
    return when {
        version != null && code != null -> "$version ($code)"
        else -> version ?: code
    }
}

/**
 * Keeps the platform handlers installed once per process, whatever the number of plugin
 * installs. A handler installed twice chains into itself: on Android every crash was saved
 * twice, and on iOS the NSException handler became its own "previous" handler and recursed
 * until the stack died. A later install only redirects crashes to its own sink.
 */
@OptIn(ExperimentalAtomicApi::class)
internal object CrashHandlerInstallation {
    private val installed = AtomicInt(0)
    private var sink: ((CrashInfo) -> Unit)? = null

    fun install(
        installPlatformHandler: ((CrashInfo) -> Unit) -> Unit,
        onCrash: (CrashInfo) -> Unit,
    ) {
        sink = onCrash
        if (installed.compareAndSet(0, 1)) {
            installPlatformHandler { info -> sink?.invoke(info) }
        }
    }

    internal fun resetForTest() {
        installed.store(0)
        sink = null
    }
}
