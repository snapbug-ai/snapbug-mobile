package io.snapbug.sdk

import io.snapbug.sdk.client.SnapbugClient
import io.snapbug.sdk.client.WebRtcTransportBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.SupervisorJob

class SnapbugConfiguration internal constructor(
    internal val context: SnapbugContext,
) {

    /**
     * Override the server host (IP or hostname) that the SDK connects to.
     * By default, the SDK connects to `localhost` which works for emulators
     * and same-machine setups. Set this to the desktop's LAN IP when running
     * on a physical device (e.g. `"192.168.1.42"`).
     */
    var serverHost: String? = null

    /**
     * Relay server host for remote connections (e.g. `"relay.snapbug.ai"`).
     * When set together with [roomCode], the SDK will try direct connection first
     * and fall back to relay if direct fails.
     */
    var relayHost: String? = null

    /**
     * Room code for relay connection (6-digit code from Desktop).
     * Must be set together with [relayHost].
     */
    var roomCode: String? = null

    /**
     * Optional auth token forwarded to the relay's mobile-join.
     * Forward-compat only: the relay does not require a token today, so
     * leaving this `null` (the default) produces the exact same relay URL
     * as every previously published SDK version.
     */
    var relayToken: String? = null

    /**
     * Optional WebRTC transport bridge for P2P DataChannel connections.
     * Set by platform-specific startup code (e.g. `snapbug-all` androidMain).
     * When non-null and relay is configured, the SDK will try WebRTC first.
     */
    var webRtcTransport: WebRtcTransportBridge? = null

    /**
     * Project key (`sb_pub_…`, from the desktop's project settings — the same key as the release
     * inbox). With it the phone joins its project's lobby and connects to whichever desktop took
     * it, without QR or code. Null — pairing as before.
     */
    var projectKey: String? = null

    /**
     * Your organization's own relay (self-hosted Snapbug, e.g. `"snapbug.corp.example:443"`).
     * When set, a typed six-digit code and the project lobby ([projectKey]) go only to this
     * relay — the public `license.snapbug.ai` is never contacted. A scanned QR code still
     * connects wherever it points. Null — the public relays.
     */
    var ownRelayHost: String? = null

    internal val plugins: MutableMap<String, (SnapbugConfig) -> SnapbugPlugin> = mutableMapOf()

    /**
     * Install a plugin with the given [factory] and optional [configure] block.
     */
    fun <Config : SnapbugPluginConfig, Plugin : SnapbugPlugin> install(
        factory: SnapbugPluginFactory<Config, Plugin>,
        configure: Config.() -> Unit = {}
    ) {
        plugins[factory.pluginId] = { snapbugConfig ->
            val config = factory.createConfig(context)
                .apply { configure() }

            factory.install(
                pluginConfig = config,
                snapbugConfig = snapbugConfig
            )
        }
    }
}

@ConsistentCopyVisibility
data class SnapbugConfig internal constructor(
    val context: SnapbugContext,
    val scope: CoroutineScope,
    val client: SnapbugClient
)

fun startSnapbug(context: SnapbugContext, block: SnapbugConfiguration.() -> Unit) {
    val configuration = SnapbugConfiguration(context).apply(block)

    val config = SnapbugConfig(
        context = context,
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        client = SnapbugClient(
            context = context,
            serverHost = configuration.serverHost,
            relayHost = configuration.relayHost,
            roomCode = configuration.roomCode,
            webRtcTransport = configuration.webRtcTransport,
            relayToken = configuration.relayToken,
            ownRelayHost = configuration.ownRelayHost,
        ),
    )

    Snapbug.instance = Snapbug(
        config = config,
        plugins = configuration.plugins.values.map { it.invoke(config) },
    )

    configuration.projectKey?.takeIf { it.startsWith("sb_pub_") }?.let { key ->
        Snapbug.instance?.startLobby(key)
    }
}
