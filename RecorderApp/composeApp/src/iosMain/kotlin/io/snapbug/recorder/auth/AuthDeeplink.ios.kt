package io.snapbug.recorder.auth

import io.github.jan.supabase.auth.handleDeeplinks
import io.snapbug.recorder.connection.RelayEnvironment
import platform.Foundation.NSURL

/** Called from Swift (onOpenURL) to complete the Supabase OAuth redirect. */
fun handleAuthDeeplink(url: NSURL) {
    SupabaseAuth.clientOrNull(RelayEnvironment.current)?.handleDeeplinks(url)
}
