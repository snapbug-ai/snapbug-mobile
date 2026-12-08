package io.snapbug.sdk.utils

private fun jsDateNow(): Double = js("Date.now()")

private fun jsPerformanceNow(): Double = js("performance.now()")

actual fun currentTimeMillis(): Long = jsDateNow().toLong()

actual fun currentTimeNanos(): Long = (jsPerformanceNow() * 1_000_000.0).toLong()

actual fun createThrowableFromClassName(className: String): Throwable? = null
