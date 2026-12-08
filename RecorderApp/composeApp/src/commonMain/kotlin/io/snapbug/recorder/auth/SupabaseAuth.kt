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
 * Мост Supabase (Google Sign-In) поверх supabase-kt. Один [SupabaseClient] на окружение
 * (Prod/Dev), лениво создаётся только если ключи проекта заполнены (см. [SupabaseEnvConfig]) —
 * иначе Google-вход просто скрыт (см. [bridge] -> null), сборка/рантайм не падают.
 *
 * Платформенная обработка deep link (Android и Apple используют `SupabaseClient.handleDeeplinks`
 * из auth-kt 3.6.0 — библиотека имеет варианты в обоих source set'ах; см. отчёт задачи R4)
 * живёт рядом, в платформенных source set'ах.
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
                        // RefreshFailure: сессия есть, но не обновилась (оффлайн и т.п.) —
                        // по спеке НЕ выкидываем: используем закешированный accessToken.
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
