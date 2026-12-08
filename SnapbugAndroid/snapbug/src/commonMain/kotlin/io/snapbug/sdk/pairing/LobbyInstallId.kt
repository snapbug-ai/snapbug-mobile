package io.snapbug.sdk.pairing

import io.snapbug.sdk.SnapbugContext
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private val LOBBY_ID = Regex("^lb_[0-9a-f]{32}$")

/**
 * The name this app install goes by in its project's lobby: random, made once and kept on the
 * device. Not the hardware id, for two reasons. `ANDROID_ID` is shared by every app signed with
 * one key, so two debug apps of a company shared one lobby row and one room (SNA-129). And the
 * phone authenticates to the lobby only with the public `sb_pub_` key, so whoever knows the id
 * can claim its room (SNA-128): a hardware id leaks through reports and device lists, this one is
 * known only to the lobby server and the desktops holding the project's secret key.
 */
@OptIn(ExperimentalUuidApi::class)
internal fun lobbyInstallId(store: PairingStore, newId: () -> String = { "lb_" + Uuid.random().toHexString() }): String =
    store.read()?.takeIf { LOBBY_ID.matches(it) } ?: newId().also(store::write)

internal expect fun createLobbyIdStore(context: SnapbugContext): PairingStore
