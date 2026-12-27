package com.buildledger.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/**
 * The icon of the app: a letter B laid from bricks, the last one in red. Same numbers as `scripts/generate_icons.py`, so that it lies exactly on the picture Android shows
 * while the app starts, if [size] is that of Android's (288 dp). [last]: how much of the last brick can be seen, read while drawing.
 */
@Composable
fun BlBricks(size: Dp, modifier: Modifier = Modifier, last: () -> Float = { 1f }) = Canvas(modifier.size(size)) {
    val unit = this.size.width / CANVAS; val radius = CornerRadius(1.5f * unit)
    WALL.forEachIndexed { row, bricks -> bricks.forEachIndexed { i, (from, to) -> val red = row == 0 && i == 1
        drawRoundRect(if (red) RED else LIGHT, Offset((LEFT + from) * unit, (TOP + row * (ROW + GAP)) * unit), Size((to - from) * unit, ROW * unit), radius, alpha = if (red) last() else 1f) } }
}

private const val CANVAS = 108f; private const val ROW = 7.6f; private const val GAP = 1.6f; private const val LEFT = 54 - 34f / 2; private const val TOP = 54 - (5 * ROW + 4 * GAP) / 2
private val LIGHT = Color(0xFFF5F5F5); private val RED = Color(0xFFE32636)
/** Each row from top to bottom: where its bricks begin and end. */
private val WALL = listOf(listOf(0f to 18f, 19.6f to 31f), listOf(0f to 10f, 24f to 34f), listOf(0f to 13f, 14.6f to 31f), listOf(0f to 10f, 24f to 34f), listOf(0f to 18f, 19.6f to 31f))
