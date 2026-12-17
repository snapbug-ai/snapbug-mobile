package io.snapbug.sdk.debugfeedback.recorder

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * While `SnapbugTimelineRoot` is mounted ([TapTargetRegistry.isComposeRootActive] set), the Compose
 * wrapper records the tap with a precise label from [TapTargetRegistry], so the platform path
 * (Android [TimelineRecorder], iOS `UiKitTapCapture`) must stay silent; otherwise one tap in a
 * Compose host is recorded twice. `SnapbugTimelineRoot` clears the flag when it leaves composition;
 * hosts without the wrapper always have it cleared.
 *
 * One test on the shared function, so a refactor can't silently drop the check on one platform.
 */
class TapRecordingGuardTest {

    @Test
    fun `platform tap path records when no Compose root is active`() {
        assertTrue(shouldRecordPlatformTap(composeRootActive = false))
    }

    @Test
    fun `platform tap path stays silent while a Compose root owns tap recording`() {
        assertFalse(shouldRecordPlatformTap(composeRootActive = true))
    }
}
