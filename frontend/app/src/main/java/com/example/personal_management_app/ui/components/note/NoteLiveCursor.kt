package com.example.personal_management_app.ui.components.note

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personal_management_app.data.realtime.CollaboratorPresence
import kotlin.math.max
import kotlin.math.min

/**
 * Resolved remote collaborator cursor/selection to render inside a [NoteStyledField].
 */
data class RemoteCursor(
    val userId: String,
    val displayName: String,
    val color: Color,
    val selectionStart: Int,
    val selectionEnd: Int,
    val isTyping: Boolean
)

private val CollaboratorCursorPalette = listOf(
    Color(0xFFE53935), // Red
    Color(0xFF1E88E5), // Blue
    Color(0xFF00897B), // Teal
    Color(0xFFFB8C00), // Orange
    Color(0xFF8E24AA), // Purple
    Color(0xFFD81B60), // Pink
    Color(0xFF3949AB), // Indigo
    Color(0xFF43A047)  // Green
)

/**
 * Deterministic, high-contrast cursor color for a collaborator based on [userId].
 */
fun collaboratorCursorColor(userId: String): Color {
    val size = CollaboratorCursorPalette.size
    val idx = ((userId.hashCode() % size) + size) % size
    return CollaboratorCursorPalette[idx]
}

/**
 * Filters [CollaboratorPresence] entries targeting the given editor field ([target], [blockId])
 * and maps them into renderable [RemoteCursor] models.
 */
fun List<CollaboratorPresence>.remoteCursorsFor(
    target: NoteStyleTarget,
    blockId: String
): List<RemoteCursor> {
    if (isEmpty() || target == NoteStyleTarget.None) return emptyList()
    return mapNotNull { member ->
        if (member.role.equals("VIEWER", ignoreCase = true)) return@mapNotNull null
        val matchesField = if (!member.focusTarget.isNullOrBlank()) {
            val targetMatches = member.focusTarget.equals(target.name, ignoreCase = true)
            if (!targetMatches) {
                false
            } else if (target == NoteStyleTarget.Title) {
                true
            } else {
                member.focusedBlockId == blockId
            }
        } else {
            // Legacy presence payloads without focusTarget only carry focusedBlockId for body blocks.
            target != NoteStyleTarget.Title &&
                !member.focusedBlockId.isNullOrBlank() &&
                member.focusedBlockId == blockId
        }
        if (!matchesField) return@mapNotNull null

        val rawStart = member.selectionStart ?: Int.MAX_VALUE
        val rawEnd = member.selectionEnd ?: rawStart
        RemoteCursor(
            userId = member.userId,
            displayName = member.displayName.ifBlank { "User" },
            color = collaboratorCursorColor(member.userId),
            selectionStart = min(rawStart, rawEnd).coerceAtLeast(0),
            selectionEnd = max(rawStart, rawEnd).coerceAtLeast(0),
            isTyping = member.isTyping
        )
    }
}

private val RemoteCursorLabelStyle = TextStyle(
    color = Color.White,
    fontSize = 10.sp,
    fontWeight = FontWeight.SemiBold,
    lineHeight = 12.sp
)

/**
 * Draws remote collaborators' text selections (behind text) and live carets + name flags
 * (on top of text) using the field's [TextLayoutResult].
 */
internal fun Modifier.drawRemoteCursors(
    remoteCursors: List<RemoteCursor>,
    textLayoutResult: TextLayoutResult?,
    textLength: Int,
    textMeasurer: TextMeasurer
): Modifier {
    if (remoteCursors.isEmpty() || textLayoutResult == null) return this
    return this.drawWithContent {
        val maxOffset = min(textLength, textLayoutResult.layoutInput.text.length).coerceAtLeast(0)

        // 1. Draw translucent selection highlights behind the text so characters stay crisp.
        for (cursor in remoteCursors) {
            val start = cursor.selectionStart.coerceIn(0, maxOffset)
            val end = cursor.selectionEnd.coerceIn(0, maxOffset)
            if (start < end) {
                val path = runCatching {
                    textLayoutResult.getPathForRange(start, end)
                }.getOrNull()
                if (path != null) {
                    drawPath(
                        path = path,
                        color = cursor.color.copy(alpha = 0.22f)
                    )
                }
            }
        }

        // 2. Draw the text field content itself.
        drawContent()

        // 3. Draw each remote collaborator's caret bar and floating name pill on top.
        val caretWidthPx = 2.dp.toPx()
        val caretRadiusPx = 1.dp.toPx()
        val pillPadHPx = 5.dp.toPx()
        val pillPadVPx = 1.5.dp.toPx()
        val pillRadiusPx = 4.dp.toPx()
        val pillGapPx = 1.dp.toPx()
        val placedPills = mutableListOf<Rect>()

        for (cursor in remoteCursors) {
            val caretOffset = cursor.selectionEnd.coerceIn(0, maxOffset)
            val cursorRect = runCatching {
                textLayoutResult.getCursorRect(caretOffset)
            }.getOrNull() ?: continue

            val caretHeight = cursorRect.height.coerceAtLeast(16.dp.toPx())
            val caretX = (cursorRect.left - caretWidthPx / 2f)
                .coerceIn(0f, (size.width - caretWidthPx).coerceAtLeast(0f))

            // Vertical caret bar
            drawRoundRect(
                color = cursor.color,
                topLeft = Offset(caretX, cursorRect.top),
                size = Size(caretWidthPx, caretHeight),
                cornerRadius = CornerRadius(caretRadiusPx, caretRadiusPx)
            )

            // Compact collaborator name flag pill
            val labelText = if (cursor.displayName.length > 14) {
                cursor.displayName.take(13) + "…"
            } else {
                cursor.displayName
            }
            val measured = textMeasurer.measure(
                text = labelText,
                style = RemoteCursorLabelStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val pillW = measured.size.width + pillPadHPx * 2f
            val pillH = measured.size.height + pillPadVPx * 2f

            val pillX = caretX.coerceIn(0f, (size.width - pillW).coerceAtLeast(0f))
            var pillY = if (cursorRect.top >= pillH + pillGapPx) {
                cursorRect.top - pillH - pillGapPx
            } else {
                cursorRect.top + caretHeight + pillGapPx
            }

            // Avoid overlapping another collaborator's pill on the same line
            var candidateRect = Rect(pillX, pillY, pillX + pillW, pillY + pillH)
            for (existing in placedPills) {
                if (candidateRect.overlaps(existing)) {
                    pillY = existing.bottom + pillGapPx
                    candidateRect = Rect(pillX, pillY, pillX + pillW, pillY + pillH)
                }
            }
            placedPills.add(candidateRect)

            val pillAlpha = if (cursor.isTyping) 0.96f else 0.85f
            drawRoundRect(
                color = cursor.color.copy(alpha = pillAlpha),
                topLeft = Offset(pillX, pillY),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillRadiusPx, pillRadiusPx)
            )
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(pillX + pillPadHPx, pillY + pillPadVPx)
            )
        }
    }
}
