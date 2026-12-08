package io.snapbug.sdk.debugfeedback.internal

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.NSUUID
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.timeZoneWithAbbreviation
import platform.UIKit.UIDevice

internal actual fun generateTaskId(): String {
    val ts = currentTimeMillis()
    val short = NSUUID().UUIDString.take(6)
    return "fb-$ts-$short"
}

internal actual fun currentTimeMillis(): Long =
    (NSDate().timeIntervalSince1970 * 1000).toLong()

internal actual fun buildDeviceContext(): JsonObject = buildJsonObject {
    val device = UIDevice.currentDevice
    put("manufacturer", JsonPrimitive("Apple"))
    put("model", JsonPrimitive(device.model))
    put("os_version", JsonPrimitive(device.systemVersion))
    put("device_name", JsonPrimitive(device.name))
    put("platform", JsonPrimitive("ios"))
}

internal actual fun logWarning(tag: String, message: String) {
    println("⚠️ $tag: $message")
}

internal actual fun logError(tag: String, message: String, throwable: Throwable?) {
    println("❌ $tag: $message")
    throwable?.printStackTrace()
}

private val ISO_FORMATTER = NSDateFormatter().apply {
    dateFormat = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
    timeZone = NSTimeZone.timeZoneWithAbbreviation("UTC")!!
    locale = NSLocale("en_US_POSIX")
}

internal actual fun isoTimestamp(millis: Long): String =
    ISO_FORMATTER.stringFromDate(
        NSDate.dateWithTimeIntervalSince1970(millis / 1000.0),
    )
