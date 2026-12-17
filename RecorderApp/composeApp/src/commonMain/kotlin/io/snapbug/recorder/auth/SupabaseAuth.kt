package io.snapbug.recorder.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.compose.auth.ComposeAuth
import io.github.jan.supabase.compose.auth.googleNativeLogin
import io.github.jan.supabase.createSupabaseClient
import io.snapbug.recorder.connection.PairingEnvironment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Supabase (Google Sign-In) bridge on top of supabase-kt. One [SupabaseClient] per environment
 * (Prod/Dev), created lazily only if the project keys are set (see [SupabaseEnvConfig]); otherwise
 * Google sign-in is just hidden (see [bridge] -> null) and neither build nor runtime fails.
 *
 * Platform deep link handling (Android and Apple both use `SupabaseClient.handleDeeplinks` from
 * auth-kt 3.6.0, which has variants for both source sets) lives next to it, in the platform source sets.
 */
object SupabaseAuth {

    private val clients = mutableMapOf<PairingEnvironment, SupabaseClient>()

    fun clientOrNull(env: PairingEnvironment): SupabaseClient? {
        val project = SupabaseEnvConfig.forEnvironment(env)
        if (!project.isConfigured()) return null
        return clients.getOrPut(env) {
            createSupabaseClient(supabaseUrl = project.url, supabaseKey = project.anonKey) {
                install(Auth) {
                    scheme = "snapbug-recorder"
                    host = "auth"
                }
                install(ComposeAuth) {
                    if (SupabaseEnvConfig.googleServerClientId.isNotBlank()) {
                        googleNativeLogin(serverClientId = SupabaseEnvConfig.googleServerClientId)
                    }
                }
            }
        }
    }

    fun bridge(env: PairingEnvironment): GoogleAuthBridge? {
        val client = clientOrNull(env) ?: return null
        return object : GoogleAuthBridge {
            override val statusFlow: Flow<GoogleSessionStatus> =
                client.auth.sessionStatus.map { status ->
                    when (status) {
                        is SessionStatus.Initializing -> GoogleSessionStatus.Loading
                        is SessionStatus.Authenticated -> GoogleSessionStatus.SignedIn(
                            email = status.session.user?.email,
                            accessToken = status.session.accessToken,
                        )
                        // RefreshFailure: a session exists but didn't refresh (offline etc.).
                        // Don't drop it: keep using the cached accessToken.
                        is SessionStatus.RefreshFailure -> {
                            val cached = client.auth.currentSessionOrNull()
                            if (cached != null) {
                                GoogleSessionStatus.SignedIn(cached.user?.email, cached.accessToken)
                            } else {
                                GoogleSessionStatus.SignedOut
                            }
                        }
                        is SessionStatus.NotAuthenticated -> GoogleSessionStatus.SignedOut
                    }
                }

            override suspend fun signOut() {
                runCatching { client.auth.signOut() }
            }
        }
    }
}
