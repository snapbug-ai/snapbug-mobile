package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.annotation.AnnotationScreenStrings
import io.snapbug.sdk.debugfeedback.annotation.DebugFeedbackAnnotationStrings
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Guards the one i18n defect this repo keeps re-introducing: a user-facing string that
 * silently stays English on a Russian device.
 *
 * [AnnotationScreenStrings] carries English defaults for every field, so a mapper that
 * forgets one compiles cleanly and ships an English label into the middle of a Russian
 * screen. That has happened twice — first for the annotation list ("#1 Arrow", "Add
 * label"), then for the consent checkbox ("Don't ask again"). Comparing the Russian
 * mapping against the defaults turns "forgot a field" from invisible into a red test.
 */
class StringsLocalizationTest {

    @AfterTest
    fun reset() {
        Strings.forceRussianForTests = null
    }

    @Test
    fun `every annotation string is mapped - none falls back to the English default`() {
        Strings.forceRussianForTests = true
        val ru = DebugFeedbackAnnotationStrings
        val defaults = AnnotationScreenStrings()

        assertNotEquals(defaults.editCommentTitle, ru.editCommentTitle, "editCommentTitle")
        assertNotEquals(defaults.commentPlaceholder, ru.commentPlaceholder, "commentPlaceholder")
        assertNotEquals(defaults.save, ru.save, "save")
        assertNotEquals(defaults.cancel, ru.cancel, "cancel")
        assertNotEquals(defaults.arrowCommentTitle, ru.arrowCommentTitle, "arrowCommentTitle")
        assertNotEquals(defaults.addCommentPlaceholder, ru.addCommentPlaceholder, "addCommentPlaceholder")
        assertNotEquals(defaults.add, ru.add, "add")
        assertNotEquals(defaults.skip, ru.skip, "skip")
        assertNotEquals(defaults.dontAskAgain, ru.dontAskAgain, "dontAskAgain")
        assertNotEquals(defaults.addTextTitle, ru.addTextTitle, "addTextTitle")
        assertNotEquals(defaults.enterTextPlaceholder, ru.enterTextPlaceholder, "enterTextPlaceholder")
        assertNotEquals(defaults.typeArrow, ru.typeArrow, "typeArrow")
        assertNotEquals(defaults.typeRectangle, ru.typeRectangle, "typeRectangle")
        assertNotEquals(defaults.typeBlur, ru.typeBlur, "typeBlur")
        assertNotEquals(defaults.typeText, ru.typeText, "typeText")
        assertNotEquals(defaults.addLabel, ru.addLabel, "addLabel")
        assertNotEquals(defaults.edit, ru.edit, "edit")
        assertNotEquals(defaults.hintTitle, ru.hintTitle, "hintTitle")
        assertNotEquals(defaults.hintSubtitle, ru.hintSubtitle, "hintSubtitle")
        assertNotEquals(defaults.hintDismiss, ru.hintDismiss, "hintDismiss")
        assertNotEquals(defaults.annotationListTitle(3), ru.annotationListTitle(3), "annotationListTitle")
        assertNotEquals(defaults.commentOptionalPlaceholder, ru.commentOptionalPlaceholder, "commentOptionalPlaceholder")
    }

    /**
     * The strings added for the Ask AI screen, the update banner and the two
     * foreground-service notifications — all of which shipped English-only.
     * Notifications matter as much as in-app text: they sit in the system shade
     * of the host app.
     */
    @Test
    fun `strings added after the audit have a real Russian column`() {
        Strings.forceRussianForTests = true
        val russian = listOf(
            "askAiScreenshotAttached" to Strings.askAiScreenshotAttached,
            "askAiThinking" to Strings.askAiThinking,
            "askAiBranch" to Strings.askAiBranch,
            "askAiNotConnected" to Strings.askAiNotConnected,
            "noAudio" to Strings.noAudio,
            "recordingShort" to Strings.recordingShort,
            "audioSize" to Strings.audioSize(12),
            "update" to Strings.update,
            "updateAvailable" to Strings.updateAvailable("0.1.1"),
            "buildBranch" to Strings.buildBranch,
            "buildCommit" to Strings.buildCommit,
            "buildDuration" to Strings.buildDuration,
            "bubbleNotificationTitle" to Strings.bubbleNotificationTitle,
            "bubbleNotificationText" to Strings.bubbleNotificationText,
            "recordingNotificationTitle" to Strings.recordingNotificationTitle,
            "recordingNotificationText" to Strings.recordingNotificationText,
            "recordingNotificationChannel" to Strings.recordingNotificationChannel,
            "shortcutLongLabel" to Strings.shortcutLongLabel,
            "a11yBack" to Strings.a11yBack,
            "a11yDismiss" to Strings.a11yDismiss,
            "a11yRefresh" to Strings.a11yRefresh,
            "a11yRemove" to Strings.a11yRemove,
            "a11ySend" to Strings.a11ySend,
            "a11yAttachedScreenshot" to Strings.a11yAttachedScreenshot,
            "reportSaveFailed" to Strings.reportSaveFailed,
            "issuesSending" to Strings.issuesSending,
            "issuesCorrupt" to Strings.issuesCorrupt,
            "issuesUnreadable" to Strings.issuesUnreadable,
            "issuesLowSpaceWithPending" to Strings.issuesLowSpaceWithPending,
            "issuesFailureTooLarge" to Strings.issuesFailureTooLarge,
            "issuesFailureDiskFull" to Strings.issuesFailureDiskFull,
            "issuesFailureDesktopOutdated" to Strings.issuesFailureDesktopOutdated,
            "issuesFailureRejected" to Strings.issuesFailureRejected,
            "issuesFailureDesktopError" to Strings.issuesFailureDesktopError,
            "issuesFailureTransfer" to Strings.issuesFailureTransfer,
            "annotationVoiceTarget" to Strings.annotationVoiceTarget(1),
            "annotationVoiceTargetClaimed" to Strings.annotationVoiceTarget(1, claimed = true),
            "annotationVoiceNext" to Strings.annotationVoiceNext,
            "annotationVoiceHint" to Strings.annotationVoiceHint,
        )
        russian.forEach { (name, value) ->
            assertTrue(value.any { it in 'А'..'я' || it == 'ё' || it == 'Ё' }, "$name is not translated: '$value'")
        }
    }

    /** The seam must not leak: production still follows the platform locale. */
    @Test
    fun `the locale seam switches both ways`() {
        Strings.forceRussianForTests = false
        val english = Strings.update
        Strings.forceRussianForTests = true
        val russian = Strings.update

        assertNotEquals(english, russian)
        assertTrue(english == "Update", "English column must be untouched, got '$english'")
    }

    @Test
    fun `voice target shows a check once the clip owns its mark`() {
        Strings.forceRussianForTests = true
        assertEquals("→ отметка 2", Strings.annotationVoiceTarget(2))
        assertEquals("→ отметка 2 ✓", Strings.annotationVoiceTarget(2, claimed = true))
        assertEquals("Следующая отметка", Strings.annotationVoiceNext)
    }
}
