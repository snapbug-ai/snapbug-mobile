package io.snapbug.sdk

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob

/*
 * Deliberately the same file name as the live module's SnapbugConfiguration.kt.
 *
 * Kotlin/Native names the ObjC facade for top-level functions after the file, so `startSnapbug`
 * living in SnapbugNoOpCore.kt was exported as `SnapbugNoOpCoreKt.startSnapbug` while the live
 * framework exports `SnapbugConfigurationKt.startSnapbug`. Same Kotlin API, different Objective-C
 * symbol — Swift and Objective-C callers compiled against the live framework failed to compile
 * against the no-op one, which defeats the point of a no-op.
 */

class SnapbugConfiguration internal constructor(
    internal val context: SnapbugContext,
) {
    var serverHost: String? = null
    var relayHost: String? = null
    var roomCode: String? = null
    var relayToken: String? = null

    /** No-op twin of the live SDK's `projectKey` — same public API, does nothing. */
    var projectKey: String? = null

    /** No-op twin of the live SDK's `ownRelayHost` — same public API, does nothing. */
    var ownRelayHost: String? = null

    internal val plugins: MutableMap<String, (SnapbugConfig) -> SnapbugPlugin> = mutableMapOf()

    fun <Config : SnapbugPluginConfig, Plugin : SnapbugPlugin> install(
        factory: SnapbugPluginFactory<Config, Plugin>,
        configure: Config.() -> Unit = {},
    ) {
        plugins[factory.pluginId] = { snapbugConfig ->
            val config = factory.createConfig(context).apply(configure)
            factory.install(pluginConfig = config, snapbugConfig = snapbugConfig)
        }
    }
}

data class SnapbugConfig internal constructor(
    val context: SnapbugContext,
    val scope: CoroutineScope,
)

fun startSnapbug(context: SnapbugContext, block: SnapbugConfiguration.() -> Unit) {
    val configuration = SnapbugConfiguration(context).apply(block)
    val config = SnapbugConfig(
        context = context,
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    )
    Snapbug.instance = Snapbug(
        plugins = configuration.plugins.values.map { it.invoke(config) },
    )
}
