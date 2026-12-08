package io.snapbug.sdk.debugfeedback.annotation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/**
 * Редактор разметки, открытый поверх шторки отчёта (SNA-268): системный Back отменяет правку
 * ([onCancelEdit]) — но только когда внутри редактора нечего закрывать.
 *
 * Порядок здесь и есть смысл: из включённых BackHandler-ов срабатывает зарегистрированный
 * последним. Наш — раньше [editor], поэтому `BackHandler(enabled = reportDataSheetOpen)` в
 * [AnnotationScreen] перекрывает его, и Back при открытом листе «Данные к отчёту» закрывает
 * лист, а не выбрасывает отметки. Объявленный после редактора, он перехватывал Back всегда.
 */
@Composable
internal fun EditorOverSheet(onCancelEdit: () -> Unit, editor: @Composable () -> Unit) {
    BackHandler(onBack = onCancelEdit)
    editor()
}
