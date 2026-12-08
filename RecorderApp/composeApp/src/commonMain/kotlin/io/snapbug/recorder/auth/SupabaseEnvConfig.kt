package io.snapbug.recorder.auth

import io.snapbug.recorder.connection.PairingEnvironment

data class SupabaseProject(val url: String, val anonKey: String)

fun SupabaseProject.isConfigured(): Boolean = url.isNotBlank() && anonKey.isNotBlank()

/**
 * Ключи Supabase-проектов. Значения вписывает владелец после создания проектов
 * (см. Prerequisites). Пустые строки = Google Sign-In скрыт; приложение работает и без входа.
 */
object SupabaseEnvConfig {
    private val prod = SupabaseProject(
        url = "https://sfubuecvcajbqoctfwrz.supabase.co",
        anonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InNmdWJ1ZWN2Y2FqYnFvY3Rmd3J6Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTA0NTE5NjUsImV4cCI6MjEwNjAyNzk2NX0.uEVEox4d1JufcJ5AbnL0ZDRYY4ZtZST_8KTmAG6EflU", // gitleaks:allow — public anon key, ships in every app build
    )
    private val dev = SupabaseProject(
        url = "https://puagkttjwgqlivvgimdw.supabase.co",
        anonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InB1YWdrdHRqd2dxbGl2dmdpbWR3Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTA0NTE5NTEsImV4cCI6MjEwNjAyNzk1MX0.vb2G46UaDG2U2CIcPnkwjc_IRfT_wYuSiw-ey2eLqcA", // gitleaks:allow — public anon key, ships in every app build
    )

    /** Web OAuth Client ID из Google Cloud Console — для нативного Android-логина. */
    const val googleServerClientId: String = ""

    fun forEnvironment(env: PairingEnvironment): SupabaseProject = when (env) {
        PairingEnvironment.Prod -> prod
        PairingEnvironment.Dev -> dev
    }
}
