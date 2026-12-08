package io.snapbug.sdk.plugins.deeplinks

import io.snapbug.sdk.SnapbugEncoding
import io.snapbug.sdk.dsl.SnapbugMarker
import kotlinx.serialization.modules.SerializersModule

@SnapbugMarker
internal class SnapbugDeeplinkEncoding : SnapbugEncoding {
    override val serializersModule: SerializersModule = SerializersModule {}
}
