@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package io.snapbug.sdk.network.core.mapper

import kotlin.io.encoding.Base64

/** Base64-encodes image [bytes] when capture is [enabled] and the payload is within [maxBytes]; else null. */
fun encodeImageOrNull(bytes: ByteArray?, enabled: Boolean, maxBytes: Long): String? {
    if (!enabled || bytes == null) return null
    if (bytes.size > maxBytes) return null
    return Base64.encode(bytes)
}
