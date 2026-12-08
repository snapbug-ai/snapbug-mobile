package io.snapbug.sdk.lite

import android.os.Bundle
import io.snapbug.annotation.ReportSheetTheme

/**
 * Configuration for `snapbug-lite`, read from the host app's `<meta-data>` block in
 * `AndroidManifest.xml` (no code required — the release artifact ships INTERNET-only).
 */
internal data class LiteConfig(
    val ingestKey: String?,
    val serverUrl: String,
    val shake: Boolean,
    /**
     * `ai.snapbug.SCREENSHOT_PROMPT` meta-data: show an "Report a problem?" dialog on API 34+
     * whenever the OS detects the host app's screen being captured by another app.
     *
     * Registering for that requires the (normal, install-time) `android.permission
     * .DETECT_SCREEN_CAPTURE` permission — `snapbug-lite`'s own manifest never declares it (it
     * stays INTERNET-only; see `LiteManifestGuardTest`). A host app that sets this to `true`
     * must declare that permission itself; if it does not, [LiteController] detects the missing
     * permission, logs a warning once, and simply never registers the callback (never crashes
     * with `SecurityException`) — see `LiteController.shouldRegisterScreenCapturePrompt`.
     */
    val screenshotPrompt: Boolean,
    /**
     * Report sheet colors (SNA-272) from `ai.snapbug.SHEET_THEME` (`dark` / `light` / `system`)
     * and `ai.snapbug.ACCENT` (`#RRGGBB`); `null` — neither set, the graphite default (or the
     * theme set in code, `debugFeedback { sheetTheme = … }`, which wins over these).
     */
    val sheetTheme: ReportSheetTheme? = null,
) {
    companion object {
        const val DEFAULT_SERVER = LiteInbox.DEFAULT_SERVER

        private const val META_KEY = "ai.snapbug.KEY"
        private const val META_SERVER = "ai.snapbug.SERVER"
        private const val META_SHAKE = "ai.snapbug.SHAKE"
        private const val META_SCREENSHOT_PROMPT = "ai.snapbug.SCREENSHOT_PROMPT"
        private const val META_SHEET_THEME = "ai.snapbug.SHEET_THEME"
        private const val META_ACCENT = "ai.snapbug.ACCENT"

        /** A valid ingest key always starts with this prefix; anything else is treated as absent. */
        private const val INGEST_KEY_PREFIX = LiteInbox.INGEST_KEY_PREFIX

        fun from(meta: Bundle?): LiteConfig = fromMap { key -> meta?.get(key) }

        /**
         * Pure: whether [serverUrl] should trigger a one-time warning (see
         * [LiteController]'s `warnedInsecureServer`) — NEVER used to reject or rewrite it. The
         * ingest key (`ai.snapbug.KEY`) is public by design (see [INGEST_KEY_PREFIX]'s kdoc),
         * and local development legitimately points `ai.snapbug.SERVER` at
         * `http://10.0.2.2:8090` (emulator) or `http://localhost:8090` — rejecting those would
         * break the exact workflow a developer reaches for this setting to use.
         */
        internal fun isInsecureServerUrl(serverUrl: String): Boolean = !serverUrl.startsWith("https://")

        /**
         * Robolectric is not available in this module's host tests, so `Bundle` cannot be
         * faked — all behaviour is pinned against this plain-function seam instead, and
         * [from] is the only caller.
         */
        internal fun fromMap(get: (String) -> Any?): LiteConfig {
            val rawKey = get(META_KEY) as? String
            val ingestKey = rawKey?.takeIf { it.startsWith(INGEST_KEY_PREFIX) }
            val serverUrl = (get(META_SERVER) as? String) ?: DEFAULT_SERVER
            val shake = (get(META_SHAKE) as? Boolean) ?: true
            val screenshotPrompt = (get(META_SCREENSHOT_PROMPT) as? Boolean) ?: false
            return LiteConfig(
                ingestKey = ingestKey,
                serverUrl = serverUrl,
                shake = shake,
                screenshotPrompt = screenshotPrompt,
                sheetTheme = ReportSheetTheme.fromSettings(get(META_SHEET_THEME), get(META_ACCENT)),
            )
        }
    }
}
