package io.snapbug.annotation

/**
 * Texts of the report sheet that every host shows — the Compose `ReportSheet` (androidMain) and
 * the UIKit `ReportSheetController` (iosMain). Hosts fill every field from their own resources in
 * both locales (`snapbug-lite` from `values{,-ru}/strings.xml` / its iOS table, the full SDK from
 * its `Strings` table); the optional slots carry their own labels.
 */
data class ReportSheetStrings(
    val title: String = "Report a problem",
    val describe: String = "What went wrong?",
    val markUp: String = "Mark up",
    val send: String = "Send",
)

/** «Записать видео» — a full-width secondary button under the description field. */
class ReportSheetRecordVideo(val label: String, val onClick: () -> Unit)

/**
 * Microphone inside the description field. [recording] swaps it for a stop glyph; [attachedLabel]
 * («Аудио 0:12») shows under the field once a recording is attached. While recording, the live
 * voice meter replaces that label: [recordingLabel] («Запись»), the [elapsedSeconds] timer and the
 * microphone [levels] (oldest → newest, 0..1 — a [VoiceLevelHistory]; empty = flat bars).
 */
class ReportSheetMic(
    val recording: Boolean,
    val attachedLabel: String?,
    val startDescription: String,
    val stopDescription: String,
    val onClick: () -> Unit,
    val recordingLabel: String = "Recording",
    val elapsedSeconds: Int = 0,
    val levels: List<Float> = emptyList(),
)

/** «Встряхнуть, чтобы сообщить» switch row. */
class ReportSheetShake(val label: String, val enabled: Boolean, val onToggle: (Boolean) -> Unit)

/**
 * What a link of the bottom row is — it picks the icon and the look: [CONNECT] is the accent-tinted
 * call to action while there is no desktop, [ASK_AI] carries a green «connected» dot, [ISSUES] and
 * [OTHER] are neutral.
 */
enum class ReportSheetLinkKind { ISSUES, ASK_AI, CONNECT, OTHER }

/** One pill of the bottom row; [badge] > 0 draws an unread counter on it. */
class ReportSheetLink(
    val label: String,
    val badge: Int = 0,
    val kind: ReportSheetLinkKind = ReportSheetLinkKind.OTHER,
    val onClick: () -> Unit,
)
