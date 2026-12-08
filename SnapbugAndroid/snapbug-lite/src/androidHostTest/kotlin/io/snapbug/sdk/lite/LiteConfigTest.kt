package io.snapbug.sdk.lite

import io.snapbug.annotation.ReportSheetMode
import io.snapbug.annotation.ReportSheetTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * `android.os.Bundle` cannot be faked in this host-test source set (no Robolectric), so
 * every case below drives `LiteConfig.fromMap` directly — the plain-function seam that
 * `LiteConfig.from(Bundle?)` delegates to.
 */
class LiteConfigTest {

    @Test
    fun missingKey_ingestKeyIsNull() {
        val config = LiteConfig.fromMap { null }
        assertNull(config.ingestKey)
    }

    @Test
    fun wrongPrefix_ingestKeyIsNull() {
        val config = LiteConfig.fromMap { key ->
            if (key == "ai.snapbug.KEY") "sb_sec_abc123" else null
        }
        assertNull(config.ingestKey, "a secret key (sb_sec_…) must never be accepted as an ingest key")
    }

    @Test
    fun validPrefix_ingestKeyIsKept() {
        val config = LiteConfig.fromMap { key ->
            if (key == "ai.snapbug.KEY") "sb_pub_abc123" else null
        }
        assertEquals("sb_pub_abc123", config.ingestKey)
    }

    @Test
    fun missingValues_fallBackToDefaults() {
        val config = LiteConfig.fromMap { null }
        assertEquals(LiteConfig.DEFAULT_SERVER, config.serverUrl)
        assertEquals(true, config.shake)
        assertEquals(false, config.screenshotPrompt)
    }

    @Test
    fun explicitServer_overridesDefault() {
        val config = LiteConfig.fromMap { key ->
            if (key == "ai.snapbug.SERVER") "https://custom.example.com" else null
        }
        assertEquals("https://custom.example.com", config.serverUrl)
    }

    @Test
    fun shakeFalse_isHonoured() {
        val config = LiteConfig.fromMap { key ->
            if (key == "ai.snapbug.SHAKE") false else null
        }
        assertEquals(false, config.shake)
    }

    @Test
    fun screenshotPromptTrue_isHonoured() {
        val config = LiteConfig.fromMap { key ->
            if (key == "ai.snapbug.SCREENSHOT_PROMPT") true else null
        }
        assertEquals(true, config.screenshotPrompt)
    }

    // --- isInsecureServerUrl (warn-only, never rejects) --------------------------------------

    @Test
    fun isInsecureServerUrl_trueForPlainHttp() {
        assertEquals(true, LiteConfig.isInsecureServerUrl("http://license.snapbug.ai"))
    }

    @Test
    fun isInsecureServerUrl_trueForLocalDevHosts_butStillNotRejected() {
        // Local dev legitimately points ai.snapbug.SERVER here — this must warn, not reject.
        assertEquals(true, LiteConfig.isInsecureServerUrl("http://10.0.2.2:8090"))
        assertEquals(true, LiteConfig.isInsecureServerUrl("http://localhost:8090"))
    }

    @Test
    fun isInsecureServerUrl_falseForHttps() {
        assertEquals(false, LiteConfig.isInsecureServerUrl(LiteConfig.DEFAULT_SERVER))
        assertEquals(false, LiteConfig.isInsecureServerUrl("https://custom.example.com"))
    }

    @Test
    fun sheetTheme_absent_isNull() {
        assertNull(LiteConfig.fromMap { null }.sheetTheme)
    }

    @Test
    fun sheetTheme_fromModeAndAccentMetaData() {
        val config = LiteConfig.fromMap { key ->
            when (key) {
                "ai.snapbug.SHEET_THEME" -> "light"
                // android:value="#0A84FF" reaches the Bundle as an Integer color.
                "ai.snapbug.ACCENT" -> 0xFF0A84FF.toInt()
                else -> null
            }
        }
        assertEquals(ReportSheetTheme.fromAccent(0xFF0A84FFL, ReportSheetMode.LIGHT), config.sheetTheme)
    }

    @Test
    fun sheetTheme_systemModeAlone() {
        val config = LiteConfig.fromMap { key -> if (key == "ai.snapbug.SHEET_THEME") "system" else null }
        assertEquals(ReportSheetTheme.System, config.sheetTheme)
    }

    @Test
    fun sheetTheme_accentStringAlone_isDarkWithAccent() {
        val config = LiteConfig.fromMap { key -> if (key == "ai.snapbug.ACCENT") "#FF9F0A" else null }
        assertEquals(ReportSheetTheme.fromAccent(0xFFFF9F0AL), config.sheetTheme)
    }

    @Test
    fun sheetTheme_codeWinsOverMetaData_andDefaultsToDark() {
        LiteController.codeSheetTheme = null
        assertEquals(ReportSheetTheme.Dark, LiteController.sheetTheme())
        LiteController.codeSheetTheme = ReportSheetTheme.Light
        try {
            assertEquals(ReportSheetTheme.Light, LiteController.sheetTheme())
        } finally {
            LiteController.codeSheetTheme = null
        }
    }
}
