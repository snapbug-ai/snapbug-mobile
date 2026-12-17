package io.snapbug.recorder.auth

/**
 * Local auth storage. Sign-in is Google-only (supabase-kt keeps the session), so the only job
 * left here is wiping data of the removed key-based sign-in that older app versions left behind.
 */
interface AuthPrefs {
    /** Removes the saved session and machine-id of the old key-based sign-in. Idempotent, never throws. */
    fun clearLegacySession()
}

expect fun createAuthPrefs(): AuthPrefs
