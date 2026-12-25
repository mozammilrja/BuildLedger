package com.buildledger.feature.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.ProjectStatus
import java.math.BigDecimal

/** Compact crimson pill used in top bars ("+ New", "+ Add") on 011, 017, 019 and 022. */
@Composable
internal fun PillAction(text: String, icon: String? = "add", primary: Boolean = true, onClick: () -> Unit) {
    val c = BlTheme.colors
    val shape = RoundedCornerShape(50)
    val fg = if (primary) c.onPrimary else c.onSurface
    Row(
        Modifier.heightIn(min = 40.dp).clip(shape).background(if (primary) c.primary else c.surface)
            .then(if (primary) Modifier else Modifier.border(1.dp, c.border, shape))
            .blClickable(onClick = onClick).padding(horizontal = BlSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { BlIcon(icon, size = 18.dp, tint = fg); Spacer(Modifier.width(BlSpace.xs)) }
        BlText(text, BlTheme.type.labelLg.copy(fontSize = 13.sp), color = fg, maxLines = 1)
    }
}

/** Underlined text action ("Full breakdown", "Manage rooms", "Restore"). */
@Composable
internal fun LinkText(text: String, modifier: Modifier = Modifier, color: Color = BlTheme.colors.onSurface, onClick: () -> Unit) =
    BlText(text, BlTheme.type.labelMd.copy(textDecoration = TextDecoration.Underline), modifier.heightIn(min = 32.dp).blClickable(onClick = onClick).padding(vertical = 6.dp),
        color = color, maxLines = 1)

/** Label over a figure, as in the stat cards on 021 and 024 ("Floor area 1,404.5 sq ft"). */
@Composable
internal fun StatFigure(label: String, value: String, modifier: Modifier = Modifier, unit: String? = null) {
    val c = BlTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BlText(label, BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1)
        Row(verticalAlignment = Alignment.Bottom) {
            BlText(value, BlTheme.type.displayMdMobile, maxLines = 1)
            if (unit != null) { Spacer(Modifier.width(BlSpace.xs)); BlText(unit, BlTheme.type.monoSm, color = c.onSurfaceSecondary, modifier = Modifier.padding(bottom = 2.dp)) }
        }
    }
}

internal fun ProjectStatus.tone(): BadgeTone = when (this) {
    ProjectStatus.COMPLETED -> BadgeTone.SUCCESS
    ProjectStatus.ON_HOLD -> BadgeTone.WARNING
    else -> BadgeTone.NEUTRAL
}

internal fun BigDecimal.ft(): String = "${IndianFormat.quantity(this)} ft"
internal fun BigDecimal.sqft(): String = "${IndianFormat.quantity(this)} sq ft"
internal fun dims(length: BigDecimal?, width: BigDecimal?): String? = if (length == null || width == null) null else "${length.ft()} × ${width.ft()}"

/** "Ground Floor" → "Ground", so a building reads "Ground + First". */
internal fun shortFloor(name: String) = name.removeSuffix(" Floor").removeSuffix(" floor").trim()

/** Text field value for an optional decimal ("26.5"), empty when absent. */
internal fun BigDecimal?.field(): String = this?.stripTrailingZeros()?.toPlainString() ?: ""
