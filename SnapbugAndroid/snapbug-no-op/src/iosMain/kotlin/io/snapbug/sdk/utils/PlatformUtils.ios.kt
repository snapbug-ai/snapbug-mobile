package io.snapbug.sdk.utils

import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import kotlin.time.TimeSource

actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

actual fun currentTimeNanos(): Long = TimeSource.Monotonic.markNow().elapsedNow().inWholeNanoseconds

actual fun createThrowableFromClassName(className: String): Throwable? = RuntimeException("Error: $className")
