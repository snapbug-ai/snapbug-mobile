package io.snapbug.sdk.debugfeedback.internal

import android.os.Build
import android.util.Log
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

internal actual fun generateTaskId(): String {
    val ts = System.currentTimeMillis()
    val short = UUID.randomUUID().toString().take(6)
    return "fb-$ts-$short"
}

internal actual fun currentTimeMillis(): Long = System.currentTimeMillis()

internal actual fun buildDeviceContext(): JsonObject = buildJsonObject {
    put("manufacturer", JsonPrimitive(Build.MANUFACTURER))
    put("model", JsonPrimitive(Build.MODEL))
    put("os_version", JsonPrimitive(Build.VERSION.RELEASE))
    put("sdk", JsonPrimitive(Build.VERSION.SDK_INT))
    put("platform", JsonPrimitive("android"))
}

internal actual fun logWarning(tag: String, message: String) {
    Log.w(tag, message)
}

internal actual fun logError(tag: String, message: String, throwable: Throwable?) {
    if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
}

private val ISO_FORMAT: ThreadLocal<java.text.SimpleDateFormat> = ThreadLocal.withInitial {
    java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.ROOT).apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC")
    }
}

internal actual fun isoTimestamp(millis: Long): String =
    ISO_FORMAT.get()!!.format(java.util.Date(millis))
