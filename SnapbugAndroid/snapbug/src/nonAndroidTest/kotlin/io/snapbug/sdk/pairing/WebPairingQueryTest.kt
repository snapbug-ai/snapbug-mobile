package io.snapbug.sdk.pairing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WebPairingQueryTest {

    @Test
    fun `reads a complete pairing out of a location search string`() {
        assertEquals(
            PairingState("license-dev.snapbug.ai", "287591"),
            parseWebPairingQuery("?snapbug_relay=license-dev.snapbug.ai&snapbug_room=287591"),
        )
    }

    @Test
    fun `tolerates a missing leading question mark`() {
        assertEquals(
            PairingState("license.snapbug.ai", "123456"),
            parseWebPairingQuery("snapbug_relay=license.snapbug.ai&snapbug_room=123456"),
        )
    }

    /** A local daemon is addressed host:port, and a colon must be encoded in a query. */
    @Test
    fun `percent-decodes the relay host so a port survives`() {
        assertEquals(
            PairingState("localhost:8090", "123456"),
            parseWebPairingQuery("?snapbug_relay=localhost%3A8090&snapbug_room=123456"),
        )
    }

    /** The pairing rides along with whatever query the host app already uses. */
    @Test
    fun `ignores unrelated parameters around it`() {
        assertEquals(
            PairingState("license.snapbug.ai", "123456"),
            parseWebPairingQuery("?utm_source=x&snapbug_relay=license.snapbug.ai&room=999&snapbug_room=123456&debug"),
        )
    }

    /**
     * Half a pairing can never reach the relay. Accepting one would leave the SDK
     * looking configured while stranded on the dead direct path.
     */
    @Test
    fun `rejects a partial pairing`() {
        assertNull(parseWebPairingQuery("?snapbug_relay=license.snapbug.ai"))
        assertNull(parseWebPairingQuery("?snapbug_room=123456"))
        assertNull(parseWebPairingQuery("?snapbug_relay=&snapbug_room=123456"))
        assertNull(parseWebPairingQuery("?snapbug_relay=license.snapbug.ai&snapbug_room="))
    }

    /** The host app's own `relay`/`room` must not be mistaken for a pairing. */
    @Test
    fun `ignores unprefixed parameters`() {
        assertNull(parseWebPairingQuery("?relay=license.snapbug.ai&room=123456"))
    }

    @Test
    fun `treats an absent or empty query as no pairing`() {
        assertNull(parseWebPairingQuery(null))
        assertNull(parseWebPairingQuery(""))
        assertNull(parseWebPairingQuery("?"))
    }

    /** A malformed escape must degrade, not throw: the SDK is a guest on the page. */
    @Test
    fun `leaves a malformed percent escape verbatim`() {
        assertEquals(
            PairingState("host%zz", "123456"),
            parseWebPairingQuery("?snapbug_relay=host%zz&snapbug_room=123456"),
        )
    }
}
