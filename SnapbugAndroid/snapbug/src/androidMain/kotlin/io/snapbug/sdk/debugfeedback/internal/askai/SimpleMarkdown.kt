package io.snapbug.sdk.debugfeedback.internal.askai

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkMonoFamily
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import androidx.compose.ui.unit.sp
import io.snapbug.tokens.SnapbugColors

/**
 * Simple markdown renderer for AI chat responses.
 * Supports: **bold**, *italic*, `inline code`, ```code blocks```,
 * # headers (h1-h3), - bullet lists, 1. numbered lists.
 */
@Composable
internal fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    val blocks = remember(text) { parseBlocks(text) }
    Column(modifier = modifier) {
        blocks.forEach { block ->
            when (block) {
                is Block.CodeBlock -> CodeBlockView(block.code, block.language)
                is Block.TextBlock -> Text(
                    text = block.annotated,
                    color = color,
                )
            }
        }
    }
}

@Composable
private fun CodeBlockView(code: String, language: String?) {
    Text(
        text = code,
        fontFamily = SnapbugSdkMonoFamily,
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SnapbugSdkRadii.small))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .horizontalScroll(rememberScrollState())
            .padding(12.dp),
    )
}

// ── Block parsing ──────────────────────────────────────────────

internal sealed interface Block {
    data class CodeBlock(val code: String, val language: String?) : Block
    data class TextBlock(val annotated: AnnotatedString) : Block
}

private val codeBlockRegex = Regex("```(\\w*)\\n([\\s\\S]*?)```")

internal fun parseBlocks(text: String): List<Block> {
    val blocks = mutableListOf<Block>()
    var lastEnd = 0

    codeBlockRegex.findAll(text).forEach { match ->
        if (match.range.first > lastEnd) {
            val before = text.substring(lastEnd, match.range.first).trim()
            if (before.isNotEmpty()) {
                blocks += parseTextBlock(before)
            }
        }
        val lang = match.groupValues[1].ifEmpty { null }
        val code = match.groupValues[2].trimEnd()
        blocks += Block.CodeBlock(code, lang)
        lastEnd = match.range.last + 1
    }

    if (lastEnd < text.length) {
        val remaining = text.substring(lastEnd).trim()
        if (remaining.isNotEmpty()) {
            blocks += parseTextBlock(remaining)
        }
    }

    return blocks
}

private fun parseTextBlock(text: String): Block.TextBlock {
    val annotated = buildAnnotatedString {
        text.lines().forEachIndexed { index, line ->
            if (index > 0) append('\n')
            appendMarkdownLine(line)
        }
    }
    return Block.TextBlock(annotated)
}

private fun AnnotatedString.Builder.appendMarkdownLine(line: String) {
    val trimmed = line.trimStart()

    // Headers
    when {
        trimmed.startsWith("### ") -> {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp)) {
                appendInline(trimmed.removePrefix("### "))
            }
            return
        }
        trimmed.startsWith("## ") -> {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp)) {
                appendInline(trimmed.removePrefix("## "))
            }
            return
        }
        trimmed.startsWith("# ") -> {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp)) {
                appendInline(trimmed.removePrefix("# "))
            }
            return
        }
    }

    // Bullet lists
    if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
        append("  •  ")
        appendInline(trimmed.drop(2))
        return
    }

    // Numbered lists
    val numberedMatch = Regex("^(\\d+)\\.\\s").find(trimmed)
    if (numberedMatch != null) {
        append("  ${numberedMatch.groupValues[1]}.  ")
        appendInline(trimmed.removePrefix(numberedMatch.value))
        return
    }

    appendInline(line)
}

// ── Inline formatting ──────────────────────────────────────────

private val inlinePatterns = listOf(
    Regex("`([^`]+)`") to InlineStyle.CODE,
    Regex("\\*\\*(.+?)\\*\\*") to InlineStyle.BOLD,
    Regex("\\*(.+?)\\*") to InlineStyle.ITALIC,
)

private enum class InlineStyle { BOLD, ITALIC, CODE }

private fun AnnotatedString.Builder.appendInline(text: String) {
    data class InlineMatch(val range: IntRange, val content: String, val style: InlineStyle)

    val matches = mutableListOf<InlineMatch>()
    for ((regex, style) in inlinePatterns) {
        regex.findAll(text).forEach { m ->
            // Avoid overlapping matches
            if (matches.none { it.range.intersects(m.range) }) {
                matches += InlineMatch(m.range, m.groupValues[1], style)
            }
        }
    }
    matches.sortBy { it.range.first }

    var pos = 0
    for (match in matches) {
        if (match.range.first > pos) {
            append(text.substring(pos, match.range.first))
        }
        when (match.style) {
            InlineStyle.BOLD -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                append(match.content)
            }
            InlineStyle.ITALIC -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                append(match.content)
            }
            InlineStyle.CODE -> withStyle(
                SpanStyle(
                    fontFamily = SnapbugSdkMonoFamily,
                    fontSize = 13.sp,
                    background = SnapbugColors.surfaceContainerHigh.copy(alpha = 0.5f),
                )
            ) {
                append(match.content)
            }
        }
        pos = match.range.last + 1
    }
    if (pos < text.length) {
        append(text.substring(pos))
    }
}

private fun IntRange.intersects(other: IntRange): Boolean =
    first <= other.last && other.first <= last
