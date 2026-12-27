package com.buildledger.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentWithReceiverOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.activeTab

/**
 * Sub-screen top app bar from the designs: 44dp circular back button, title (headline-sm), optional mono subtitle,
 * trailing circular actions, and a hairline bottom border. Sticky (placed outside the scrolling content).
 */
@Composable
fun BlTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    /** Numbers below the title aren't known yet: a grey bar stands for them, never "0 records". */
    loading: Boolean = false,
) {
    val c = BlTheme.colors
    Column(modifier.fillMaxWidth().background(c.background)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (BlWindow.low) 52.dp else 68.dp).padding(horizontal = BlSpace.page, vertical = if (BlWindow.low) BlSpace.xs else BlSpace.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                BlIconButton("arrow_back", "Back", onClick = onBack)
                Spacer(Modifier.width(BlSpace.md))
            }
            Column(Modifier.weight(1f)) {
                BlText(title, BlTheme.type.headlineSm.copy(fontSize = BlTheme.type.headlineSm.fontSize * 1.06f), Modifier.semantics { heading() }, maxLines = 2)
                if (loading && subtitle != null && subtitle.any(Char::isDigit)) BlSkeletonLine(Modifier.padding(vertical = 3.dp), 110.dp, 10.dp, silent = true)
                else if (!subtitle.isNullOrEmpty()) BlText(subtitle, BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 2)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
        BlDivider()
    }
}

@Immutable
data class BlNavItem(val key: String, val label: String, val icon: String)

/** 5-item fixed bottom navigation: Home, Work, Ledger, Tools, More. Active item uses the crimson accent. */
@Composable
fun BlBottomNav(items: List<BlNavItem>, selectedKey: String?, onSelect: (BlNavItem) -> Unit, modifier: Modifier = Modifier) {
    val c = BlTheme.colors
    Column(modifier.fillMaxWidth().background(c.background)) {
        BlDivider()
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            items.forEach { item ->
                val sel = item.key == selectedKey
                Column(
                    Modifier.weight(1f).heightIn(min = 48.dp).semantics { selected = sel }.blClickable(role = androidx.compose.ui.semantics.Role.Tab) { onSelect(item) }.padding(vertical = BlSpace.xs),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    BlIcon(item.icon, size = 22.dp, tint = if (sel) c.activeTab else c.onSurfaceSecondary, filled = sel)
                    BlText(item.label, BlTheme.type.labelSm.copy(fontWeight = if (sel) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium),
                        color = if (sel) c.activeTab else c.onSurfaceSecondary, maxLines = 1)
                }
            }
        }
    }
}

/**
 * Standard screen frame: edge-to-edge background, status-bar inset, sticky top bar, scrolling body,
 * optional sticky bottom action bar above the keyboard, and a snackbar host.
 */
@Composable
fun BlScreen(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    snackbar: SnackbarHostState? = null,
    bottomBar: (@Composable RowScope.() -> Unit)? = null,
    scrollable: Boolean = true,
    /** Content that arranges itself in panes or rows of cards may use more of a tablet. */
    wide: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = BlSpace.page, vertical = BlSpace.lg),
    /** The records are still being read: the shape of the page ([outline]) instead of zeros and empty lists. */
    loading: Boolean = false,
    outline: BlOutline = BlOutline.PAGE,
    mayBeGone: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    // How far the page was scrolled is kept while it loads, also after Android closed the app.
    val c = BlTheme.colors; val scroll = rememberScrollState()
    Box(modifier.fillMaxSize().blPageEdge().background(c.background)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
            BlTopBar(title, subtitle = subtitle, onBack = onBack, actions = actions, loading = loading)
            if (loading) BlSkeletonBody(outline, Modifier.weight(1f).fillMaxWidth(), Modifier.widthIn(max = if (wide) BlWindow.WIDE else BlWindow.READING).padding(contentPadding), mayBeGone)
            else Box(Modifier.weight(1f).fillMaxWidth().then(if (scrollable) Modifier.verticalScroll(scroll) else Modifier), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = if (wide) BlWindow.WIDE else BlWindow.READING).fillMaxWidth().then(if (scrollable) Modifier else Modifier.fillMaxHeight()).padding(contentPadding),
                    verticalArrangement = Arrangement.spacedBy(BlSpace.lg),
                    content = content,
                )
            }
            if (bottomBar != null) BlBottomActionBar(Modifier.windowInsetsPadding(WindowInsets.navigationBars), content = bottomBar)
        }
        if (snackbar != null) BlSpeaks(snackbar)
        if (snackbar != null) SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 88.dp))
    }
}

/** Same frame with a LazyColumn body for long lists (stable keys are the caller's responsibility). */
@Composable
fun BlListScreen(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    snackbar: SnackbarHostState? = null,
    bottomBar: (@Composable RowScope.() -> Unit)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    state: LazyListState = rememberLazyListState(),
    /** The records are still being read: the shape of the page ([outline]) instead of an empty list. */
    loading: Boolean = false,
    outline: BlOutline = BlOutline.LIST,
    mayBeGone: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    val c = BlTheme.colors
    Box(modifier.fillMaxSize().blPageEdge().background(c.background)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
            BlTopBar(title, subtitle = subtitle, onBack = onBack, actions = actions, loading = loading)
            val side = BlWindow.margin
            // On a phone on its side the part above the list scrolls away with it; otherwise nothing would be left for the list. What is typed in it stays when the phone is turned.
            val low = BlWindow.low; val above by rememberUpdatedState(header); val top = remember { movableContentWithReceiverOf<ColumnScope> { above?.invoke(this) } }
            if (loading) BlSkeletonBody(outline, Modifier.weight(1f).fillMaxWidth(), Modifier.padding(start = BlSpace.page + side, end = BlSpace.page + side, top = BlSpace.md), mayBeGone)
            if (header != null && !low && !loading) Column(Modifier.fillMaxWidth().padding(top = BlSpace.md, start = side, end = side), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) { top() }
            if (!loading) LazyColumn(
                Modifier.weight(1f).fillMaxWidth(), state = state,
                contentPadding = PaddingValues(start = BlSpace.page + side, end = BlSpace.page + side, top = BlSpace.md, bottom = BlSpace.xl),
                verticalArrangement = Arrangement.spacedBy(BlSpace.sm),
            ) {
                if (header != null && low) item(key = "above the list") { Column(Modifier.fillMaxWidth().toTheEdges(BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) { top() } }
                content()
            }
            if (bottomBar != null) BlBottomActionBar(Modifier.windowInsetsPadding(WindowInsets.navigationBars), content = bottomBar)
        }
        if (snackbar != null) BlSpeaks(snackbar)
        if (snackbar != null) SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 88.dp))
    }
}

/** Over the margins of the list, because what stands above lists has margins of its own. */
private fun Modifier.toTheEdges(margin: androidx.compose.ui.unit.Dp) = layout { m, c -> val x = margin.roundToPx(); val p = m.measure(c.offset(horizontal = 2 * x)); layout((p.width - 2 * x).coerceAtLeast(0), p.height) { p.place(-x, 0) } }

/** Spacer helper to keep content clear of the floating bottom nav. */
@Composable fun BlNavSpacer() = Spacer(Modifier.height(8.dp))
