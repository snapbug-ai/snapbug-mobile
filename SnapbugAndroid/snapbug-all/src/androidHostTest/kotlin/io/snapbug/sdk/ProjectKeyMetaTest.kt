package io.snapbug.sdk

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProjectKeyMetaTest {
    @Test fun `explicit key wins, meta-data is the fallback, non-public keys are dropped`() {
        assertEquals("sb_pub_a", resolveProjectKey("sb_pub_a") { "sb_pub_b" })
        assertEquals("sb_pub_b", resolveProjectKey(null) { if (it == "ai.snapbug.KEY") "sb_pub_b" else null })
        assertNull(resolveProjectKey(null) { "sb_sec_leaked" })
        assertNull(resolveProjectKey("  ") { null })
    }

    @Test fun `own relay - explicit wins, meta-data is the fallback, blank is none`() {
        assertEquals("a.corp:443", resolveOwnRelayHost("a.corp:443") { "b.corp" })
        assertEquals("b.corp", resolveOwnRelayHost(null) { if (it == "ai.snapbug.RELAY") " b.corp " else null })
        assertNull(resolveOwnRelayHost(null) { null })
        assertNull(resolveOwnRelayHost(" ") { null })
    }
}
