@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, ExperimentalAtomicApi::class, ExperimentalNativeApi::class)

package io.snapbug.sdk.plugins.crashreporter

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.setUnhandledExceptionHook
import kotlin.native.terminateWithUnhandledException
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import platform.Foundation.NSBundle
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSException
import platform.Foundation.NSFileManager
import platform.Foundation.NSGetUncaughtExceptionHandler
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSSetUncaughtExceptionHandler
import platform.Foundation.NSString
import platform.Foundation.NSThread
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import platform.UIKit.UIDevice
import platform.posix.SIGABRT
import platform.posix.SIGBUS
import platform.posix.SIGFPE
import platform.posix.SIGILL
import platform.posix.SIGSEGV
import platform.posix.SIGTRAP
import platform.posix.raise
import platform.posix.sigaction
import platform.posix.uname
import platform.posix.utsname

internal class IosCrashFileIo : CrashFileIo {

    private val dir: String by lazy {
        val paths = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true)
        val docs = paths.firstOrNull() as? String ?: ""
        val path = "$docs/snapbug_crashes"
        try {
            NSFileManager.defaultManager.createDirectoryAtPath(
                path,
                withIntermediateDirectories = true,
                attributes = null,
                error = null,
            )
        } catch (t: Throwable) {
            SnapbugLogger.logError("Error creating crashes dir (ios)", t)
        }
        path
    }

    override fun list(): List<String> =
        NSFileManager.defaultManager.contentsOfDirectoryAtPath(dir, error = null)
            .orEmpty()
            .mapNotNull { it as? String }

    override fun read(name: String): String? =
        NSString.stringWithContentsOfFile("$dir/$name", encoding = NSUTF8StringEncoding, error = null)

    override fun writeAtomically(name: String, text: String) {
        // atomically = true writes to a temp file and renames it into place.
        val written = NSString.create(string = text)
            .writeToFile("$dir/$name", atomically = true, encoding = NSUTF8StringEncoding, error = null)
        if (!written) error("Could not write crash report: $name")
    }

    override fun delete(name: String) {
        NSFileManager.defaultManager.removeItemAtPath("$dir/$name", error = null)
    }
}

internal actual fun buildSnapbugCrashReporterDataSource(context: SnapbugContext): SnapbugCrashReporterDataSource =
    CrashFileStore(IosCrashFileIo())

internal actual fun crashEnvironment(context: SnapbugContext): CrashEnvironment {
    val bundle = NSBundle.mainBundle
    val version = bundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String
    val build = bundle.objectForInfoDictionaryKey("CFBundleVersion") as? String
    val device = UIDevice.currentDevice
    return CrashEnvironment(
        appVersion = formatAppVersion(version, build),
        deviceModel = hardwareModel() ?: device.model,
        osVersion = "${device.systemName} ${device.systemVersion}",
    )
}

/** `iPhone15,2` rather than UIDevice's bare `iPhone`; the simulator reports the model it mimics. */
private fun hardwareModel(): String? {
    NSProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"]?.let { return "$it (Simulator)" }
    return memScoped {
        val info = alloc<utsname>()
        if (uname(info.ptr) == 0) info.machine.toKString().takeIf { it.isNotEmpty() } else null
    }
}

private var iosCrashCallback: ((CrashInfo) -> Unit)? = null

// One-shot guard: an unhandled Kotlin exception and an uncaught NSException both end in
// abort() -> SIGABRT, which the POSIX signal handler would otherwise ALSO catch, producing a
// second, stackless report for the same crash. Whichever handler fires first "wins" the
// report; the others still run their mandatory tail (chain to the previous handler / re-raise)
// so the process terminates exactly as it normally would.
private val crashReported = AtomicInt(0)

private fun reportOnce(info: () -> CrashInfo) {
    try {
        if (crashReported.compareAndSet(0, 1)) {
            iosCrashCallback?.invoke(info())
        }
    } catch (t: Throwable) {
        SnapbugLogger.logError("Error in crash handler (ios)", t)
    }
}

private fun currentThreadName(): String {
    val thread = NSThread.currentThread
    val name = thread.name
    return when {
        !name.isNullOrEmpty() -> name
        thread.isMainThread -> "main"
        else -> "background"
    }
}

private var previousKotlinHook: ((Throwable) -> Unit)? = null

// A top-level val, not a lambda built inside setup: the runtime keeps the reference, and a
// stable identity lets tests check that a second install does not chain the hook into itself.
internal val snapbugKotlinHook: (Throwable) -> Unit = { throwable ->
    reportOnce {
        CrashInfo(
            type = throwable::class.simpleName ?: "Throwable",
            message = throwable.message ?: "No message",
            stackTrace = throwable.stackTraceToString(),
            threadName = currentThreadName(),
        )
    }
    val previous = previousKotlinHook
    if (previous != null) {
        previous(throwable)
    } else {
        // Without a hook the runtime prints the exception and aborts; recording the crash must
        // not take that (nor the system crash log) away.
        terminateWithUnhandledException(throwable)
    }
}

private var previousNSHandler: CPointer<CFunction<(NSException?) -> Unit>>? = null

/** The disposition of each fatal signal before ours, restored before re-raising. */
private val previousSignalActions = mutableMapOf<Int, sigaction>()

private val fatalSignals = listOf(SIGABRT, SIGSEGV, SIGBUS, SIGILL, SIGFPE, SIGTRAP)

internal actual fun setupUncaughtExceptionHandler(
    context: SnapbugContext,
    onCrash: (CrashInfo) -> Unit,
) {
    iosCrashCallback = onCrash

    // Unhandled Kotlin exceptions — the bulk of KMP crashes — never raise an NSException. Without
    // this hook they only surfaced through the SIGABRT that follows, as a stackless
    // "Signal 6 / SIGABRT", and the inspector deduplicated every such crash into one.
    previousKotlinHook = setUnhandledExceptionHook(snapbugKotlinHook)

    previousNSHandler = NSGetUncaughtExceptionHandler()
    NSSetUncaughtExceptionHandler(staticCFunction { exception: NSException? ->
        reportOnce {
            CrashInfo(
                type = exception?.name ?: "NSException",
                message = exception?.reason ?: "No reason",
                stackTrace = exception?.callStackSymbols?.joinToString("\n") { it.toString() } ?: "",
                threadName = currentThreadName(),
            )
        }
        previousNSHandler?.invoke(exception)
        Unit
    })

    // Best-effort: also catch fatal POSIX signals (e.g. Swift fatalError()/force-unwrap traps),
    // which do NOT raise an NSException and would otherwise bypass the handlers above.
    //
    // ASYNC-SIGNAL-SAFETY NOTE: calling back into `onCrash` from inside a signal handler is NOT
    // strictly async-signal-safe (it touches the Obj-C runtime and performs file I/O). This is
    // accepted as a best-effort tradeoff — a fully async-signal-safe implementation (raw fd
    // writes only) is out of scope. After recording, the previous disposition is restored and
    // the signal re-raised, so another crash reporter installed before us (Crashlytics, Sentry)
    // still gets it, and the process terminates exactly as it normally would.
    val signalHandler = staticCFunction<Int, Unit> { sig ->
        reportOnce { CrashInfo(type = "Signal $sig", message = signalName(sig), stackTrace = "") }
        val previous = previousSignalActions[sig]
        if (previous != null) {
            sigaction(sig, previous.ptr, null)
        } else {
            platform.posix.signal(sig, null)
        }
        raise(sig)
    }
    fatalSignals.forEach { sig ->
        val previous = nativeHeap.alloc<sigaction>()
        memScoped {
            val action = alloc<sigaction>()
            action.__sigaction_u.__sa_handler = signalHandler
            action.sa_mask = 0u // sigset_t is a plain UInt32 on Darwin: empty mask
            action.sa_flags = 0
            if (sigaction(sig, action.ptr, previous.ptr) == 0) {
                previousSignalActions[sig] = previous
            } else {
                nativeHeap.free(previous.rawPtr)
            }
        }
    }
}

private fun signalName(sig: Int): String = when (sig) {
    SIGABRT -> "SIGABRT"
    SIGSEGV -> "SIGSEGV"
    SIGBUS -> "SIGBUS"
    SIGILL -> "SIGILL"
    SIGFPE -> "SIGFPE"
    SIGTRAP -> "SIGTRAP"
    else -> "SIG$sig"
}
