package io.snapbug.sdk

actual object SnapbugLogger {
    actual var enabled = false
    // The "SnapbugLogger" tag is load-bearing: the Logs plugin's console hook
    // drops lines containing it so the SDK's own logs never echo back forever.
    private const val TAG = "SnapbugLogger"

    actual fun logError(text: String, throwable: Throwable?) {
        if(enabled) {
            println("ERROR $TAG: $text")
            throwable?.printStackTrace()
        }
    }

    actual fun log(text: String) {
        if(enabled) {
            println("$TAG: $text")
        }
    }
}
