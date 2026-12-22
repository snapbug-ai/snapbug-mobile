package io.snapbug.sdk.debugfeedback.sheet

import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.pairing.LobbyPresence
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShakeChooserTest {

    @AfterTest
    fun reset() {
        Strings.forceRussianForTests = null
    }

    @Test
    fun `connected chooser offers ask ai in place of connect`() {
        assertEquals(
            listOf(ShakeChoice.SCREENSHOT, ShakeChoice.VIDEO, ShakeChoice.ISSUES, ShakeChoice.ASK_AI),
            shakeChoices(connected = true),
        )
    }

    @Test
    fun `disconnected chooser adds connect after the usual choices`() {
        assertEquals(
            listOf(ShakeChoice.SCREENSHOT, ShakeChoice.VIDEO, ShakeChoice.ISSUES, ShakeChoice.CONNECT),
            shakeChoices(connected = false),
        )
    }

    @Test
    fun `screenshot stays first with or without a desktop`() {
        assertEquals(ShakeChoice.SCREENSHOT, shakeChoices(connected = true).first())
        assertEquals(ShakeChoice.SCREENSHOT, shakeChoices(connected = false).first())
    }

    @Test
    fun `connect and ask ai are offered exactly when the report sheet offers them`() {
        for (connected in listOf(true, false)) {
            assertEquals(
                SheetLink.CONNECT in sheetLinks(connected),
                ShakeChoice.CONNECT in shakeChoices(connected),
                "connect, connected=$connected",
            )
            assertEquals(
                SheetLink.ASK_AI in sheetLinks(connected),
                ShakeChoice.ASK_AI in shakeChoices(connected),
                "ask ai, connected=$connected",
            )
        }
    }

    @Test
    fun `exactly one full-width row under the tiles`() {
        for (connected in listOf(true, false)) {
            val choices = shakeChoices(connected)
            assertEquals(listOf(ShakeChoice.SCREENSHOT, ShakeChoice.VIDEO, ShakeChoice.ISSUES), choices.filter { it.isTile })
            assertEquals(1, choices.count { !it.isTile }, "connected=$connected")
        }
    }

    @Test
    fun `screenshot and connect keep the captured frame`() {
        assertTrue(keepsShakeScreenshot(ShakeChoice.SCREENSHOT))
        assertFalse(keepsShakeScreenshot(ShakeChoice.VIDEO))
        assertFalse(keepsShakeScreenshot(ShakeChoice.ISSUES))
        assertTrue(keepsShakeScreenshot(ShakeChoice.CONNECT), "the chooser comes back after connecting, with its screenshot")
        assertFalse(keepsShakeScreenshot(ShakeChoice.ASK_AI))
        assertFalse(keepsShakeScreenshot(null), "dismissing the chooser discards the screenshot")
    }

    @Test
    fun `only connect brings the chooser back`() {
        assertEquals(listOf(ShakeChoice.CONNECT), ShakeChoice.entries.filter { returnsToShakeChooser(it) })
        assertFalse(returnsToShakeChooser(null))
    }

    @Test
    fun `labels are localized`() {
        Strings.forceRussianForTests = false
        assertEquals(listOf("Screenshot", "Video", "Issues", "Connect"), shakeChoices(connected = false).map { it.label() })
        Strings.forceRussianForTests = true
        assertEquals(listOf("Скриншот", "Видео", "Задачи", "Подключить"), shakeChoices(connected = false).map { it.label() })
        assertEquals("Спросить AI", ShakeChoice.ASK_AI.label())
        Strings.forceRussianForTests = false
        assertEquals("Ask AI", ShakeChoice.ASK_AI.label())
    }

    @Test
    fun `connect label matches the report sheet pill`() {
        Strings.forceRussianForTests = false
        for (lobby in listOf(null) + LobbyPresence.entries) {
            for (manual in listOf(true, false)) {
                assertEquals(connectLinkLabel(lobby, manual), ShakeChoice.CONNECT.label(lobby, manual), "lobby=$lobby manual=$manual")
            }
        }
        assertEquals("Waiting for desktop", ShakeChoice.CONNECT.label(LobbyPresence.WAITING, manualPairing = false))
    }
}
