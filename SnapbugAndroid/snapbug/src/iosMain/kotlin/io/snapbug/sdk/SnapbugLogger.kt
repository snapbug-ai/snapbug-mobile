package io.snapbug.sdk

actual object SnapbugLogger {
    actual var enabled = false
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