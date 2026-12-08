package io.snapbug.sdk.lite

import io.snapbug.reportcore.DeliveryOutcome
import io.snapbug.reportcore.PackageTransport
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.io.files.Path
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.Foundation.uploadTaskWithRequest
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.darwin.NSObject
import kotlin.coroutines.resume

/**
 * iOS twin of the Android `HttpsPackageTransport`: `POST /api/inbox?reportId=…` with the
 * package file as the body and the ingest key in `X-Snapbug-Key`. Outcomes come from
 * [LiteInbox.outcome]; a transport error (no network, timeout, TLS) is a transient
 * [DeliveryOutcome.Failed]. Redirects are refused ([NoRedirects]) — a 3xx is just a failure.
 */
@OptIn(ExperimentalAtomicApi::class)
internal class UrlSessionPackageTransport(
    private val serverUrl: String,
    private val ingestKey: String,
    timeoutSeconds: Double = 30.0,
) : PackageTransport {

    private val session = NSURLSession.sessionWithConfiguration(
        NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
            timeoutIntervalForRequest = timeoutSeconds
        },
        delegate = NoRedirects(),
        delegateQueue = null,
    )

    override suspend fun deliver(reportId: String, pkg: Path, size: Long, sha256: String): DeliveryOutcome {
        val url = NSURL.URLWithString(inboxUrl(reportId))
            ?: return DeliveryOutcome.Rejected("bad_server_url")
        val request = NSMutableURLRequest.requestWithURL(url).apply {
            setHTTPMethod("POST")
            // Never log the ingest key; it only ever goes into this request header.
            setValue(ingestKey, forHTTPHeaderField = "X-Snapbug-Key")
            setValue("application/octet-stream", forHTTPHeaderField = "Content-Type")
        }
        // An upload started just before the app goes to the background gets the time iOS allows
        // to finish, instead of being suspended until the next activation.
        val app = UIApplication.sharedApplication
        var background = UIBackgroundTaskInvalid
        val ended = AtomicInt(0)
        fun endBackground() {
            if (ended.compareAndSet(0, 1)) app.endBackgroundTask(background)
        }
        background = app.beginBackgroundTaskWithExpirationHandler { endBackground() }
        return suspendCancellableCoroutine { cont ->
            val task = session.uploadTaskWithRequest(request, fromFile = NSURL.fileURLWithPath(pkg.toString())) { _, response, error ->
                endBackground()
                val outcome = if (error != null) {
                    DeliveryOutcome.Failed(error.localizedDescription)
                } else {
                    LiteInbox.outcome((response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: -1, reportId)
                }
                if (cont.isActive) cont.resume(outcome)
            }
            // One handler only: a continuation rejects a second one with IllegalStateException,
            // which failed every upload before it started.
            cont.invokeOnCancellation {
                task.cancel()
                endBackground()
            }
            task.resume()
        }
    }

    /** [reportId] is a UUID `SnapbugLiteIos` made itself — URL-safe as is. */
    private fun inboxUrl(reportId: String): String = serverUrl.trimEnd('/') + "/api/inbox?reportId=" + reportId
}

/** Refuses every redirect, so a 3xx comes back as the response itself. */
private class NoRedirects : NSObject(), NSURLSessionTaskDelegateProtocol {
    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        willPerformHTTPRedirection: NSHTTPURLResponse,
        newRequest: NSURLRequest,
        completionHandler: (NSURLRequest?) -> Unit,
    ) = completionHandler(null)
}
