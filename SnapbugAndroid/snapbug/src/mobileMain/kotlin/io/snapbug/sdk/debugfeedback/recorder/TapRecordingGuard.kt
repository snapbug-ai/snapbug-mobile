package io.snapbug.sdk.debugfeedback.recorder

/**
 * Whether the platform View/UIKit path should record the tap itself.
 *
 * While `SnapbugTimelineRoot` is mounted ([TapTargetRegistry.isComposeRootActive] is set), the
 * Compose wrapper already records the tap, with a precise label from [TapTargetRegistry]. If the
 * platform interceptor (Android: `Window.Callback` in `TimelineRecorder`, iOS:
 * `UITapGestureRecognizer` in `UiKitTapCapture`) recorded it too, one tap would be duplicated —
 * once with a useful label, once with a useless `AndroidComposeView`/`null`. Hosts without the
 * wrapper always have the flag cleared.
 *
 * Shared by Android and iOS on purpose: a single source of truth, so a refactor can't silently drop
 * the check on one platform while the test suite stays green.
 */
internal fun shouldRecordPlatformTap(composeRootActive: Boolean): Boolean = !composeRootActive
