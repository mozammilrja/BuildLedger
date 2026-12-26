package com.buildledger.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.activeTab

/** How much room the app's window has. Follows rotation, split screen and unfolding; on a phone held upright everything stays as designed. */
object BlWindow {
    /** Lines longer than this are hard to read, and a button across a whole tablet looks lost. */
    val READING: Dp = 720.dp
    val WIDE: Dp = 1_200.dp
    val DIALOG: Dp = 560.dp

    private val size @Composable get() = LocalWindowInfo.current.containerSize
    val width: Dp @Composable get() = with(LocalDensity.current) { size.width.toDp() }
    private val height: Dp @Composable get() = with(LocalDensity.current) { size.height.toDp() }
    /** Tablets, and phones on their side: the places go to the left, where there is room. */
    val sideNavigation: Boolean @Composable get() = width >= 600.dp || height < 480.dp
    /** Two things fit next to each other. Large text needs the whole width sooner. */
    val twoPanes: Boolean @Composable get() = width / LocalDensity.current.fontScale.coerceAtLeast(1f) >= 680.dp
}

/** Side by side when there is room, else one below the other. */
@Composable
fun BlTwoPane(first: @Composable ColumnScope.() -> Unit, second: @Composable ColumnScope.() -> Unit) {
    if (BlWindow.twoPanes) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.lg)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(BlSpace.lg), content = first); Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(BlSpace.lg), content = second)
    } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BlSpace.lg)) { first(); second() }
}

/** Cards of one kind: a list on a phone, two or three in a row with more room, read from left to right. */
@Composable
fun <T> BlCards(items: List<T>, card: @Composable (T) -> Unit) {
    val columns = if (!BlWindow.twoPanes) 1 else if (BlWindow.width >= 1_100.dp) 3 else 2
    if (columns == 1) { items.forEach { card(it) }; return }
    items.chunked(columns).forEach { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.lg)) { row.forEach { Box(Modifier.weight(1f)) { card(it) } }; repeat(columns - row.size) { Spacer(Modifier.weight(1f)) } } }
}

/** The bottom navigation, standing on the left. Same places, same look. */
@Composable
fun BlNavRail(items: List<BlNavItem>, selectedKey: String?, onSelect: (BlNavItem) -> Unit, modifier: Modifier = Modifier) {
    val c = BlTheme.colors
    Row(modifier.fillMaxHeight().background(c.background)) {
        Column(Modifier.width(88.dp).fillMaxHeight().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars).verticalScroll(rememberScrollState()).padding(vertical = BlSpace.sm), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            items.forEach { item -> val sel = item.key == selectedKey
                Column(Modifier.fillMaxWidth().heightIn(min = 60.dp).semantics { selected = sel }.blClickable(role = Role.Tab) { onSelect(item) }.padding(vertical = BlSpace.sm, horizontal = BlSpace.xs), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    BlIcon(item.icon, size = 24.dp, tint = if (sel) c.activeTab else c.onSurfaceSecondary, filled = sel)
                    BlText(item.label, BlTheme.type.labelSm.copy(fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium), color = if (sel) c.activeTab else c.onSurfaceSecondary, maxLines = 1, textAlign = TextAlign.Center)
                } }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))
    }
}
