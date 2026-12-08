package io.snapbug.sdk.core

import kotlinx.serialization.json.Json

object SnapbugEncoder {
    val json: Json = Json { ignoreUnknownKeys = true }
}
