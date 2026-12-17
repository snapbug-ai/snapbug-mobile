package io.snapbug.recorder.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Optional Google sign-in (GoogleAuthBridge) -> StateFlow<AuthState>. The app works fully without
 * signing in: relay admits `role=mobile` by room code without a token, and a Google token, if
 * present, is only passed along as relayToken (identity for contacts).
 */
class AuthManager(
    private val prefs: AuthPrefs,
    private val googleBridge: GoogleAuthBridge?,
    scope: CoroutineScope? = null,
) {
    // lazy: construction must not touch Dispatchers.Main when googleBridge == null
    // (host unit tests without a bridge/signOut have no Main dispatcher and never need one).
    private val managerScope: CoroutineScope by lazy { scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main) }

    private val _state = MutableStateFlow<AuthState>(AuthState.Initializing)
    val state: StateFlow<AuthState> = _state

    private var googleSession: GoogleSessionStatus.SignedIn? = null

    init {
        current = this
    }

    fun start() {
        // Older versions stored a license-key sign-in session; that sign-in is gone, so just wipe
        // the saved data (never parse or use it).
        runCatching { prefs.clearLegacySession() }

        if (googleBridge == null) {
            recompute()
            return
        }
        // Don't resolve to SignedOut synchronously: the bridge may not have emitted its first terminal
        // status yet, and we would briefly flash SignedOut on cold start. Stay Initializing and let the
        // collector handle the first terminal status.
        managerScope.launch {
            googleBridge.statusFlow.collect { status ->
                // Loading (initialization or token refresh) doesn't change the known state: check BEFORE
                // mutating googleSession so the last-known-good session isn't overwritten.
                if (status is GoogleSessionStatus.Loading) return@collect
                googleSession = status as? GoogleSessionStatus.SignedIn
                recompute()
            }
        }
    }

    fun signOut() {
        googleSession = null
        googleBridge?.let { bridge -> managerScope.launch { runCatching { bridge.signOut() } } }
        recompute()
    }

    /** Bearer for relay/TURN: the live Google session token, or null (relay admits mobile without it). */
    fun currentAccessToken(): String? = googleSession?.accessToken

    private fun recompute() {
        val google = googleSession
        _state.value = if (google != null) {
            AuthState.SignedIn(label = google.email ?: "Google")
        } else {
            AuthState.SignedOut
        }
    }

    companion object {
        /** Global access point for passing the current access token to the SDK. */
        var current: AuthManager? = null
            private set
    }
}
