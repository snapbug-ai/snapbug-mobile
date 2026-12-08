package io.snapbug.sdk.pairing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class LobbyInstallIdTest {
    private class FakeStore(var value: String? = null) : PairingStore {
        override fun read(): String? = value
        override fun write(value: String?) { this.value = value }
    }

    @Test fun madeOnceAndKept() {
        val store = FakeStore()
        val first = lobbyInstallId(store)
        assertTrue(Regex("^lb_[0-9a-f]{32}$").matches(first), first)
        assertEquals(first, store.value)
        assertEquals(first, lobbyInstallId(store))
    }

    @Test fun twoInstallsGetDifferentIds() {
        assertNotEquals(lobbyInstallId(FakeStore()), lobbyInstallId(FakeStore()))
    }

    @Test fun aCorruptStoredValueIsReplaced() {
        val store = FakeStore("android-id-1234")
        val id = lobbyInstallId(store) { "lb_" + "0".repeat(32) }
        assertEquals("lb_" + "0".repeat(32), id)
        assertEquals(id, store.value)
    }
}
