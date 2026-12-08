package io.snapbug.sdk.pairing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PairingPersistenceTest {

    /** In-memory stand-in for the platform key-value store. */
    private class FakeStore(var value: String? = null) : PairingStore {
        override fun read(): String? = value
        override fun write(value: String?) { this.value = value }
    }

    @Test
    fun `save then load round-trips a complete pairing`() {
        val store = FakeStore()
        val p = PairingPersistence(store)

        p.save(relayHost = "license-dev.snapbug.ai", roomCode = "287591")

        assertEquals(PairingState("license-dev.snapbug.ai", "287591"), p.load())
    }

    @Test
    fun `save with a missing half clears the slot`() {
        val store = FakeStore()
        val p = PairingPersistence(store)
        p.save("license-dev.snapbug.ai", "287591")

        // Unpairing (updateRelay(null, null)) must wipe the persisted pairing so a
        // later restart does not silently reconnect to an old room.
        p.save(relayHost = null, roomCode = null)

        assertNull(store.value)
        assertNull(p.load())
    }

    @Test
    fun `save with only relayHost does not persist a partial pairing`() {
        val store = FakeStore()
        val p = PairingPersistence(store)

        p.save(relayHost = "license-dev.snapbug.ai", roomCode = null)

        assertNull(store.value)
        assertNull(p.load())
    }

    @Test
    fun `load returns null on garbage`() {
        val p = PairingPersistence(FakeStore(value = "not json at all"))
        assertNull(p.load())
    }

    @Test
    fun `load returns null on a partially-decoded pairing missing roomCode`() {
        // A complete-looking JSON that is still unusable: relay needs BOTH halves.
        val p = PairingPersistence(FakeStore(value = """{"relayHost":"license-dev.snapbug.ai"}"""))
        assertNull(p.load())
    }

    @Test
    fun `load returns null on blank`() {
        assertNull(PairingPersistence(FakeStore(value = "   ")).load())
    }

    @Test
    fun `the source round-trips and is absent in old JSON`() {
        val store = FakeStore()
        val p = PairingPersistence(store)
        p.save("license.snapbug.ai", "123456", PairingSource.LOBBY)
        assertEquals(PairingState("license.snapbug.ai", "123456", PairingSource.LOBBY), p.load())

        // Written by an SDK before the lobby: no source field → manual (keeps its QR pairing).
        store.value = """{"relayHost":"license.snapbug.ai","roomCode":"123456"}"""
        assertEquals(PairingSource.MANUAL, p.load()?.source)

        // A source from a future SDK must not wipe the pairing.
        store.value = """{"relayHost":"license.snapbug.ai","roomCode":"123456","source":"future"}"""
        assertEquals(PairingState("license.snapbug.ai", "123456", PairingSource.MANUAL), p.load())
    }
}
