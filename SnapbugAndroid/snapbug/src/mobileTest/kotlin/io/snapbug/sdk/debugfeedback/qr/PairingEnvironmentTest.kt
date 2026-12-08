package io.snapbug.sdk.debugfeedback.qr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PairingEnvironmentTest {

    @Test
    fun relayHostsMatchEnvironments() {
        assertEquals("license.snapbug.ai", PairingEnvironment.Prod.relayHost)
        assertEquals("license-dev.snapbug.ai", PairingEnvironment.Dev.relayHost)
    }

    @Test
    fun fromRelayHostResolvesKnownHosts() {
        assertEquals(PairingEnvironment.Prod, PairingEnvironment.fromRelayHost("license.snapbug.ai"))
        assertEquals(PairingEnvironment.Dev, PairingEnvironment.fromRelayHost("license-dev.snapbug.ai"))
    }

    @Test
    fun fromRelayHostReturnsNullForUnknownOrNull() {
        assertNull(PairingEnvironment.fromRelayHost("example.com"))
        assertNull(PairingEnvironment.fromRelayHost(null))
        // exact match only — no substring/host-port tolerance
        assertNull(PairingEnvironment.fromRelayHost("license.snapbug.ai:443"))
    }

    @Test
    fun fromQueryValueIsCaseInsensitive() {
        assertEquals(PairingEnvironment.Prod, PairingEnvironment.fromQueryValue("prod"))
        assertEquals(PairingEnvironment.Prod, PairingEnvironment.fromQueryValue("PROD"))
        assertEquals(PairingEnvironment.Dev, PairingEnvironment.fromQueryValue("Dev"))
    }

    @Test
    fun fromQueryValueReturnsNullForUnknownOrNull() {
        assertNull(PairingEnvironment.fromQueryValue("staging"))
        assertNull(PairingEnvironment.fromQueryValue(null))
        assertNull(PairingEnvironment.fromQueryValue(""))
    }
}
