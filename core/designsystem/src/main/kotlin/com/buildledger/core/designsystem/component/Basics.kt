package com.buildledger.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.buildledger.core.designsystem.BlFonts
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.SYMBOL_CODEPOINTS

/**
 * Material Symbols Outlined icon rendered from the bundled font, so names match the design HTML exactly
 * (e.g. "payments", "how_to_reg"). Unknown names render an empty box of the same size.
 */
@Composable
fun BlIcon(name: String, modifier: Modifier = Modifier, size: Dp = 20.dp, tint: Color = BlTheme.colors.onSurface, filled: Boolean = false, contentDescription: String? = null) {
    val glyph = SYMBOL_CODEPOINTS[name]?.toString() ?: ""
    Text(
        text = glyph,
        // The glyph is a private character: a screen reader must never meet it.
        modifier = modifier.clearAndSetSemantics { if (contentDescription != null) this.contentDescription = contentDescription },
        style = TextStyle(fontFamily = if (filled) BlFonts.symbolsFilled else BlFonts.symbols, fontSize = size.value.sp, lineHeight = size.value.sp, color = tint),
        maxLines = 1,
    )
}

/** Clickable with the standard ripple, a minimum 48dp target and button semantics. */
fun Modifier.blClickable(enabled: Boolean = true, role: Role = Role.Button, selected: Boolean? = null, onClick: () -> Unit): Modifier = this.then(
    // One of several choices: screen readers say whether it is the chosen one, which otherwise only the colour shows.
    if (selected != null) Modifier.selectable(selected = selected, enabled = enabled, role = role, onClick = onClick) else Modifier.clickable(enabled = enabled, role = role, onClick = onClick),
)

/** For a row that is ticked off: a screen reader says "ticked" or "not ticked" and what a tap does. */
fun Modifier.blToggleable(checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit): Modifier = toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)

@Composable
fun BlText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = BlTheme.colors.onSurface,
    maxLines: Int = Int.MAX_VALUE,
    textAlign: TextAlign? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    /** Always whole, on every screen: for values in narrow boxes. */
    whole: Boolean = false,
) {
    // On a very small phone or with large text, a short text gets smaller before a word or an amount in it is divided or cut off, and may take a second line; in running text long words are
    // hyphenated. On every other screen nothing changes.
    val tight = whole || BlWindow.tight; val short = text.length < 60 || maxLines <= 3 && text.length < 130; val size = if (fontSize != TextUnit.Unspecified) fontSize else style.fontSize
    // On a tablet a line stays short enough to read.
    Text(text, if (BlWindow.width > BlWindow.READING) Modifier.widthIn(max = BlWindow.READING).then(modifier) else modifier, color = color, style = if (tight && !short) style.copy(hyphens = Hyphens.Auto) else style, maxLines = if (tight && maxLines == 1 && ' ' in text.trim()) 2 else maxLines, overflow = TextOverflow.Ellipsis,
        textAlign = textAlign, fontSize = fontSize, autoSize = if (tight && short && text.isNotEmpty()) WholeWords(size) else null)
}

/** Dimmed area behind a sheet or dialog drawn by the app itself. Tapping it closes; a screen reader finds it as "Close", apart from the content. */
@Composable
fun BoxScope.BlScrim(onDismiss: () -> Unit) = Box(Modifier.matchParentSize().background(BlTheme.colors.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss).semantics { contentDescription = "Close"; role = Role.Button })
/** Keeps taps on the content from reaching the scrim, without being anything to a screen reader. */
fun Modifier.blConsumeTaps(): Modifier = pointerInput(Unit) { detectTapGestures { } }

/** Flat card: 1dp hairline border, 16dp radius, no shadow (card-elevated in the designs). */
@Composable
fun BlCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    borderColor: Color = BlTheme.colors.border,
    background: Color = BlTheme.colors.surface,
    radius: Dp = BlRadius.md,
    padding: PaddingValues = PaddingValues(BlSpace.lg),
    verticalSpacing: Dp = BlSpace.md,
    /** For a card that is one of several choices: whether it is the chosen one. */
    selected: Boolean? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .clip(shape)
            .background(background, shape)
            .border(1.dp, borderColor, shape)
            .then(if (onClick != null) Modifier.blClickable(role = if (selected != null) Role.RadioButton else Role.Button, selected = selected, onClick = onClick) else Modifier)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        content = content,
    )
}

/** Circular 44dp icon button on the elevated surface (top bar back/actions). */
@Composable
fun BlIconButton(icon: String, contentDescription: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val c = BlTheme.colors
    Box(
        modifier = modifier
            .size(BlSpace.iconButton)
            .clip(CircleShape)
            .background((if (primary) c.primary else c.surfaceElevated).let { if (enabled) it else it.copy(alpha = 0.4f) })
            .then(if (!primary && !c.isDark) Modifier.border(1.dp, c.border, CircleShape) else Modifier)
            .blClickable(enabled) { onClick() }
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) { BlIcon(icon, size = 20.dp, tint = if (primary) c.onPrimary else c.onSurface) }
}

enum class BlButtonStyle { PRIMARY, SECONDARY, OUTLINED, DANGER, GHOST }

/** Pill button, 48dp tall. PRIMARY = crimson fill; SECONDARY = elevated fill; OUTLINED = hairline border. */
@Composable
fun BlButton(
    text: String,
    modifier: Modifier = Modifier,
    style: BlButtonStyle = BlButtonStyle.PRIMARY,
    icon: String? = null,
    enabled: Boolean = true,
    height: Dp = BlSpace.touch,
    /** Smaller for long labels in half-width buttons, so they aren't cut off. */
    horizontalPadding: Dp = BlSpace.xl,
    onClick: () -> Unit,
) {
    val c = BlTheme.colors
    val (bg, fg, border) = when (style) {
        BlButtonStyle.PRIMARY, BlButtonStyle.DANGER -> Triple(c.primary, c.onPrimary, null)
        BlButtonStyle.SECONDARY -> Triple(c.surfaceElevated, c.onSurface, if (c.isDark) null else c.border)
        BlButtonStyle.OUTLINED -> Triple(Color.Transparent, c.onSurface, c.border)
        BlButtonStyle.GHOST -> Triple(Color.Transparent, c.primary, null)
    }
    val shape = RoundedCornerShape(50)
    Row(
        // Never across a whole tablet.
        modifier = Modifier.widthIn(max = BlWindow.READING).then(modifier)
            .heightIn(min = height)
            .clip(shape)
            .background(if (enabled) bg else bg.copy(alpha = 0.4f), shape)
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .blClickable(enabled, onClick = onClick)
            .padding(horizontal = if (BlWindow.tight) horizontalPadding.coerceAtMost(BlSpace.md) else horizontalPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { BlIcon(icon, size = 18.dp, tint = if (enabled) fg else fg.copy(alpha = 0.5f)); Spacer(Modifier.width(BlSpace.sm)) }
        BlText(text, BlTheme.type.labelLg.copy(fontSize = 15.sp), Modifier.weight(1f, fill = false).padding(vertical = BlSpace.xs), color = if (enabled) fg else fg.copy(alpha = 0.6f), maxLines = 2, textAlign = TextAlign.Center, whole = true)
    }
}

/** Sticky bottom action area with a top hairline, holding the screen's primary action (e.g. "Save Payment"). */
@Composable
fun BlBottomActionBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val c = BlTheme.colors
    Column(modifier.fillMaxWidth().background(c.background)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = BlWindow.READING).fillMaxWidth().padding(horizontal = BlSpace.page, vertical = if (BlWindow.low) BlSpace.sm else BlSpace.lg), horizontalArrangement = Arrangement.spacedBy(BlSpace.md), content = content)
    }
}

/** Small uppercase label used above figures ("TOTAL RECORDED COST"). */
@Composable
fun BlOverline(text: String, modifier: Modifier = Modifier, color: Color = BlTheme.colors.onSurfaceSecondary) =
    BlText(text.uppercase(), BlTheme.type.labelMd, modifier.semantics { heading() }, color = color, maxLines = 2)

/** Section heading ("Quick actions") with optional trailing action ("View all"). */
@Composable
fun BlSectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BlText(title, BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm), color = BlTheme.colors.onSurfaceSecondary)
        if (action != null && onAction != null) {
            BlText(action, BlTheme.type.labelMd.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                Modifier.heightIn(min = 32.dp).blClickable(onClick = onAction).padding(vertical = 6.dp), color = BlTheme.colors.onSurface)
        }
    }
}

enum class BadgeTone { NEUTRAL, SUCCESS, WARNING, ERROR, PRIMARY }

/** Status pill (Due, Overpaid, Settled, Offline, Saved). */
@Composable
fun BlBadge(text: String, modifier: Modifier = Modifier, tone: BadgeTone = BadgeTone.NEUTRAL, icon: String? = null) {
    val c = BlTheme.colors
    val fg = when (tone) { BadgeTone.NEUTRAL -> c.onSurface; BadgeTone.SUCCESS -> c.success; BadgeTone.WARNING -> c.warning; BadgeTone.ERROR, BadgeTone.PRIMARY -> c.primary }
    val bg = when (tone) { BadgeTone.NEUTRAL -> if (c.isDark) c.surfaceElevated else c.surfaceSecondary; else -> fg.copy(alpha = 0.14f) }
    val shape = RoundedCornerShape(50)
    Row(
        modifier.clip(shape).background(bg, shape).then(if (tone == BadgeTone.NEUTRAL) Modifier.border(1.dp, c.border, shape) else Modifier)
            .padding(horizontal = BlSpace.sm, vertical = BlSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { BlIcon(icon, size = 14.dp, tint = fg); Spacer(Modifier.width(4.dp)) }
        BlText(text, BlTheme.type.labelSm, color = fg, maxLines = 1)
    }
}

/** Horizontal pill chips/tabs; the selected pill is inverted (white on dark), as on screens 031 and 041. */
@Composable
fun BlChipRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, contentPadding: Dp = BlSpace.page) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = contentPadding),
        horizontalArrangement = Arrangement.spacedBy(BlSpace.xs),
    ) { options.forEachIndexed { i, o -> BlChip(o, i == selected) { onSelect(i) } } }
}

@Composable
fun BlChip(text: String, selected: Boolean, modifier: Modifier = Modifier, icon: String? = null, onClick: () -> Unit) {
    val c = BlTheme.colors
    val shape = RoundedCornerShape(50)
    Row(
        modifier.heightIn(min = 36.dp).clip(shape)
            .background(if (selected) c.selected else c.surface, shape)
            .border(1.dp, if (selected) c.selected else c.border, shape)
            .blClickable(role = Role.Tab, selected = selected, onClick = onClick)
            .padding(horizontal = BlSpace.md, vertical = BlSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { BlIcon(icon, size = 16.dp, tint = if (selected) c.onSelected else c.onSurface); Spacer(Modifier.width(4.dp)) }
        BlText(text, BlTheme.type.labelMd.copy(fontSize = 13.sp), color = if (selected) c.onSelected else c.onSurface, maxLines = 1)
    }
}

/** Equal-width segmented choice (Payment method UPI/Cash/Bank; units ft/m). Where the words have no room, in two rows or more. */
@Composable
fun <T> BlSegmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, height: Dp = 44.dp, accent: Boolean = false) {
    val c = BlTheme.colors
    val selBg = if (accent) c.primary else c.selected
    val selFg = if (accent) c.onPrimary else c.onSelected
    val perRow = if (BlWindow.tight) BlWindow.columns(options.size, 6.2.dp * (options.maxOfOrNull { it.second.length } ?: 1).coerceAtLeast(3) + 8.dp).let { if (it >= options.size) it else if (options.size == 4 && it == 3) 2 else it } else options.size
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) { options.chunked(perRow.coerceAtLeast(1)).forEach { part -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
        part.forEach { (value, label) ->
            val sel = value == selected
            val shape = RoundedCornerShape(BlRadius.default)
            Box(
                Modifier.weight(1f).height(height).clip(shape).background(if (sel) selBg else c.surface, shape)
                    .border(1.dp, if (sel) selBg else c.border, shape).blClickable(role = Role.RadioButton, selected = sel) { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) { BlText(label, BlTheme.type.labelMd.copy(fontSize = 13.sp), Modifier.padding(horizontal = 2.dp), color = if (sel) selFg else c.onSurface, maxLines = 1, textAlign = TextAlign.Center) }
        }
        repeat(perRow - part.size) { Spacer(Modifier.weight(1f)) }
    } } }
}

/** Circular avatar with initials ("RM"). */
@Composable
fun BlAvatar(name: String, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val initials = name.split(' ', '-').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
    Box(modifier.size(size).clip(CircleShape).background(BlTheme.colors.surfaceElevated), contentAlignment = Alignment.Center) {
        BlText(initials, BlTheme.type.titleSm, color = BlTheme.colors.onSurface)
    }
}

/** Linear progress / budget bar (8dp, fully rounded). */
@Composable
fun BlProgressBar(fraction: Float, modifier: Modifier = Modifier, color: Color = BlTheme.colors.primary, height: Dp = 8.dp) {
    val c = BlTheme.colors
    val shape = RoundedCornerShape(50)
    Box(modifier.fillMaxWidth().height(height).clip(shape).background(if (c.isDark) c.backgroundSecondary else c.surfaceSecondary)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(height).clip(shape).background(color))
    }
}

@Composable
fun BlDivider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(BlTheme.colors.border))

/** Label/value row used in breakdown cards ("Base (2,809 sq ft × ₹65)" … "₹1,82,585"). */
/** Takes no more than this [part] of the row, so that the name beside it keeps its room. */
fun Modifier.blAtMost(part: Float): Modifier = layout { m, c -> val p = m.measure(if (c.hasBoundedWidth) c.copy(minWidth = 0, maxWidth = (c.maxWidth * part).toInt()) else c); layout(p.width, p.height) { p.place(0, 0) } }

@Composable
fun BlKeyValue(label: String, value: String, modifier: Modifier = Modifier, emphasis: Boolean = false, valueColor: Color = BlTheme.colors.onSurface, mono: Boolean = true) {
    Row(modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        BlText(label, if (emphasis) BlTheme.type.titleSm else BlTheme.type.bodySm.copy(fontSize = 13.sp), Modifier.weight(1f).padding(end = BlSpace.sm),
            color = if (emphasis) BlTheme.colors.onSurface else BlTheme.colors.onSurfaceSecondary)
        BlText(value, if (mono) BlTheme.type.monoSm.copy(fontSize = 13.sp) else BlTheme.type.titleSm, Modifier.blAtMost(0.66f), color = valueColor, maxLines = 2, textAlign = TextAlign.End)
    }
}

/** Three-up stat strip (PRESENT / ABSENT / TODAY WAGE), as on screens 041 and 056. */
@Composable
fun BlStatStrip(stats: List<Triple<String, String, Color?>>, modifier: Modifier = Modifier, footer: (@Composable ColumnScope.() -> Unit)? = null) {
    BlCard(modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.md), verticalSpacing = BlSpace.sm) {
        Row(Modifier.fillMaxWidth()) {
            stats.forEachIndexed { i, (label, value, color) ->
                Column(Modifier.weight(1f).padding(end = if (i < stats.lastIndex) BlSpace.sm else 0.dp)) {
                    BlOverline(label)
                    Spacer(Modifier.height(2.dp))
                    BlText(value, if (i == 0) BlTheme.type.displayMdMobile else BlTheme.type.monoMd, color = color ?: BlTheme.colors.onSurface, maxLines = 1)
                }
            }
        }
        footer?.invoke(this)
    }
}

/** Quick-action tile (icon + short label) from the dashboard grid. */
@Composable
fun BlActionTile(icon: String, label: String, modifier: Modifier = Modifier, accent: Boolean = false, onClick: () -> Unit) {
    val c = BlTheme.colors
    val shape = RoundedCornerShape(BlRadius.default)
    Column(
        modifier.heightIn(min = 68.dp).clip(shape).background(c.surface, shape).border(1.dp, c.border, shape).blClickable(onClick = onClick).padding(horizontal = BlSpace.xs, vertical = BlSpace.sm),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(BlSpace.xs, Alignment.CenterVertically),
    ) {
        BlIcon(icon, size = 20.dp, tint = if (accent) c.primary else c.onSurface)
        // Eight of them stand in half a tablet too, where "Attendance" and "Calculator" have as little room as on a small phone.
        BlText(label, BlTheme.type.labelSm, color = c.onSurface, maxLines = 2, textAlign = TextAlign.Center, whole = true)
    }
}

/** Generic list row card: optional avatar/icon, title, mono subtitle, trailing value + caption. */
@Composable
fun BlListCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: String? = null,
    avatarName: String? = null,
    trailing: String? = null,
    trailingCaption: String? = null,
    trailingColor: Color = BlTheme.colors.onSurface,
    badge: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = BlTheme.colors
    BlCard(modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(BlSpace.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (avatarName != null) { BlAvatar(avatarName); Spacer(Modifier.width(BlSpace.md)) }
            else if (leadingIcon != null) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(BlRadius.sm)).background(c.surfaceElevated), contentAlignment = Alignment.Center) { BlIcon(leadingIcon, size = 20.dp) }
                Spacer(Modifier.width(BlSpace.md))
            }
            Column(Modifier.weight(1f)) {
                BlText(title, BlTheme.type.titleMd.copy(fontSize = 14.sp), maxLines = 2)
                if (subtitle != null) BlText(subtitle, BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 2)
                if (badge != null) { Spacer(Modifier.height(4.dp)); badge() }
            }
            if (trailing != null || trailingCaption != null) {
                Spacer(Modifier.width(BlSpace.sm))
                Column(Modifier.blAtMost(0.6f), horizontalAlignment = Alignment.End) {
                    if (trailing != null) BlText(trailing, BlTheme.type.monoSm.copy(fontSize = 13.sp), color = trailingColor, maxLines = 1)
                    if (trailingCaption != null) BlText(trailingCaption, BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1)
                }
            }
            if (onClick != null && trailing == null && trailingCaption == null) BlIcon("chevron_right", size = 18.dp, tint = c.onSurfaceSecondary)
        }
    }
}

/** Banner for alerts like "Unverified overpayment: ₹7,050" (warning border). */
@Composable
fun BlAlertBanner(title: String, body: String, modifier: Modifier = Modifier, tone: BadgeTone = BadgeTone.WARNING, icon: String = "warning", onClick: (() -> Unit)? = null) {
    val c = BlTheme.colors
    val accent = when (tone) { BadgeTone.WARNING -> c.warning; BadgeTone.ERROR, BadgeTone.PRIMARY -> c.primary; BadgeTone.SUCCESS -> c.success; BadgeTone.NEUTRAL -> c.border }
    BlCard(modifier.fillMaxWidth(), onClick = onClick, borderColor = accent, padding = PaddingValues(BlSpace.md)) {
        Row(verticalAlignment = Alignment.Top) {
            BlIcon(icon, size = 20.dp, tint = accent, modifier = Modifier.padding(top = 1.dp))
            Spacer(Modifier.width(BlSpace.md))
            Column(Modifier.weight(1f)) {
                BlText(title, BlTheme.type.titleSm)
                if (body.isNotEmpty()) BlText(body, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
            if (onClick != null) BlIcon("chevron_right", size = 18.dp, tint = c.onSurfaceSecondary)
        }
    }
}
