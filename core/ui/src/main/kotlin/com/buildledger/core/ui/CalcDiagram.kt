package com.buildledger.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.buildledger.core.calculations.CalculatorCategory
import com.buildledger.core.designsystem.BlTheme

/**
 * Line schematic shown in a calculator's "Geometric reference" card (designs 111–168): one simple drawing per category
 * (wall with openings, slab, bar and stirrup, trench, tile grid…). Decorative; the formula caption carries the meaning.
 */
@Composable
fun CalcDiagram(category: CalculatorCategory, modifier: Modifier = Modifier) {
    val c = BlTheme.colors
    val line = c.onSurface.copy(alpha = 0.85f)
    val accent = c.primary
    Box(modifier.fillMaxWidth().height(88.dp).border(1.dp, c.border, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Canvas(Modifier.fillMaxWidth().height(64.dp)) {
            val st = Stroke(1.2.dp.toPx())
            when (category) {
                CalculatorCategory.CONCRETE -> slab(line, st)
                CalculatorCategory.PLASTER_MASONRY -> wall(line, accent, st)
                CalculatorCategory.STEEL -> bar(line, accent, st)
                CalculatorCategory.FINISHING -> paintedWall(line, accent, st)
                CalculatorCategory.EARTHWORK -> trench(line, st)
                CalculatorCategory.WOOD -> plank(line, st)
                CalculatorCategory.SERVICES -> pipe(line, st)
                CalculatorCategory.TILES -> tiles(line, st)
                CalculatorCategory.GEOMETRY -> plan(line, accent, st)
                CalculatorCategory.CONVERTERS, CalculatorCategory.LABOUR -> ruler(line, st)
            }
        }
    }
}

private fun DrawScope.box(x: Float, y: Float, w: Float, h: Float, color: Color, st: Stroke) = drawRect(color, Offset(x, y), Size(w, h), style = st)

private fun DrawScope.slab(c: Color, st: Stroke) {
    val w = size.width * 0.5f; val d = size.height * 0.35f; val t = size.height * 0.16f
    val x0 = (size.width - w - d) / 2; val y0 = size.height * 0.25f
    val top = Path().apply { moveTo(x0 + d, y0); lineTo(x0 + d + w, y0); lineTo(x0 + w, y0 + d); lineTo(x0, y0 + d); close() }
    drawPath(top, c, style = st)
    box(x0, y0 + d, w, t, c, st)
    drawLine(c, Offset(x0 + w + d, y0), Offset(x0 + w + d, y0 + t), st.width)
    drawLine(c, Offset(x0 + w + d, y0 + t), Offset(x0 + w, y0 + d + t), st.width)
}

private fun DrawScope.wall(c: Color, a: Color, st: Stroke) {
    val w = size.width * 0.6f; val h = size.height * 0.85f; val x0 = (size.width - w) / 2; val y0 = size.height * 0.08f
    box(x0, y0, w, h, c, st)
    box(x0 + w * 0.12f, y0 + h * 0.35f, w * 0.14f, h * 0.65f, a, st)          // door
    box(x0 + w * 0.5f, y0 + h * 0.25f, w * 0.24f, h * 0.3f, a, st)            // window
    box(x0 + w * 0.82f, y0 + h * 0.12f, w * 0.1f, h * 0.12f, a, st)           // ventilator
}

private fun DrawScope.bar(c: Color, a: Color, st: Stroke) {
    val y = size.height * 0.5f; val x0 = size.width * 0.12f; val x1 = size.width * 0.6f
    drawLine(c, Offset(x0, y - 6f), Offset(x1, y - 6f), st.width); drawLine(c, Offset(x0, y + 6f), Offset(x1, y + 6f), st.width)
    var x = x0 + 8f; while (x < x1) { drawLine(c, Offset(x, y - 6f), Offset(x + 6f, y + 6f), st.width); x += 14f }
    box(size.width * 0.7f, size.height * 0.15f, size.width * 0.16f, size.height * 0.7f, a, st)
    drawLine(a, Offset(size.width * 0.7f, size.height * 0.15f), Offset(size.width * 0.74f, size.height * 0.28f), st.width)
}

private fun DrawScope.paintedWall(c: Color, a: Color, st: Stroke) {
    val w = size.width * 0.6f; val h = size.height * 0.85f; val x0 = (size.width - w) / 2; val y0 = size.height * 0.08f
    box(x0, y0, w, h, c, st)
    for (i in 0 until 6) { val x = x0 + w * (0.1f + i * 0.15f); drawLine(a.copy(alpha = 0.7f), Offset(x, y0 + h * 0.15f), Offset(x + w * 0.08f, y0 + h * 0.85f), st.width) }
}

private fun DrawScope.trench(c: Color, st: Stroke) {
    val y = size.height * 0.2f
    drawLine(c, Offset(size.width * 0.1f, y), Offset(size.width * 0.3f, y), st.width)
    drawLine(c, Offset(size.width * 0.7f, y), Offset(size.width * 0.9f, y), st.width)
    val p = Path().apply { moveTo(size.width * 0.3f, y); lineTo(size.width * 0.36f, size.height * 0.9f); lineTo(size.width * 0.64f, size.height * 0.9f); lineTo(size.width * 0.7f, y) }
    drawPath(p, c, style = st)
}

private fun DrawScope.plank(c: Color, st: Stroke) {
    val w = size.width * 0.6f; val h = size.height * 0.4f; val x0 = (size.width - w) / 2; val y0 = size.height * 0.3f
    box(x0, y0, w, h, c, st)
    for (i in 1..3) drawLine(c.copy(alpha = 0.5f), Offset(x0 + 6f, y0 + h * i / 4), Offset(x0 + w - 6f, y0 + h * i / 4 + 3f), st.width)
}

private fun DrawScope.pipe(c: Color, st: Stroke) {
    val y = size.height * 0.4f; val x0 = size.width * 0.15f; val xe = size.width * 0.65f; val r = size.height * 0.12f
    drawLine(c, Offset(x0, y - r), Offset(xe, y - r), st.width); drawLine(c, Offset(x0, y + r), Offset(xe - 2 * r, y + r), st.width)
    drawLine(c, Offset(xe, y - r), Offset(xe, size.height * 0.95f), st.width); drawLine(c, Offset(xe - 2 * r, y + r), Offset(xe - 2 * r, size.height * 0.95f), st.width)
}

private fun DrawScope.tiles(c: Color, st: Stroke) {
    val cols = 6; val rows = 3; val t = minOf(size.width * 0.6f / cols, size.height * 0.9f / rows)
    val x0 = (size.width - t * cols) / 2; val y0 = (size.height - t * rows) / 2
    for (r in 0 until rows) for (k in 0 until cols) box(x0 + k * t + 2f, y0 + r * t + 2f, t - 4f, t - 4f, c, st)
}

private fun DrawScope.plan(c: Color, a: Color, st: Stroke) {
    val w = size.width * 0.5f; val h = size.height * 0.6f; val x0 = (size.width - w) / 2; val y0 = size.height * 0.1f
    box(x0, y0, w, h, c, st)
    val y = y0 + h + size.height * 0.15f
    drawLine(a, Offset(x0, y), Offset(x0 + w, y), st.width); drawLine(a, Offset(x0, y - 5f), Offset(x0, y + 5f), st.width); drawLine(a, Offset(x0 + w, y - 5f), Offset(x0 + w, y + 5f), st.width)
}

private fun DrawScope.ruler(c: Color, st: Stroke) {
    val w = size.width * 0.7f; val h = size.height * 0.35f; val x0 = (size.width - w) / 2; val y0 = size.height * 0.3f
    box(x0, y0, w, h, c, st)
    for (i in 1 until 20) { val x = x0 + w * i / 20; drawLine(c, Offset(x, y0), Offset(x, y0 + if (i % 5 == 0) h * 0.6f else h * 0.3f), st.width) }
}
