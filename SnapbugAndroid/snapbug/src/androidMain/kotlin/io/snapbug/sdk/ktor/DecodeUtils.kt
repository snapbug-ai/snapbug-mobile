package io.snapbug.sdk.ktor

import org.brotli.dec.BrotliInputStream
import java.io.InputStream

internal actual fun decodeNetworkBody(bytes: ByteArray, headers: Map<String, String>): String {
    return if (headers.isBrotli()) {
        BrotliInputStream(bytes.inputStream()).use { it.readBytes().toString(Charsets.UTF_8) }
    } else {
        bytes.decodeToString()
    }
}
