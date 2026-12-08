package io.snapbug.sdk.database.core

import io.snapbug.sdk.SnapbugEncoding
import io.snapbug.sdk.database.core.model.fromdevice.DatabaseExecuteResponse
import io.snapbug.sdk.database.core.model.fromdevice.DatabaseExecuteSqlResponse
import io.snapbug.sdk.dsl.SnapbugMarker
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass

@SnapbugMarker
internal class SnapbugDatabaseEncoding : SnapbugEncoding {
    override val serializersModule: SerializersModule
        get() = SerializersModule {
            polymorphic(DatabaseExecuteResponse::class) {
                polymorphic(DatabaseExecuteSqlResponse::class) {
                    subclass(DatabaseExecuteSqlResponse.Insert::class)
                    subclass(DatabaseExecuteSqlResponse.UpdateDelete::class)
                    subclass(DatabaseExecuteSqlResponse.Select::class)
                    subclass(DatabaseExecuteSqlResponse.RawSuccess::class)
                    subclass(DatabaseExecuteSqlResponse.Error::class)

                    defaultDeserializer { DatabaseExecuteSqlResponse.Error.serializer() }
                }
            }
        }
}