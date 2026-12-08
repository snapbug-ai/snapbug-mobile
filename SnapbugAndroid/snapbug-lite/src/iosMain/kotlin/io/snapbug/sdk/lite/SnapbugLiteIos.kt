package io.snapbug.sdk.lite

import io.snapbug.reportcore.ReportQueue
import io.snapbug.reportcore.ReportStore
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ManifestGeometry
import io.snapbug.reportpackage.ReportSource
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSLocale
import platform.Foundation.NSLog
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.currentLocale
import platform.Foundation.localeIdentifier
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIDevice
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIScreen
import platform.posix.memcpy
import platform.posix.uname
import platform.posix.utsname
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr

/** One arrow drawn on the screenshot, in normalized [0..1] image coordinates. */
class SnapbugLiteArrow(val fromX: Double, val fromY: Double, val toX: Double, val toY: Double)

/**
 * Delivery for iOS `snapbug-lite`; what is on screen (shake, screenshot, the report sheet and
 * the arrow editor) is [LiteIosReporter], started by `SnapbugDebugFeedbackIos.start`. This
 * owns delivery — the same [ReportStore] / [ReportQueue] /
 * [LiteRuntime] pipeline and `.snapbug` package as Android, uploaded to the License Server
 * inbox by [UrlSessionPackageTransport].
 *
 * Connectivity is the app being active, like Android's foreground signal: the queue flushes on
 * every activation and right after a new report; a failed upload waits for the next one.
 */
@OptIn(ExperimentalForeignApi::class)
object SnapbugLiteIos {

    private const val TAG = "SnapbugLite"
    private const val JPEG_FALLBACK_QUALITY = 0.85

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> log("uncaught: ${e.message}") },
    )
    private val connected = MutableStateFlow(false)
    private val storeOpened = CompletableDeferred<Boolean>()
    private var store: ReportStore? = null
    private var runtime: LiteRuntime? = null

    /** `ReportStore.open()` failed: lite is inert for this process (no sheet, no sends). */
    private var storeFailed = false

    /**
     * Starts delivery with the ingest key from `Info.plist` (`SnapbugKey`). Returns `false`
     * (and stays inert) without a valid `sb_pub_…` key. Idempotent; call on the main thread.
     */
    fun start(ingestKey: String?, serverUrl: String?): Boolean {
        if (runtime != null) return true
        val key = ingestKey?.takeIf { it.startsWith(LiteInbox.INGEST_KEY_PREFIX) }
        if (key == null) {
            log("not started: missing/invalid SnapbugKey in Info.plist")
            return false
        }
        val server = serverUrl?.takeIf { it.isNotBlank() } ?: LiteInbox.DEFAULT_SERVER
        if (!server.startsWith("https://")) log("SnapbugServer ($server) is not https:// — fine for local dev only")

        val newStore = ReportStore(Path(reportsDir()), maxBytes = LiteRuntime.DEFAULT_CAP_BYTES)
        val queue = ReportQueue(newStore, UrlSessionPackageTransport(server, key)) { message, e ->
            log(message + (e?.let { ": ${it.message}" } ?: ""))
        }
        val newRuntime = LiteRuntime(newStore, queue, scope, log = ::log)
        store = newStore
        runtime = newRuntime
        scope.launch {
            val ok = try {
                newStore.open()
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("ReportStore.open failed; snapbug-lite is inert for this process: ${e.message}")
                storeFailed = true
                false
            }
            storeOpened.complete(ok)
            if (ok) newRuntime.start(connected)
        }
        observeAppState()
        return true
    }

    /** Whether lite can take a report — started, and its store did not fail to open. The wrapper
     *  ignores shakes and `report()` otherwise. */
    val isStarted: Boolean get() = runtime != null && !storeFailed

    /**
     * Packages the report and hands it to the queue. [completion] runs on the main thread with
     * `true` once the package is queued (it uploads now or on a later activation), `false` if it
     * could not be written. Device facts are read here, so call on the main thread.
     */
    fun submit(
        description: String,
        screen: String?,
        screenshotPng: NSData,
        annotatedPng: NSData?,
        arrows: List<SnapbugLiteArrow>,
        completion: (Boolean) -> Unit,
    ) {
        val meta = collectMeta(screen)
        val reportId = NSUUID().UUIDString.lowercase()
        val createdAtMs = (NSDate().timeIntervalSince1970 * 1000).toLong()
        val annotations = arrows.mapIndexed { i, a ->
            ManifestAnnotation(
                screenshot = 0,
                type = "arrow",
                id = "ann_0_$i",
                geometry = ManifestGeometry(
                    normalized = true,
                    fromX = a.fromX.toFloat(),
                    fromY = a.fromY.toFloat(),
                    toX = a.toX.toFloat(),
                    toY = a.toY.toFloat(),
                ),
            )
        }
        scope.launch {
            val ok = try {
                write(reportId, createdAtMs, description, screenshotPng, annotatedPng, annotations, meta)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("submit failed: ${e.message}")
                false
            }
            withContext(Dispatchers.Main) { completion(ok) }
        }
    }

    /** PNG first; over the inbox limit — once more as JPEG; still over — dropped (`false`).
     *  See [LiteReportWriter.writeWithinLimit]. */
    private suspend fun write(
        reportId: String,
        createdAtMs: Long,
        description: String,
        screenshotPng: NSData,
        annotatedPng: NSData?,
        annotations: List<ManifestAnnotation>,
        meta: LiteMeta,
    ): Boolean {
        val currentRuntime = runtime ?: return false
        val dir = store?.dir ?: return false
        if (!storeOpened.await()) return false
        val pkg = LiteReportWriter().writeWithinLimit(
            dir = dir,
            reportId = reportId,
            createdAtMs = createdAtMs,
            description = description,
            annotations = annotations,
            meta = meta,
            log = ::log,
        ) { asJpeg ->
            EncodedScreenshots(
                screenshot = (if (asJpeg) screenshotPng.asJpeg() else screenshotPng).toByteArray(),
                annotated = annotatedPng?.let { if (asJpeg) it.asJpeg() else it }?.toByteArray(),
            )
        } ?: return false
        currentRuntime.submit(pkg)
        return true
    }

    private fun observeAppState() {
        val center = NSNotificationCenter.defaultCenter
        val main = NSOperationQueue.mainQueue
        center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, main) { _ -> connected.value = true }
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, main) { _ -> connected.value = false }
        connected.value = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
    }

    private fun reportsDir(): String {
        val base = NSFileManager.defaultManager
            .URLsForDirectory(NSApplicationSupportDirectory, NSUserDomainMask)
            .firstOrNull()
            ?.let { (it as NSURL).path }
            ?: (NSHomeDirectory() + "/Library/Application Support")
        return "$base/snapbug-lite/reports"
    }

    private fun collectMeta(screen: String?): LiteMeta {
        val info = NSBundle.mainBundle.infoDictionary
        val osVersion = UIDevice.currentDevice.systemVersion
        val landscape = UIScreen.mainScreen.bounds.useContents { size.width > size.height }
        return LiteMeta(
            source = ReportSource.IOS_SDK,
            platform = "ios",
            appPackage = NSBundle.mainBundle.bundleIdentifier ?: "unknown",
            versionName = info?.get("CFBundleShortVersionString") as? String,
            versionCode = info?.get("CFBundleVersion") as? String,
            screen = screen,
            manufacturer = "Apple",
            model = hardwareModel(),
            osVersion = osVersion,
            sdkInt = osVersion.substringBefore('.').toIntOrNull() ?: 0,
            locale = NSLocale.currentLocale.localeIdentifier,
            orientation = if (landscape) "landscape" else "portrait",
        )
    }

    /** `iPhone16,1`-style identifier (the simulator reports the device it simulates). */
    private fun hardwareModel(): String {
        (NSProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"] as? String)?.let { return it }
        return memScoped {
            val name = alloc<utsname>()
            uname(name.ptr)
            name.machine.toKString()
        }.ifBlank { UIDevice.currentDevice.model }
    }

    private fun NSData.toByteArray(): ByteArray {
        val size = length.toInt()
        val bytes = ByteArray(size)
        if (size > 0) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
        return bytes
    }

    private fun NSData.asJpeg(): NSData = UIImage.imageWithData(this)
        ?.let { UIImageJPEGRepresentation(it, JPEG_FALLBACK_QUALITY) }
        ?: this

    /** The message IS the format: a Kotlin String passed as a variadic `%@` argument is not an
     *  NSString, and NSLog crashes on it. */
    private fun log(message: String) = NSLog("$TAG: $message".replace("%", "%%"))
}
