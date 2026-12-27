package com.buildledger.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.model.AttendanceStatus

data class ChartBar(val label: String, val value: Long, val display: String, val highlight: Boolean = false)

/** Vertical bar chart (monthly spend trend 233, cash flow 081). Values are plain longs (paise); labels pre-formatted. */
@Composable
fun BlBarChart(bars: List<ChartBar>, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 160.dp, description: String = "Bar chart") {
    val c = BlTheme.colors
    val max = (bars.maxOfOrNull { it.value } ?: 0L).coerceAtLeast(1L)
    Column(modifier.fillMaxWidth().semantics { contentDescription = description + ": " + bars.joinToString { "${it.label} ${it.display}" } }) {
        Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(BlSpace.sm), verticalAlignment = Alignment.Bottom) {
            bars.forEach { b ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    BlText(b.display, BlTheme.type.monoSm.copy(fontSize = BlTheme.type.monoSm.fontSize * 0.85f), color = c.onSurfaceSecondary, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    val frac = (b.value.toFloat() / max).coerceIn(0.02f, 1f)
                    Box(Modifier.fillMaxWidth().height(height * frac * 0.8f).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                        .background(if (b.highlight) c.primary else c.onSurfaceSecondary.copy(alpha = 0.5f)))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            bars.forEach { BlText(it.label, BlTheme.type.labelSm, Modifier.weight(1f), color = c.onSurfaceSecondary, textAlign = TextAlign.Center, maxLines = 1) }
        }
    }
}

/** Horizontal share bars (cost by category 232, expense categories 095). */
@Composable
fun BlShareBars(rows: List<Triple<String, String, Float>>, modifier: Modifier = Modifier) {
    val c = BlTheme.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
        rows.forEachIndexed { i, (label, value, frac) ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    BlText(label, BlTheme.type.bodySm, Modifier.weight(1f).padding(end = BlSpace.sm), color = c.onSurface, maxLines = 1)
                    BlText(value, BlTheme.type.monoSm, color = c.onSurface)
                }
                BlProgressBar(frac, color = if (i == 0) c.primary else c.onSurfaceSecondary.copy(alpha = 0.6f), height = 6.dp)
            }
        }
    }
}

/** Donut chart for proportions (payment method breakdown 080). Colours cycle through monochrome steps + crimson. */
@Composable
fun BlDonut(values: List<Float>, modifier: Modifier = Modifier, centerLabel: String = "", centerValue: String = "") {
    val c = BlTheme.colors
    val palette = listOf(c.primary, c.onSurface, c.onSurfaceSecondary, c.onSurfaceMuted, c.border)
    val total = values.sum().takeIf { it > 0f } ?: 1f
    Box(modifier.size(160.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(160.dp)) {
            var start = -90f
            val stroke = 22.dp.toPx()
            values.forEachIndexed { i, v ->
                val sweep = 360f * v / total
                drawArc(palette[i % palette.size], start, (sweep - 1.5f).coerceAtLeast(0f), false,
                    topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke), style = Stroke(stroke))
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (centerValue.isNotEmpty()) BlText(centerValue, BlTheme.type.displayMdMobile)
            if (centerLabel.isNotEmpty()) BlText(centerLabel, BlTheme.type.labelSm, color = c.onSurfaceSecondary)
        }
    }
}

/** Simple line chart (cumulative cash flow). */
@Composable
fun BlLineChart(points: List<Long>, modifier: Modifier = Modifier, color: Color = BlTheme.colors.primary) {
    val c = BlTheme.colors
    Canvas(modifier.fillMaxWidth().height(120.dp)) {
        if (points.size < 2) return@Canvas
        val max = points.max().coerceAtLeast(1); val min = points.min().coerceAtMost(0)
        val range = (max - min).coerceAtLeast(1).toFloat()
        val dx = size.width / (points.size - 1)
        val path = Path()
        points.forEachIndexed { i, p ->
            val x = i * dx; val y = size.height - ((p - min) / range) * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawLine(c.border, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        drawPath(path, color, style = Stroke(2.dp.toPx()))
    }
}

/** Attendance controls: Full (1.0) / Half (0.5) / Absent, as on screen 056. Full = success fill, Half = warning fill. */
@Composable
fun BlAttendanceToggle(selected: AttendanceStatus?, onSelect: (AttendanceStatus) -> Unit, modifier: Modifier = Modifier) {
    val c = BlTheme.colors
    val options = listOf(AttendanceStatus.PRESENT to "Full (1.0)", AttendanceStatus.HALF_DAY to "Half (0.5)", AttendanceStatus.ABSENT to "Absent")
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
        options.forEach { (status, label) ->
            val sel = status == selected
            val (bg, fg) = when {
                !sel -> c.surfaceElevated to c.onSurface
                status == AttendanceStatus.PRESENT -> c.success to c.onSuccess
                status == AttendanceStatus.HALF_DAY -> c.warning to c.onWarning
                else -> c.selected to c.onSelected
            }
            val shape = RoundedCornerShape(BlRadius.default)
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp).clip(shape).background(bg, shape)
                    // White on a white card: in the light theme only the outline shows that this can be pressed.
                    .then(if (!sel && !c.isDark) Modifier.border(1.dp, c.border, shape) else Modifier)
                    .blClickable(role = Role.RadioButton, selected = sel) { onSelect(status) },
                contentAlignment = Alignment.Center,
            ) { BlText(label, BlTheme.type.labelMd.copy(fontSize = BlTheme.type.labelMd.fontSize * 1.05f), color = fg, maxLines = 1) }
        }
    }
}

/** [isToday] draws the frame around the chosen day; [says] is what a screen reader reads in place of the number and its mark. */
data class CalendarDay(val day: Int, val mark: String = "", val tone: BadgeTone = BadgeTone.NEUTRAL, val inMonth: Boolean = true, val isToday: Boolean = false, val says: String? = null)

/** Monthly attendance calendar grid with P / ½ / A indicators (screen 059). Weeks start Monday. */
@Composable
fun BlCalendarGrid(days: List<CalendarDay>, modifier: Modifier = Modifier, onDay: ((Int) -> Unit)? = null) {
    val c = BlTheme.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach { BlText(it, BlTheme.type.labelSm, Modifier.weight(1f), color = c.onSurfaceSecondary, textAlign = TextAlign.Center) }
        }
        days.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { d ->
                    val accent = when (d.tone) { BadgeTone.SUCCESS -> c.success; BadgeTone.WARNING -> c.warning; BadgeTone.ERROR, BadgeTone.PRIMARY -> c.primary; else -> c.onSurfaceSecondary }
                    val shape = RoundedCornerShape(BlRadius.sm)
                    Column(
                        Modifier.weight(1f).aspectRatio(0.9f).clip(shape)
                            .background(if (d.mark.isNotEmpty() && d.inMonth) accent.copy(alpha = 0.14f) else c.surface, shape)
                            .then(if (d.isToday) Modifier.border(1.dp, c.primary, shape) else Modifier)
                            .then(if (onDay != null && d.inMonth) Modifier.blClickable(selected = d.isToday) { onDay(d.day) } else Modifier)
                            .then(if (d.says != null) Modifier.semantics { contentDescription = d.says } else Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        if (d.inMonth) {
                            BlText(d.day.toString(), BlTheme.type.monoSm, color = c.onSurface)
                            if (d.mark.isNotEmpty()) BlText(d.mark, BlTheme.type.labelSm, color = accent)
                        }
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Legend dot + label. */
@Composable
fun BlLegend(color: Color, label: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        BlText(label, BlTheme.type.labelSm, color = BlTheme.colors.onSurfaceSecondary)
    }
}

/** Stage progress row (stage name, percent, bar) for 036/197. */
@Composable
fun BlStageRow(stage: String, percent: Int, modifier: Modifier = Modifier, caption: String? = null, onClick: (() -> Unit)? = null) {
    val c = BlTheme.colors
    Column(modifier.fillMaxWidth().then(if (onClick != null) Modifier.blClickable(onClick = onClick) else Modifier).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BlText(stage, BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm))
            BlText("$percent%", BlTheme.type.monoSm, color = if (percent >= 100) c.success else c.onSurface)
        }
        BlProgressBar(percent / 100f, color = if (percent >= 100) c.success else c.primary, height = 6.dp)
        if (caption != null) BlText(caption, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
}
