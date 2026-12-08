package io.snapbug.sdk.model

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal class SnapbugMessageToServer(
    val deviceName: String,
    val deviceId: String,
    val plugin: String,
    val method: String,
    val body: String,
    val appName: String,
    val appPackageName: String,
    val appInstance: Long, // app launch id / when the app has been launched
    val platform: String, // android, ios, desktop
    val versionName: String, // ex: 1.3.0
)

internal fun SnapbugMessageToServer.toSnapbugMessageToServer(): String {
    return SnapbugEncoder.json.encodeToString(this)
}
