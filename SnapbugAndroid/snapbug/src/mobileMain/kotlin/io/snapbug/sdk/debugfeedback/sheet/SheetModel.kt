package io.snapbug.sdk.debugfeedback.sheet

import io.snapbug.annotation.ReportSheetLinkKind
import io.snapbug.annotation.ReportSheetStrings
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.pairing.LobbyPresence

/** Links in the report sheet's bottom row, shared by Android and iOS; [kind] is their style. */
internal enum class SheetLink(val kind: ReportSheetLinkKind) {
    ISSUES(ReportSheetLinkKind.ISSUES),
    ASK_AI(ReportSheetLinkKind.ASK_AI),
    CONNECT(ReportSheetLinkKind.CONNECT),
}

/**
 * Bottom row links. "Issues" always; "Ask AI" only when connected to the desktop (it answers);
 * "Connect" only while disconnected.
 */
internal fun sheetLinks(connected: Boolean): List<SheetLink> =
    if (connected) listOf(SheetLink.ISSUES, SheetLink.ASK_AI) else listOf(SheetLink.ISSUES, SheetLink.CONNECT)

/** All [ReportSheetStrings] fields come from [Strings] (en/ru). [video] selects the video frame caption. */
internal fun sdkSheetStrings(video: Boolean = false): ReportSheetStrings = ReportSheetStrings(
    title = Strings.sheetTitle,
    describe = Strings.sheetDescribe,
    markUp = if (video) Strings.sheetVideoMarkUp else Strings.sheetMarkUp,
    send = Strings.send,
)

/**
 * Label of the "Connect" pill while disconnected. With a project key ([lobby] ≠ null) the phone
 * connects by itself, so the pill says where it's stuck instead of asking for a code. Manual code
 * pairing ([manualPairing]) overrides the lobby; then it's the plain "Connect".
 */
internal fun connectLinkLabel(lobby: LobbyPresence?, manualPairing: Boolean): String = when {
    lobby == null || manualPairing -> Strings.menuConnect
    lobby == LobbyPresence.WAITING -> Strings.lobbyWaitingShort
    lobby == LobbyPresence.OFFLINE -> Strings.lobbyOfflineShort
    else -> Strings.connecting
}

/** Connection screen status line with a project key ([lobby] ≠ null). */
internal fun lobbyStatusText(lobby: LobbyPresence, connected: Boolean, manualPairing: Boolean): String = when {
    manualPairing -> Strings.lobbyStatusManual
    connected -> Strings.lobbyStatusConnected
    lobby == LobbyPresence.WAITING -> Strings.lobbyStatusWaiting
    lobby == LobbyPresence.OFFLINE -> Strings.lobbyStatusOffline
    else -> Strings.lobbyStatusConnecting
}
