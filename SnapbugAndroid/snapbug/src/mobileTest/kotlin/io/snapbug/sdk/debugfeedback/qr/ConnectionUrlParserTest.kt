package io.snapbug.sdk.debugfeedback.qr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ConnectionUrlParserTest {

    @Test
    fun `parse relay QR with explicit dev environment`() {
        val info = parseConnectionUrl(
            "snapbug://connect?env=dev&relay=license-dev.snapbug.ai&room=925162",
        )

        assertNotNull(info)
        assertEquals(PairingEnvironment.Dev, info.environment)
        assertEquals("license-dev.snapbug.ai", info.relayHost)
        assertEquals("925162", info.roomCode)
    }

    @Test
    fun `parse relay QR falls back to relay host when env is omitted`() {
        val info = parseConnectionUrl(
            "snapbug://connect?relay=license.snapbug.ai&room=925162",
        )

        assertNotNull(info)
        assertEquals(PairingEnvironment.Prod, info.environment)
    }

    @Test
    fun `parse relay QR infers dev environment from known relay host`() {
        val info = parseConnectionUrl(
            "snapbug://connect?relay=license-dev.snapbug.ai&room=925162",
        )

        assertNotNull(info)
        assertEquals(PairingEnvironment.Dev, info.environment)
    }

    @Test
    fun `reject malformed authority or path targets`() {
        assertNull(parseConnectionUrl("snapbug://connectevil?relay=license.snapbug.ai&room=925162"))
        assertNull(parseConnectionUrl("snapbug://connect/extra?relay=license.snapbug.ai&room=925162"))
        assertNull(parseConnectionUrl("snapbug://other?relay=license.snapbug.ai&room=925162"))
    }

    @Test
    fun `preserve unknown relay host without inferring environment`() {
        val info = parseConnectionUrl(
            "snapbug://connect?relay=relay.custom.snapbug.test&room=925162",
        )

        assertNotNull(info)
        assertEquals("relay.custom.snapbug.test", info.relayHost)
        assertNull(info.environment)
    }

    @Test
    fun `explicit env takes precedence over mismatched known relay host`() {
        val info = parseConnectionUrl(
            "snapbug://connect?env=dev&relay=license.snapbug.ai&room=925162",
        )

        assertNotNull(info)
        assertEquals(PairingEnvironment.Dev, info.environment)
        assertEquals("license.snapbug.ai", info.relayHost)
    }
}
