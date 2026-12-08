package io.snapbug.sdk

expect object SnapbugLogger {
    var enabled: Boolean
    fun logError(text: String, throwable: Throwable?)
    fun log(text: String)
}