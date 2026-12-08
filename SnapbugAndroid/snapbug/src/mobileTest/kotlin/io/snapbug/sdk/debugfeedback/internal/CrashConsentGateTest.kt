package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.sdk.debugfeedback.consent.CrashConsentPolicy
import kotlin.test.Test
import kotlin.test.assertEquals

class CrashConsentGateTest {
    @Test fun crashGate() {
        assertEquals(true, CrashConsentPolicy.isCrashConsented(listOf("CRASH")))
        assertEquals(false, CrashConsentPolicy.isCrashConsented(listOf("ANALYTICS")))
        assertEquals(false, CrashConsentPolicy.isCrashConsented(emptyList()))
    }
}
