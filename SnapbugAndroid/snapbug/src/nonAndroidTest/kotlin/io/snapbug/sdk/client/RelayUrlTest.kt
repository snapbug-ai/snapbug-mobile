package io.snapbug.sdk.client

import kotlin.test.Test
import kotlin.test.assertEquals

class RelayUrlTest {

    @Test
    fun urlWithoutToken() {
        assertEquals(
            "wss://license.snapbug.ai/relay/123456?role=mobile",
            buildRelayWsUrl("wss", "license.snapbug.ai", "123456", token = null),
        )
    }

    @Test
    fun urlWithToken() {
        assertEquals(
            "wss://license.snapbug.ai/relay/123456?role=mobile&token=abc.def.ghi",
            buildRelayWsUrl("wss", "license.snapbug.ai", "123456", token = "abc.def.ghi"),
        )
    }

    @Test
    fun blankTokenTreatedAsAbsent() {
        assertEquals(
            "wss://license.snapbug.ai/relay/123456?role=mobile",
            buildRelayWsUrl("wss", "license.snapbug.ai", "123456", token = "  "),
        )
    }

    @Test
    fun installationIsNamedToTheRelayUrlEncoded() {
        val identity = relayIdentityQuery("inst-1", "com.app", "Galaxy S24 & Co")
        assertEquals("&device=inst-1&app=com.app&name=Galaxy%20S24%20%26%20Co", identity)
        assertEquals(
            "wss://license.snapbug.ai/relay/123456?role=mobile&device=inst-1&app=com.app&name=Galaxy%20S24%20%26%20Co&token=t",
            buildRelayWsUrl("wss", "license.snapbug.ai", "123456", token = "t", identity = identity),
        )
        assertEquals("", relayIdentityQuery(" ", "com.app", "x"))
    }
}
