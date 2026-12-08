package io.snapbug.sdk.debugfeedback.annotation

import io.snapbug.annotation.Annotation
import kotlin.test.Test
import kotlin.test.assertEquals

class MarkCommentSummaryTest {

    private fun arrow(label: String?) = Annotation.Arrow(0f, 0f, 10f, 10f, label = label, colorArgb = 0xFFFF3B30.toInt())
    private fun rect(label: String?) = Annotation.Rect(0f, 0f, 10f, 10f, label = label)

    @Test
    fun `comments are labelled by the mark number shown in the badge not by color`() {
        val marks = listOf(arrow("Кнопка не нажимается"), rect("Сумма не обновилась"), arrow("Третья"))
        assertEquals(
            "#1: Кнопка не нажимается\n#2: Сумма не обновилась\n#3: Третья",
            markCommentSummary(marks),
        )
    }

    @Test
    fun `blank and missing comments are skipped but keep the numbering of the rest`() {
        val marks = listOf(arrow(null), arrow("  "), rect(""), arrow("Четвёртая"))
        assertEquals("#4: Четвёртая", markCommentSummary(marks))
    }

    @Test
    fun `unnumbered marks never produce a line`() {
        val marks = listOf(
            Annotation.TextLabel(0f, 0f, "текст"),
            Annotation.Blur(0f, 0f, 5f, 5f),
            arrow("Стрелка"),
        )
        // The arrow sits at index 2, so its badge (and line) reads #3 — same as markNumberAt.
        assertEquals("#3: Стрелка", markCommentSummary(marks))
    }

    @Test
    fun `description comes first then the comments after a blank line`() {
        assertEquals("Описание\n\n#1: Стрелка", reportDescriptionWithMarkComments("Описание", listOf(arrow("Стрелка"))))
        assertEquals("#1: Стрелка", reportDescriptionWithMarkComments(" ", listOf(arrow("Стрелка"))))
        assertEquals("Описание", reportDescriptionWithMarkComments("Описание", listOf(arrow(null))))
        assertEquals("", reportDescriptionWithMarkComments("", emptyList()))
    }
}
