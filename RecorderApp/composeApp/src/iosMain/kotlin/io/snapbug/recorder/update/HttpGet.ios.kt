package io.snapbug.recorder.update

import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLSession
import platform.Foundation.NSString
import platform.Foundation.NSURLResponse
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import kotlin.coroutines.resume

@Suppress("CAST_NEVER_SUCCEEDS")
internal actual suspend fun httpGet(url: String): String? = suspendCancellableCoroutine { cont ->
    val nsUrl = NSURL.URLWithString(url) ?: run { cont.resume(null); return@suspendCancellableCoroutine }
    val request = NSURLRequest.requestWithURL(nsUrl)
    val task = NSURLSession.sharedSession.dataTaskWithRequest(
        request = request,
        completionHandler = { data: NSData?, _: NSURLResponse?, error: platform.Foundation.NSError? ->
            if (error != null || data == null) {
                cont.resume(null)
            } else {
                val str = NSString.create(data = data, encoding = NSUTF8StringEncoding) as? String
                cont.resume(str)
            }
        }
    )
    cont.invokeOnCancellation { task.cancel() }
    task.resume()
}
