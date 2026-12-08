package io.snapbug.annotation

data class AnnotationScreenStrings(
    val editCommentTitle: String = "Edit comment",
    val commentPlaceholder: String = "Comment",
    val save: String = "Save",
    val cancel: String = "Cancel",
    val arrowCommentTitle: String = "Arrow comment",
    val addCommentPlaceholder: String = "Add a comment (optional)",
    val add: String = "Add",
    val skip: String = "Skip",
    val dontAskAgain: String = "Don't ask again",
    val addTextTitle: String = "Add text",
    val enterTextPlaceholder: String = "Enter text",
    val typeArrow: String = "Arrow",
    val typeRectangle: String = "Rectangle",
    val typeBlur: String = "Blur",
    val typeText: String = "Text",
    val addLabel: String = "Add label",
    val edit: String = "Edit",
    val annotationListTitle: (Int) -> String = { "Annotations ($it)" },
    // First-time onboarding hint (finger draws an arrow)
    val hintTitle: String = "Draw an arrow",
    val hintSubtitle: String = "Drag across the screenshot to point at the problem",
    val hintDismiss: String = "Tap anywhere to start",
    /** Inline comment field in a mark's card (replaces the comment dialogs). */
    val commentOptionalPlaceholder: String = "Comment (optional)",
)
