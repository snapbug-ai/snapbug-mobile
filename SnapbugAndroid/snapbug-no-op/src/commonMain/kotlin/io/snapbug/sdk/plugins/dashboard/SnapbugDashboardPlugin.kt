package io.snapbug.sdk.plugins.dashboard

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory

class SnapbugDashboardConfig : SnapbugPluginConfig

/**
 * Narrower than the live twin on purpose: there the factory is typed to a
 * `SnapbugDashboardPlugin` exposing `registerDashboard(DashboardConfig)`, and mirroring that
 * would mean duplicating the whole `DashboardConfig` → `ContainerConfig` → element-config model
 * tree here, for a type nobody names on the consumer side. Dashboards are declared through the
 * `snapbugDashboard(id) { … }` DSL, which this module already stubs out, and installing the
 * plugin — the one thing `Snapbug.start()` does with this object — is identical either way.
 */
object SnapbugDashboard : SnapbugPluginFactory<SnapbugDashboardConfig, SnapbugPlugin> {
    override val name: String = "Dashboard"
    override val pluginId: String = Protocol.ToDevice.Dashboard.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugDashboardConfig()
    override fun install(
        pluginConfig: SnapbugDashboardConfig,
        snapbugConfig: SnapbugConfig,
    ): SnapbugPlugin = SnapbugDashboardNoOpImpl()
}

internal class SnapbugDashboardNoOpImpl : SnapbugPlugin {
    override val key: String = Protocol.ToDevice.Dashboard.Plugin
    override suspend fun onMessageReceived(method: String, body: String) = Unit
    override suspend fun onConnectedToServer() = Unit
}
