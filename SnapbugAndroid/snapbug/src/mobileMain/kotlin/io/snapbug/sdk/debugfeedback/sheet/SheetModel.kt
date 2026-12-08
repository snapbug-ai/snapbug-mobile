package io.snapbug.sdk.debugfeedback.sheet

import io.snapbug.annotation.ReportSheetLinkKind
import io.snapbug.annotation.ReportSheetStrings
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.pairing.LobbyPresence

/** Ссылки строки внизу шторки отчёта (SNA-268) — общие для Android и iOS; [kind] — их вид (SNA-272). */
internal enum class SheetLink(val kind: ReportSheetLinkKind) {
    ISSUES(ReportSheetLinkKind.ISSUES),
    ASK_AI(ReportSheetLinkKind.ASK_AI),
    CONNECT(ReportSheetLinkKind.CONNECT),
}

/**
 * Ссылки строки внизу шторки. «Задачи» — всегда; «Спросить AI» — только при связи с десктопом
 * (отвечает он, как и в прежнем меню); «Подключить» — только пока связи нет.
 */
internal fun sheetLinks(connected: Boolean): List<SheetLink> =
    if (connected) listOf(SheetLink.ISSUES, SheetLink.ASK_AI) else listOf(SheetLink.ISSUES, SheetLink.CONNECT)

/** Все поля [ReportSheetStrings] — из [Strings] (en/ru). [video] — подпись под кадром видео. */
internal fun sdkSheetStrings(video: Boolean = false): ReportSheetStrings = ReportSheetStrings(
    title = Strings.sheetTitle,
    describe = Strings.sheetDescribe,
    markUp = if (video) Strings.sheetVideoMarkUp else Strings.sheetMarkUp,
    send = Strings.send,
)

/**
 * Подпись пилюли «Подключить», пока связи с десктопом нет. С ключом проекта ([lobby] ≠ null) телефон
 * подключается сам — пилюля говорит, где он застрял, а не зовёт вводить код. Ручная пара по коду
 * ([manualPairing]) перекрывает лобби — тогда обычное «Подключить».
 */
internal fun connectLinkLabel(lobby: LobbyPresence?, manualPairing: Boolean): String = when {
    lobby == null || manualPairing -> Strings.menuConnect
    lobby == LobbyPresence.WAITING -> Strings.lobbyWaitingShort
    lobby == LobbyPresence.OFFLINE -> Strings.lobbyOfflineShort
    else -> Strings.connecting
}

/** Строка статуса экрана подключения при ключе проекта ([lobby] ≠ null). */
internal fun lobbyStatusText(lobby: LobbyPresence, connected: Boolean, manualPairing: Boolean): String = when {
    manualPairing -> Strings.lobbyStatusManual
    connected -> Strings.lobbyStatusConnected
    lobby == LobbyPresence.WAITING -> Strings.lobbyStatusWaiting
    lobby == LobbyPresence.OFFLINE -> Strings.lobbyStatusOffline
    else -> Strings.lobbyStatusConnecting
}
