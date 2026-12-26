package com.buildledger.core.designsystem.component

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit

/** The largest size, down to half of [size], at which nothing is cut off and no word, amount or date is divided between two lines. */
internal data class WholeWords(private val size: TextUnit) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        for (part in STEPS) { val s = size * part; val r = performLayout(constraints, text, s); if (!r.didOverflowHeight && !(r.lineCount > 0 && r.isLineEllipsized(r.lineCount - 1)) && r.dividedAt() == null) return s }
        return size * STEPS.last()
    }

    private companion object { val STEPS = floatArrayOf(1f, 0.94f, 0.88f, 0.82f, 0.76f, 0.7f, 0.64f, 0.58f, 0.5f) }
}

/** Where a line ends in the middle of a word, an amount (₹2,12,585) or a date (26/12/2026); null when all are whole. */
fun TextLayoutResult.dividedAt(): Int? { val s = layoutInput.text.text
    return (0 until lineCount - 1).map { getLineEnd(it) }.firstOrNull { e -> e in 1 until s.length && s[e].isLetterOrDigit() && (s[e - 1].isLetterOrDigit() || s[e - 1] == '₹' || s[e].isDigit() && s[e - 1] in ",./" && e > 1 && s[e - 2].isDigit()) } }
