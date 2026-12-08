package io.snapbug.sdk.pairing

import io.snapbug.sdk.SnapbugContext
import platform.Foundation.NSUserDefaults

private const val KEY = "snapbug_pairing"

internal actual fun createPairingStore(context: SnapbugContext): PairingStore =
    object : PairingStore {
        private val defaults = NSUserDefaults.standardUserDefaults

        override fun read(): String? = defaults.stringForKey(KEY)

        override fun write(value: String?) {
            if (value == null) defaults.removeObjectForKey(KEY) else defaults.setObject(value, KEY)
        }
    }

private const val LOBBY_ID_KEY = "snapbug_lobby_id"

internal actual fun createLobbyIdStore(context: SnapbugContext): PairingStore =
    object : PairingStore {
        private val defaults = NSUserDefaults.standardUserDefaults

        override fun read(): String? = defaults.stringForKey(LOBBY_ID_KEY)

        override fun write(value: String?) {
            if (value == null) defaults.removeObjectForKey(LOBBY_ID_KEY) else defaults.setObject(value, LOBBY_ID_KEY)
        }
    }
