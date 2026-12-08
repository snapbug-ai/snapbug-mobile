package io.snapbug.sdk.utils

expect fun currentTimeMillis(): Long

expect fun currentTimeNanos(): Long

expect fun createThrowableFromClassName(className: String): Throwable?

