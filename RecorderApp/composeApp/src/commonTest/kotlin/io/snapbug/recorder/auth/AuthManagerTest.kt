package io.snapbug.recorder.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Имитирует хранилище, в котором от старой версии осталась сессия входа по ключу. */
private class FakeAuthPrefs(var legacySession: String? = null) : AuthPrefs {
    var clearCalls = 0
    override fun clearLegacySession() {
        clearCalls++
        legacySession = null
    }
}

private class ThrowingAuthPrefs : AuthPrefs {
    override fun clearLegacySession() = error("storage unavailable")
}

private class FakeGoogleBridge(
    initial: GoogleSessionStatus = GoogleSessionStatus.SignedOut,
) : GoogleAuthBridge {
    val status = MutableStateFlow(initial)
    var signedOut = false
    override val statusFlow = status
    override suspend fun signOut() { signedOut = true }
}

private const val LEGACY_LICENSE_SESSION =
    """{"accessToken":"jwt-old","expiresAtMillis":4102444800000,"tier":"PRO","maskedKey":"SNAP-****-****-90AB"}"""

class AuthManagerTest {

    @Test
    fun startsSignedOutWithoutGoogle() = runTest {
        val manager = AuthManager(FakeAuthPrefs(), googleBridge = null)
        manager.start()
        assertIs<AuthState.SignedOut>(manager.state.value)
        assertNull(manager.currentAccessToken())
    }

    @Test
    fun staleLicenseSessionIsClearedAndIgnored() = runTest {
        val prefs = FakeAuthPrefs(legacySession = LEGACY_LICENSE_SESSION)
        val manager = AuthManager(prefs, googleBridge = null)
        manager.start()
        assertIs<AuthState.SignedOut>(manager.state.value)
        assertNull(manager.currentAccessToken())
        assertNull(prefs.legacySession)
        assertEquals(1, prefs.clearCalls)
    }

    @Test
    fun failingLegacyCleanupDoesNotCrashStart() = runTest {
        val manager = AuthManager(ThrowingAuthPrefs(), googleBridge = null)
        manager.start()
        assertIs<AuthState.SignedOut>(manager.state.value)
    }

    @Test
    fun googleSessionSignsIn() = runTest {
        val bridge = FakeGoogleBridge()
        val manager = AuthManager(FakeAuthPrefs(), googleBridge = bridge, scope = backgroundScope)
        manager.start()
        bridge.status.value = GoogleSessionStatus.SignedIn(email = "qa@example.com", accessToken = "sb-token")
        kotlinx.coroutines.yield()
        val signedIn = assertIs<AuthState.SignedIn>(manager.state.value)
        assertEquals("qa@example.com", signedIn.label)
        assertEquals("sb-token", manager.currentAccessToken())
    }

    @Test
    fun googleSessionIgnoresStaleLicenseSession() = runTest {
        val bridge = FakeGoogleBridge()
        val prefs = FakeAuthPrefs(legacySession = LEGACY_LICENSE_SESSION)
        val manager = AuthManager(prefs, googleBridge = bridge, scope = backgroundScope)
        manager.start()
        kotlinx.coroutines.yield()
        assertIs<AuthState.SignedOut>(manager.state.value)
        assertNull(manager.currentAccessToken())

        bridge.status.value = GoogleSessionStatus.SignedIn(email = "qa@example.com", accessToken = "sb-token")
        kotlinx.coroutines.yield()
        assertEquals("sb-token", manager.currentAccessToken())
        assertNull(prefs.legacySession)
    }

    @Test
    fun staysInitializingWhileGoogleLoadingThenSignsIn() = runTest {
        val bridge = FakeGoogleBridge(initial = GoogleSessionStatus.Loading)
        val manager = AuthManager(FakeAuthPrefs(), googleBridge = bridge, scope = backgroundScope)
        manager.start()
        // Cold start: bridge hasn't resolved yet -> must NOT flicker to SignedOut.
        assertIs<AuthState.Initializing>(manager.state.value)

        bridge.status.value = GoogleSessionStatus.SignedIn(email = "qa@example.com", accessToken = "sb-token")
        kotlinx.coroutines.yield()
        assertIs<AuthState.SignedIn>(manager.state.value)
        assertEquals("sb-token", manager.currentAccessToken())
    }

    @Test
    fun staysInitializingWhileGoogleLoadingThenSignsOut() = runTest {
        val bridge = FakeGoogleBridge(initial = GoogleSessionStatus.Loading)
        val manager = AuthManager(FakeAuthPrefs(), googleBridge = bridge, scope = backgroundScope)
        manager.start()
        assertIs<AuthState.Initializing>(manager.state.value)

        bridge.status.value = GoogleSessionStatus.SignedOut
        kotlinx.coroutines.yield()
        assertIs<AuthState.SignedOut>(manager.state.value)
    }

    @Test
    fun laterGoogleLoadingKeepsSignedInStateAndToken() = runTest {
        val bridge = FakeGoogleBridge()
        val manager = AuthManager(FakeAuthPrefs(), googleBridge = bridge, scope = backgroundScope)
        manager.start()
        bridge.status.value = GoogleSessionStatus.SignedIn(email = "qa@example.com", accessToken = "sb-token")
        kotlinx.coroutines.yield()
        assertIs<AuthState.SignedIn>(manager.state.value)

        // Later re-emission of Loading (e.g. token refresh) must NOT regress the signed-in
        // state or null out the token.
        bridge.status.value = GoogleSessionStatus.Loading
        kotlinx.coroutines.yield()

        assertIs<AuthState.SignedIn>(manager.state.value)
        assertEquals("sb-token", manager.currentAccessToken())
    }

    @Test
    fun signOutClearsGoogleSession() = runTest {
        val bridge = FakeGoogleBridge()
        val manager = AuthManager(FakeAuthPrefs(), googleBridge = bridge, scope = backgroundScope)
        manager.start()
        bridge.status.value = GoogleSessionStatus.SignedIn(email = "qa@example.com", accessToken = "sb-token")
        kotlinx.coroutines.yield()

        manager.signOut()
        kotlinx.coroutines.yield()
        assertIs<AuthState.SignedOut>(manager.state.value)
        assertNull(manager.currentAccessToken())
        assertEquals(true, bridge.signedOut)
    }
}
