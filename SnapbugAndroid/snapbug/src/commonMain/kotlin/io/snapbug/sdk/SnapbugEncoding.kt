package io.snapbug.sdk

import io.snapbug.sdk.dsl.SnapbugMarker
import kotlinx.serialization.modules.EmptySerializersModule
import kotlinx.serialization.modules.SerializersModule

@SnapbugMarker
interface SnapbugEncoding {

    val serializersModule: SerializersModule

}

@SnapbugMarker
internal class DefaultEncoding() : SnapbugEncoding {
    override val serializersModule: SerializersModule
        get() = EmptySerializersModule()
}