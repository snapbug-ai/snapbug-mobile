package io.snapbug.sdk.device

import io.snapbug.sdk.*
import io.snapbug.sdk.plugins.device.SnapbugDevice as CoreSnapbugDevice
import io.snapbug.sdk.plugins.device.SnapbugDevicePlugin as CoreSnapbugDevicePlugin

class SnapbugDeviceConfig : SnapbugPluginConfig

/**
 * Snapbug Device Plugin.
 */
object SnapbugDevice : SnapbugPluginFactory<SnapbugDeviceConfig, SnapbugDevicePlugin> {
    override val name: String = "Device"
    override val pluginId: String = Protocol.ToDevice.Device.Plugin

    override fun createConfig(context: SnapbugContext) = SnapbugDeviceConfig()

    override fun install(
        pluginConfig: SnapbugDeviceConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugDevicePlugin {
        val corePlugin = CoreSnapbugDevice.install(
            pluginConfig = io.snapbug.sdk.plugins.device.SnapbugDeviceConfig(),
            snapbugConfig = snapbugConfig
        )
        return SnapbugDevicePluginWrapper(corePlugin)
    }
}

interface SnapbugDevicePlugin : SnapbugPlugin {
    suspend fun registerWithSerial(serial: String)
}

private class SnapbugDevicePluginWrapper(
    private val delegate: CoreSnapbugDevicePlugin,
) : SnapbugDevicePlugin {
    override val key: String get() = delegate.key
    override suspend fun registerWithSerial(serial: String) = delegate.registerWithSerial(serial)
    override suspend fun onMessageReceived(method: String, body: String) = delegate.onMessageReceived(method, body)
    override suspend fun onConnectedToServer() = delegate.onConnectedToServer()
}
