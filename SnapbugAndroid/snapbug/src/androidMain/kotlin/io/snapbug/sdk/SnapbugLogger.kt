package io.snapbug.sdk

import android.util.Log

actual object SnapbugLogger {
    actual var enabled = false
    internal const val TAG = "SnapbugLogger"

    actual fun logError(text: String, throwable: Throwable?) {
        if(enabled) {
            Log.e(TAG, text, throwable)
        }
    }

    actual fun log(text: String) {
        if(enabled) {
            Log.d(TAG, text)
        }
    }
}