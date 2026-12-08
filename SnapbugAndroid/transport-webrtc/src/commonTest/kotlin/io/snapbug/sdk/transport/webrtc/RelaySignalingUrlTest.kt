package io.snapbug.sdk.transport.webrtc

import kotlin.test.Test
import kotlin.test.assertEquals

class RelaySignalingUrlTest {

    @Test
    fun urlWithoutToken() {
        assertEquals(
            "wss://license.snapbug.ai/relay/123456?role=mobile",
            buildRelaySignalingUrl("wss", "license.snapbug.ai", "123456", token = null),
        )
    }

    @Test
    fun urlWithToken() {
        assertEquals(
            "wss://license.snapbug.ai/relay/123456?role=mobile&token=abc.def.ghi",
            buildRelaySignalingUrl("wss", "license.snapbug.ai", "123456", token = "abc.def.ghi"),
        )
    }

    @Test
    fun blankTokenTreatedAsAbsent() {
        assertEquals(
            "wss://license.snapbug.ai/relay/123456?role=mobile",
            buildRelaySignalingUrl("wss", "license.snapbug.ai", "123456", token = "  "),
        )
    }
}
