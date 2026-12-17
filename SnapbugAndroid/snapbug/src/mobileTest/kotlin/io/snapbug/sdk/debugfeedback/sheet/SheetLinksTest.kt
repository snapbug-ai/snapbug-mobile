package io.snapbug.sdk.debugfeedback.sheet

import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.pairing.LobbyPresence
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class SheetLinksTest {

    @AfterTest
    fun tearDown() {
        Strings.forceRussianForTests = null
    }

    @Test
    fun `when offline — Tasks and Connect`() {
        assertEquals(listOf(SheetLink.ISSUES, SheetLink.CONNECT), sheetLinks(connected = false))
    }

    @Test
    fun `when connected — Tasks and Ask AI without Connect`() {
        assertEquals(listOf(SheetLink.ISSUES, SheetLink.ASK_AI), sheetLinks(connected = true))
    }

    /** The i18n wrapper must be filled completely: no sheet field may stay English in Russian. */
    @Test
    fun `all sheet texts are translated`() {
        Strings.forceRussianForTests = false
        val en = listOf(sdkSheetStrings(), sdkSheetStrings(video = true))
        val enExtras = listOf(Strings.sheetRecordVideo, Strings.sheetShake, Strings.sheetDone, Strings.sheetVideoAttached)
        Strings.forceRussianForTests = true
        val ru = listOf(sdkSheetStrings(), sdkSheetStrings(video = true))
        val ruExtras = listOf(Strings.sheetRecordVideo, Strings.sheetShake, Strings.sheetDone, Strings.sheetVideoAttached)
        en.zip(ru).forEach { (e, r) ->
            assertNotEquals(e.title, r.title)
            assertNotEquals(e.describe, r.describe)
            assertNotEquals(e.markUp, r.markUp)
            assertNotEquals(e.send, r.send)
        }
        enExtras.zip(ruExtras).forEach { (e, r) -> assertNotEquals(e, r) }
    }

    @Test
    fun `without a project key — plain Connect`() {
        Strings.forceRussianForTests = true
        assertEquals("Подключить", connectLinkLabel(lobby = null, manualPairing = false))
    }

    @Test
    fun `with a project key the pill shows the lobby status`() {
        Strings.forceRussianForTests = true
        assertEquals("Ждём десктоп", connectLinkLabel(LobbyPresence.WAITING, manualPairing = false))
        assertEquals("Нет связи", connectLinkLabel(LobbyPresence.OFFLINE, manualPairing = false))
        assertEquals(Strings.connecting, connectLinkLabel(LobbyPresence.CONNECTING, manualPairing = false))
        assertEquals(Strings.connecting, connectLinkLabel(LobbyPresence.BOUND, manualPairing = false))
        assertEquals("Подключить", connectLinkLabel(LobbyPresence.WAITING, manualPairing = true))
    }

    @Test
    fun `connect screen status with a project key`() {
        Strings.forceRussianForTests = true
        assertEquals(Strings.lobbyStatusManual, lobbyStatusText(LobbyPresence.BOUND, connected = true, manualPairing = true))
        assertEquals(Strings.lobbyStatusConnected, lobbyStatusText(LobbyPresence.BOUND, connected = true, manualPairing = false))
        assertEquals(Strings.lobbyStatusWaiting, lobbyStatusText(LobbyPresence.WAITING, connected = false, manualPairing = false))
        assertEquals(Strings.lobbyStatusOffline, lobbyStatusText(LobbyPresence.OFFLINE, connected = false, manualPairing = false))
        assertEquals(Strings.lobbyStatusConnecting, lobbyStatusText(LobbyPresence.CONNECTING, connected = false, manualPairing = false))
    }

    @Test
    fun `lobby texts are translated`() {
        fun all() = listOf(
            Strings.lobbyWaitingShort, Strings.lobbyOfflineShort, Strings.lobbyIntro, Strings.lobbyStatusConnecting,
            Strings.lobbyStatusWaiting, Strings.lobbyStatusConnected, Strings.lobbyStatusOffline,
            Strings.lobbyStatusManual, Strings.lobbyManualHint, Strings.lobbyForgetManual,
        )
        Strings.forceRussianForTests = false
        val en = all()
        Strings.forceRussianForTests = true
        en.zip(all()).forEach { (e, r) -> assertNotEquals(e, r) }
    }
}
