package io.snapbug.sdk.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule

object SnapbugEncoder {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = false

        serializersModule = SerializersModule {

        }
    }
}