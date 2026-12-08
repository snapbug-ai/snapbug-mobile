package io.snapbug.recorder.connection

import android.util.Base64

internal actual fun encodeBase64(bytes: ByteArray): String =
    Base64.encodeToString(bytes, Base64.NO_WRAP)
