package io.snapbug.sdk.debugfeedback.overlay

/**
 * Marks an Activity as one of Snapbug's own full-screen screens (annotation editor, Issues,
 * Ask AI, …). [BaseBubbleService] hides the floating bubble while such a screen is in the
 * foreground: the bubble is a system overlay, so otherwise it floats above our own UI, covers
 * content and swallows taps meant for the screen underneath.
 *
 * Deliberately a marker interface rather than a package-name check — the SDK ships inside the
 * host app's process, and a host package that happens to start with `io.snapbug.sdk.` (the
 * bundled sample does) would otherwise be mistaken for our own UI and hide the bubble forever.
 *
 * Public only because some of the Activities that implement it are public; not part of the
 * supported API surface.
 */
interface SnapbugOwnUi
