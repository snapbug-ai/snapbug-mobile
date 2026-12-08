package io.snapbug.recorder.connection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PairingEnvironmentTest {

    @Test
    fun prodRelayHostIsProductionLicenseHost() {
        assertEquals("license.snapbug.ai", PairingEnvironment.Prod.relayHost)
    }

    @Test
    fun devRelayHostIsDevLicenseHost() {
        assertEquals("license-dev.snapbug.ai", PairingEnvironment.Dev.relayHost)
    }

    @Test
    fun prodAndDevHostsAreDistinct() {
        assertNotEquals(PairingEnvironment.Prod.relayHost, PairingEnvironment.Dev.relayHost)
    }

    @Test
    fun exactlyTwoEnvironmentsExist() {
        assertEquals(2, PairingEnvironment.entries.size)
    }

    @Test
    fun valueOfResolvesEachEnvironmentByName() {
        assertEquals(PairingEnvironment.Prod, PairingEnvironment.valueOf("Prod"))
        assertEquals(PairingEnvironment.Dev, PairingEnvironment.valueOf("Dev"))
    }

    @Test
    fun allRelayHostsAreNonBlank() {
        assertTrue(PairingEnvironment.entries.all { it.relayHost.isNotBlank() })
    }
}
