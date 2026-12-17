package io.snapbug.recorder.auth

sealed interface AuthState {
    data object Initializing : AuthState
    data object SignedOut : AuthState
    data class SignedIn(val label: String) : AuthState
}

/** Abstraction over the Supabase session, so AuthManager logic doesn't depend on supabase-kt. */
sealed interface GoogleSessionStatus {
    data object Loading : GoogleSessionStatus
    data object SignedOut : GoogleSessionStatus
    data class SignedIn(val email: String?, val accessToken: String) : GoogleSessionStatus
}

interface GoogleAuthBridge {
    val statusFlow: kotlinx.coroutines.flow.Flow<GoogleSessionStatus>
    suspend fun signOut()
}
