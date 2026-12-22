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

/** "Record video": a full-width secondary button under the description field. */
class ReportSheetRecordVideo(val label: String, val onClick: () -> Unit)

/**
 * Microphone inside the description field. [recording] swaps it for a stop glyph; [attachedLabel]
  * ("Audio 0:12") shows under the field once a recording is attached. While recording, the live
  * voice meter replaces that label: [recordingLabel] ("Recording"), the [elapsedSeconds] timer and the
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

/** "Shake to report" switch row. */
class ReportSheetShake(val label: String, val enabled: Boolean, val onToggle: (Boolean) -> Unit)

/**
 * What a link of the bottom row is — it picks the icon and the look: [CONNECT] is the accent-tinted
  * call to action while there is no desktop, [ASK_AI] carries a green "connected" dot, [ISSUES] and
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

/** One option of a "More options" picker row. */
class ReportSheetChoice(val label: String, val selected: Boolean, val onSelect: () -> Unit)

/** A part of the collapsed header ("With a plan · auto-approve · on a device"); [accent] = not the default. */
class ReportSheetSummaryPart(val text: String, val accent: Boolean)

/**
 * The "More options" block of the full SDK's report sheet: how to fix, auto-approve plan, verification.
 * Plain state + callbacks; the host owns the state and pushes a new instance on every change.
 * `null` in `ReportSheetExtras.runOptions` hides the block (snapbug-lite).
 */
class ReportSheetRunOptions(
    val title: String,
    val summary: List<ReportSheetSummaryPart>,
    val howLabel: String,
    val howOptions: List<ReportSheetChoice>,
    val autoApproveLabel: String,
    val autoApproveHint: String,
    val autoApprove: Boolean,
    val onAutoApprove: (Boolean) -> Unit,
    val verifyLabel: String,
    val verifyOptions: List<ReportSheetChoice>,
    /** Non-null: the verification row is grey and shows this text instead of [verifyOptions]. */
    val verifyDisabledText: String?,
) {
    /** Text of the collapsed header line. */
    fun summaryText(): String = summary.joinToString(" · ") { it.text }
    fun selectedHowLabel(): String? = howOptions.firstOrNull { it.selected }?.label
    fun selectedVerifyLabel(): String? = verifyOptions.firstOrNull { it.selected }?.label
}
