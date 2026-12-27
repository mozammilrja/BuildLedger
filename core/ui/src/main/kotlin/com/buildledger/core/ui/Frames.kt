package com.buildledger.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlWindow
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlScrim
import com.buildledger.core.designsystem.component.blConsumeTaps
import com.buildledger.core.designsystem.component.BlIcon

/**
 * Bottom sheet drawn by a navigation `dialog<>` destination (008, 009, 054, 085, 103): it comes up from below, follows the finger down, and closes when it is let go low or fast
 * enough, with a tap outside or the back gesture ([WindowMotion]). Scrolls when the content is taller than the screen. [content] gets a way to close it the same way.
 */
@Composable
fun BlSheetFrame(onDismiss: () -> Unit, handle: Boolean = true, maxHeight: Dp = 640.dp, spacing: Dp = BlSpace.md, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val c = BlTheme.colors; val m = rememberWindowMotion(onDismiss)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().scrimMotion(m)) { BlScrim(m::close) }
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = BlWindow.READING).fillMaxWidth().heightIn(max = maxHeight).sheetMotion(m)
                .clip(RoundedCornerShape(topStart = BlRadius.xl, topEnd = BlRadius.xl))
                .background(c.surfaceElevated).blConsumeTaps()
                .windowInsetsPadding(WindowInsets.navigationBars).imePadding()
                .verticalScroll(rememberScrollState()).padding(BlSpace.page),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            if (handle) Box(Modifier.align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(c.border))
            content(m::close)
        }
    }
}

/** Centred card dialog drawn by a navigation `dialog<>` destination (055, 068, 086, 104): tinted icon circle and content. Comes and goes softly, and gives way to the back gesture. */
@Composable
fun BlDialogFrame(onDismiss: () -> Unit, icon: String? = null, iconTint: Color = BlTheme.colors.primary, content: @Composable ColumnScope.() -> Unit) {
    val c = BlTheme.colors; val m = rememberWindowMotion(onDismiss)
    Box(
        Modifier.fillMaxSize(), contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().scrimMotion(m)) { BlScrim(m::close) }
        BlCard(Modifier.cardMotion(m).imePadding().padding(horizontal = BlSpace.page).widthIn(max = BlWindow.DIALOG).fillMaxWidth().blConsumeTaps().verticalScroll(rememberScrollState()), background = c.surface, radius = BlRadius.lg, padding = PaddingValues(BlSpace.xl)) {
            if (icon != null) Box(Modifier.size(48.dp).clip(CircleShape).background(iconTint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                BlIcon(icon, size = 24.dp, tint = iconTint)
            }
            content()
        }
    }
}
