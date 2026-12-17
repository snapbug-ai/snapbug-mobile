package io.snapbug.recorder.broadcast

import io.snapbug.recorder.capture.HandoffGate
import io.snapbug.recorder.capture.IncomingCapture
import io.snapbug.recorder.capture.RECORDINGS_DIR
import io.snapbug.recorder.capture.finishedRecordings
import io.snapbug.sdk.SnapbugLogger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.staticCFunction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.CoreFoundation.CFNotificationCenterAddObserver
import platform.CoreFoundation.CFNotificationCenterGetDarwinNotifyCenter
import platform.CoreFoundation.CFNotificationCenterRemoveObserver
import platform.CoreFoundation.CFNotificationSuspensionBehaviorDeliverImmediately
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.timeIntervalSinceNow
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** Hands recordings finished by the broadcast extension to the app, one at a time. */
@OptIn(ExperimentalForeignApi::class)
class BroadcastInbox {
    private val _incoming = MutableStateFlow<IncomingCapture?>(null)
    val incoming: StateFlow<IncomingCapture?> = _incoming
    private val gate = HandoffGate()

    private val observer = NSNotificationCenter.defaultCenter.addObserverForName(
        UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue,
    ) { _ -> importNext() }

    // The extension pings this when it renames a finished file while the app is already foreground.
    private val selfRef = StableRef.create(this)

    init {
        CFNotificationCenterAddObserver(
            CFNotificationCenterGetDarwinNotifyCenter(),
            selfRef.asCPointer(),
            staticCFunction { _, observerPtr, _, _, _ ->
                val inbox = observerPtr?.asStableRef<BroadcastInbox>()?.get() ?: return@staticCFunction
                dispatch_async(dispatch_get_main_queue()) { inbox.importNext() }
            },
            CFStringCreateWithCString(null, READY_NOTIFICATION, kCFStringEncodingUTF8),
            null,
            CFNotificationSuspensionBehaviorDeliverImmediately,
        )
        purgeOldImports()
        importNext()
    }

    /** The app took the capture; the next one waits for [requestNext]. */
    fun consumed() {
        _incoming.value = null
    }

    /** Home is showing: hand over the next finished recording, if any. */
    fun requestNext() {
        if (gate.homeShown(slotEmpty = _incoming.value == null)) importNext()
    }

    /** A non-Home screen opened: hold recordings back until Home shows again. */
    fun homeHidden() = gate.homeHidden()

    fun close() {
        NSNotificationCenter.defaultCenter.removeObserver(observer)
        CFNotificationCenterRemoveObserver(CFNotificationCenterGetDarwinNotifyCenter(), selfRef.asCPointer(), null, null)
        selfRef.dispose()
    }

    /** Moves the oldest finished recording out of the App Group into our caches dir. */
    private fun importNext() {
        if (!gate.mayImport(slotEmpty = _incoming.value == null)) return
        val fm = NSFileManager.defaultManager
        val dirPath = fm.containerURLForSecurityApplicationGroupIdentifier(APP_GROUP)
            ?.URLByAppendingPathComponent(RECORDINGS_DIR)?.path ?: return
        val names = fm.contentsOfDirectoryAtPath(dirPath, null)?.map { it as String } ?: return
        val caches = cachesDir()
        for (name in finishedRecordings(names)) {
            val target = "$caches/$name"
            fm.removeItemAtPath(target, null)
            if (fm.moveItemAtPath("$dirPath/$name", target, null)) {
                gate.published()
                _incoming.value = IncomingCapture.Video(target)
                return
            }
            // Keep it for the next attempt, but don't let it block the queue.
            SnapbugLogger.log("BroadcastInbox: could not move $name, will retry")
        }
    }

    private fun purgeOldImports() {
        val fm = NSFileManager.defaultManager
        val caches = cachesDir()
        val names = fm.contentsOfDirectoryAtPath(caches, null)?.map { it as String } ?: return
        for (name in names) {
            if (!name.startsWith("rec-") || !name.endsWith(".mp4")) continue
            val modified = fm.attributesOfItemAtPath("$caches/$name", null)?.get(NSFileModificationDate) as? NSDate
            if (modified != null && -modified.timeIntervalSinceNow > MAX_IMPORT_AGE_SECONDS) {
                fm.removeItemAtPath("$caches/$name", null)
            }
        }
    }

    private fun cachesDir(): String =
        NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String

    private companion object {
        const val APP_GROUP = "group.io.snapbug.recorder"
        const val READY_NOTIFICATION = "io.snapbug.recorder.recordingReady"
        const val MAX_IMPORT_AGE_SECONDS = 7 * 24 * 3600.0
    }
}
