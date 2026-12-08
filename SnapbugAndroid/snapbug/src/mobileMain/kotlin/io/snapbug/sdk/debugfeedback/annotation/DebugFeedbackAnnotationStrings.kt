package io.snapbug.sdk.debugfeedback.annotation

import io.snapbug.annotation.AnnotationScreenStrings
import io.snapbug.sdk.debugfeedback.internal.Strings

internal val DebugFeedbackAnnotationStrings
    get() = AnnotationScreenStrings(
        cancel = Strings.cancel,
        arrowCommentTitle = Strings.arrowComment,
        addCommentPlaceholder = Strings.addCommentHint,
        add = Strings.add,
        skip = Strings.skip,
        addTextTitle = Strings.addText,
        enterTextPlaceholder = Strings.enterText,
        hintTitle = Strings.hintTitle,
        hintSubtitle = Strings.hintSubtitle,
        hintDismiss = Strings.hintDismiss,
        // Everything below used to keep the EN defaults, so a Russian app showed an English
        // "Don't ask again" checkbox, an "Annotations (N)" header mid-dialog and an
        // annotation list reading "#1 Arrow" / "Add label".
        dontAskAgain = Strings.dontAskAgain,
        annotationListTitle = { Strings.annotationsTitle(it) },
        editCommentTitle = Strings.editCommentTitle,
        commentPlaceholder = Strings.commentPlaceholder,
        save = Strings.save,
        typeArrow = Strings.typeArrow,
        typeRectangle = Strings.typeRectangle,
        typeBlur = Strings.typeBlur,
        typeText = Strings.typeText,
        addLabel = Strings.addLabel,
        edit = Strings.edit,
        commentOptionalPlaceholder = Strings.commentOptionalPlaceholder,
    )
