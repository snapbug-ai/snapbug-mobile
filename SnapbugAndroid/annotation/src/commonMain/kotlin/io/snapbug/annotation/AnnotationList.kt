package io.snapbug.annotation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun AnnotationList(
    annotations: List<Annotation>,
    strings: AnnotationScreenStrings,
    selectedIndex: Int = -1,
    listState: LazyListState = LazyListState(),
    modifier: Modifier = Modifier,
    onLabelChange: (index: Int, text: String) -> Unit,
    onDelete: (index: Int) -> Unit,
    onSelect: (index: Int) -> Unit = {},
) {
    val colors = AnnotationTheme.colors
    Column(
        modifier = modifier
            .background(colors.background)
            .padding(top = 4.dp),
    ) {
        Text(
            text = strings.annotationListTitle(annotations.size),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp, end = 16.dp, bottom = 8.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(annotations) { index, annotation ->
                AnnotationListItem(
                    index = index,
                    annotation = annotation,
                    strings = strings,
                    isSelected = index == selectedIndex,
                    onLabelChange = { onLabelChange(index, it) },
                    onDelete = { onDelete(index) },
                    onSelect = { onSelect(index) },
                )
            }
        }
    }
}

@Composable
internal fun AnnotationListItem(
    index: Int,
    annotation: Annotation,
    strings: AnnotationScreenStrings,
    isSelected: Boolean = false,
    onLabelChange: (String) -> Unit,
    onDelete: () -> Unit,
    onSelect: () -> Unit = {},
) {
    // Same fallback as the canvas, so the dot matches the drawn mark.
    val color = Color(annotation.effectiveColorArgb(AnnotationMarkColor.toArgb()))
    val (typeIcon, typeName, subtitle) = annotation.display(strings)

    val colors = AnnotationTheme.colors
    // Recorder-style row card: white with a subtle outline; the selected row is
    // tinted with the light-green container and outlined with its color.
    val cardShape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(if (isSelected) colors.selectionHighlight else colors.surface)
            .border(1.dp, if (isSelected) color else colors.outline, cardShape)
            .clickable(onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Color dot
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(10.dp))

            // Type icon
            Text(
                text = typeIcon,
                color = colors.onSurfaceVariant,
                fontSize = 14.sp,
            )
            Spacer(Modifier.width(8.dp))

            // Name + subtitle
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "#${index + 1} $typeName",
                    color = colors.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                // Arrows/rects show their comment in the inline field below, not as a subtitle.
                if (!annotation.supportsLabel && !subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = if (isSelected) colors.accent else colors.onSurfaceVariant,
                        fontSize = 12.sp,
                        maxLines = 1,
                        // Default overflow is Clip: a long label just stopped mid-word with no
                        // sign anything was missing.
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Delete button
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surfaceVariant)
                    .clickable(onClick = onDelete)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "✕",
                    color = colors.error,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Inline comment (arrows and rects). No autofocus: the person draws first and types
        // only if they want to; every edit replaces the mark in the list.
        if (annotation.supportsLabel) {
            Spacer(Modifier.height(8.dp))
            val textStyle = TextStyle(color = colors.onSurface, fontSize = 14.sp)
            BasicTextField(
                value = annotation.editableLabel.orEmpty(),
                onValueChange = onLabelChange,
                singleLine = true,
                textStyle = textStyle,
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.surfaceVariant)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        if (annotation.editableLabel.isNullOrEmpty()) {
                            Text(
                                text = strings.commentOptionalPlaceholder,
                                color = colors.onSurfaceVariant,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                },
            )
        }
    }
}
