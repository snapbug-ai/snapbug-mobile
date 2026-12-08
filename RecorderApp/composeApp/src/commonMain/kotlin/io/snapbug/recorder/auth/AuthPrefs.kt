package io.snapbug.recorder.auth

/**
 * Локальное хранилище auth-состояния. Сейчас вход только через Google (сессию хранит supabase-kt),
 * так что здесь остаётся одна обязанность — вычистить данные упразднённого входа по ключу,
 * которые могли остаться на устройстве от старых версий приложения.
 */
interface AuthPrefs {
    /** Удаляет сохранённую сессию и machine-id старого входа по ключу. Идемпотентно, не бросает. */
    fun clearLegacySession()
}

expect fun createAuthPrefs(): AuthPrefs
