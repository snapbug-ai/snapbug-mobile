package io.snapbug.sdk.pairing

import android.content.Context
import io.snapbug.sdk.SnapbugContext

private const val PREFS_NAME = "snapbug_pairing"
private const val KEY = "pairing"

internal actual fun createPairingStore(context: SnapbugContext): PairingStore =
    object : PairingStore {
        private val prefs =
            context.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        override fun read(): String? = prefs.getString(KEY, null)

        override fun write(value: String?) {
            prefs.edit().apply {
                if (value == null) remove(KEY) else putString(KEY, value)
            }.apply()
        }
    }

private const val LOBBY_ID_KEY = "lobby_id"

internal actual fun createLobbyIdStore(context: SnapbugContext): PairingStore =
    object : PairingStore {
        private val prefs =
            context.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        override fun read(): String? = prefs.getString(LOBBY_ID_KEY, null)

        override fun write(value: String?) {
            prefs.edit().apply {
                if (value == null) remove(LOBBY_ID_KEY) else putString(LOBBY_ID_KEY, value)
            }.apply()
        }
    }
