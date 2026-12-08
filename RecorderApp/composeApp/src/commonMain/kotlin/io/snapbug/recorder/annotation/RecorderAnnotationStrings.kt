package io.snapbug.recorder.annotation

import androidx.compose.runtime.Composable
import io.snapbug.annotation.AnnotationScreenStrings
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.annotation_add
import recorderapp.composeapp.generated.resources.annotation_add_comment_placeholder
import recorderapp.composeapp.generated.resources.annotation_add_label
import recorderapp.composeapp.generated.resources.annotation_add_text_title
import recorderapp.composeapp.generated.resources.annotation_arrow_comment_title
import recorderapp.composeapp.generated.resources.annotation_cancel
import recorderapp.composeapp.generated.resources.annotation_comment_optional_placeholder
import recorderapp.composeapp.generated.resources.annotation_comment_placeholder
import recorderapp.composeapp.generated.resources.annotation_done
import recorderapp.composeapp.generated.resources.annotation_dont_ask_again
import recorderapp.composeapp.generated.resources.annotation_edit
import recorderapp.composeapp.generated.resources.annotation_edit_comment_title
import recorderapp.composeapp.generated.resources.annotation_enter_text_placeholder
import recorderapp.composeapp.generated.resources.annotation_hint_dismiss
import recorderapp.composeapp.generated.resources.annotation_hint_subtitle
import recorderapp.composeapp.generated.resources.annotation_hint_title
import recorderapp.composeapp.generated.resources.annotation_list_title
import recorderapp.composeapp.generated.resources.annotation_save
import recorderapp.composeapp.generated.resources.annotation_skip
import recorderapp.composeapp.generated.resources.annotation_type_arrow
import recorderapp.composeapp.generated.resources.annotation_type_blur
import recorderapp.composeapp.generated.resources.annotation_type_rectangle
import recorderapp.composeapp.generated.resources.annotation_type_text

@Composable
fun rememberRecorderAnnotationStrings(): AnnotationScreenStrings {
    // Resolve the localized pattern with a placeholder count, then use it as a template
    val listTitlePrefix = stringResource(Res.string.annotation_list_title, 0)
        .substringBefore("0")
    val listTitleSuffix = stringResource(Res.string.annotation_list_title, 0)
        .substringAfter("0")
    return AnnotationScreenStrings(
        editCommentTitle = stringResource(Res.string.annotation_edit_comment_title),
        commentPlaceholder = stringResource(Res.string.annotation_comment_placeholder),
        save = stringResource(Res.string.annotation_save),
        cancel = stringResource(Res.string.annotation_cancel),
        arrowCommentTitle = stringResource(Res.string.annotation_arrow_comment_title),
        addCommentPlaceholder = stringResource(Res.string.annotation_add_comment_placeholder),
        add = stringResource(Res.string.annotation_add),
        skip = stringResource(Res.string.annotation_skip),
        dontAskAgain = stringResource(Res.string.annotation_dont_ask_again),
        addTextTitle = stringResource(Res.string.annotation_add_text_title),
        enterTextPlaceholder = stringResource(Res.string.annotation_enter_text_placeholder),
        typeArrow = stringResource(Res.string.annotation_type_arrow),
        typeRectangle = stringResource(Res.string.annotation_type_rectangle),
        typeBlur = stringResource(Res.string.annotation_type_blur),
        typeText = stringResource(Res.string.annotation_type_text),
        addLabel = stringResource(Res.string.annotation_add_label),
        edit = stringResource(Res.string.annotation_edit),
        annotationListTitle = { count -> "$listTitlePrefix$count$listTitleSuffix" },
        hintTitle = stringResource(Res.string.annotation_hint_title),
        hintSubtitle = stringResource(Res.string.annotation_hint_subtitle),
        hintDismiss = stringResource(Res.string.annotation_hint_dismiss),
        commentOptionalPlaceholder = stringResource(Res.string.annotation_comment_optional_placeholder),
    )
}

/**
 * Confirm label for the annotation editor's bottom bar.
 *
 * The bar is supplied by the caller (androidApp), which cannot read composeApp's
 * generated `Res` — it is internal to that module. Exposing the one string it needs
 * here keeps the label localized instead of the hardcoded "Done" it used to be.
 */
@Composable
fun rememberAnnotationDoneLabel(): String = stringResource(Res.string.annotation_done)
