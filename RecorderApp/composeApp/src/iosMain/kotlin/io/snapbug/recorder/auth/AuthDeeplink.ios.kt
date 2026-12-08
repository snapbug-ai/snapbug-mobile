package io.snapbug.recorder.auth

import io.github.jan.supabase.auth.handleDeeplinks
import io.snapbug.recorder.connection.RelayEnvironment
import platform.Foundation.NSURL

/** Вызывается из Swift (onOpenURL) для завершения OAuth-редиректа Supabase. */
fun handleAuthDeeplink(url: NSURL) {
    SupabaseAuth.clientOrNull(RelayEnvironment.current)?.handleDeeplinks(url)
}
