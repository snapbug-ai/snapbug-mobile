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
     * Requires the host app to declare `android.permission.DETECT_SCREEN_CAPTURE` itself
     * (`snapbug-lite`'s manifest stays INTERNET-only). Without it a warning is logged once and
     * the prompt stays off.
     */
    val screenshotPrompt: Boolean,
    /**
     * Report sheet colors from `ai.snapbug.SHEET_THEME` (`dark` / `light` / `system`)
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
         * Only triggers a warning, never a rejection: the ingest key is public by design, and
         * local development legitimately uses `http://10.0.2.2:8090` or `http://localhost:8090`.
         */
        internal fun isInsecureServerUrl(serverUrl: String): Boolean = !serverUrl.startsWith("https://")

        /** Test seam: host tests cannot fake `Bundle` without Robolectric. */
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
