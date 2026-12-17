package io.snapbug.sdk.debugfeedback.recorder

/**
 * Whether [window] may get the tap interceptor, given the windows Snapbug itself created
 * ([ownedWindows]).
 *
 * A Snapbug window (bubble, menu, annotation, video, QR, room code, Ask AI, Issues) must NEVER get
 * the interceptor: a tap on Snapbug's own UI isn't a user action in the host, and recording it would
 * put Snapbug's screens into the bug report (e.g. the whole annotation session, at the tail of the
 * timeline, which is read first). The same set solves the reverse problem: when one of these windows
 * becomes key, the interceptor must stay where it is and not detach from the host window; Snapbug
 * screens don't restore `keyWindow` to the host, so tap recording could go silent for the rest of
 * the process.
 *
 * Window identity is by reference, not by value. A pure function over arbitrary identities so the
 * decision can be pinned by a `commonTest` without a simulator — compare [shouldRecordPlatformTap].
 */
internal fun shouldCaptureWindow(window: Any, ownedWindows: Set<Any>): Boolean = window !in ownedWindows
