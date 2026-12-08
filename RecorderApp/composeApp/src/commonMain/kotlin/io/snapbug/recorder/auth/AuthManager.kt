package io.snapbug.recorder.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Необязательный вход через Google (GoogleAuthBridge) -> StateFlow<AuthState>. Приложение
 * полностью работает без входа: relay пускает `role=mobile` по room-коду без токена, а
 * Google-токен, если он есть, лишь передаётся как relayToken (идентичность для контактов).
 */
class AuthManager(
    private val prefs: AuthPrefs,
    private val googleBridge: GoogleAuthBridge?,
    scope: CoroutineScope? = null,
) {
    // lazy: конструирование не должно трогать Dispatchers.Main, если googleBridge == null
    // (в host-unit-тестах без бриджа/signOut Main-диспетчер недоступен и никогда не нужен).
    private val managerScope: CoroutineScope by lazy { scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main) }

    private val _state = MutableStateFlow<AuthState>(AuthState.Initializing)
    val state: StateFlow<AuthState> = _state

    private var googleSession: GoogleSessionStatus.SignedIn? = null

    init {
        current = this
    }

    fun start() {
        // Старые версии хранили сессию входа по лицензионному ключу — такого входа больше нет,
        // сохранённые данные просто вычищаем (не парсим и не используем).
        runCatching { prefs.clearLegacySession() }

        if (googleBridge == null) {
            recompute()
            return
        }
        // Не решаем синхронно в SignedOut: бридж мог ещё не выдать первый (терминальный) статус,
        // и мы бы на мгновение мигнули SignedOut при холодном старте. Остаёмся Initializing,
        // коллектор разрулит первый терминальный статус.
        managerScope.launch {
            googleBridge.statusFlow.collect { status ->
                // Loading (инициализация или рефреш токена) не меняет известное состояние:
                // проверяем ДО мутации googleSession, чтобы не затереть last-known-good сессию.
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

    /** Bearer для relay/TURN: токен живой Google-сессии или null (relay пускает mobile без него). */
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
        /** Глобальная точка доступа для проброса текущего access-токена в SDK. */
        var current: AuthManager? = null
            private set
    }
}
