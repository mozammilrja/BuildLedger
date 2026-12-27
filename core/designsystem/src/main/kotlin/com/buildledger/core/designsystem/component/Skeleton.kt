package com.buildledger.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.buildledger.core.designsystem.BlMotion
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.LocalReduceMotion
import com.buildledger.core.designsystem.R
import kotlinx.coroutines.delay

/** What a page will look like: rows of a list, an amount with lines below it, a sheet of paper (reports, PDF), or a photo. */
enum class BlOutline { LIST, PAGE, PAPER, PICTURE }

/**
 * The shape of a page for the moment until its records are read: grey bars where names, amounts and cards will stand, with a soft light passing over them. Nothing jumps, and no figure is
 * shown that isn't known yet. A page that is there in a blink shows nothing of it, because it only comes up slowly ([atOnce]: not at the start of the app, where one waits anyway).
 * [says]: for a report that takes a little longer, what is being done. For work that takes its time (a backup, a restore) there is [BlLoading].
 */
@Composable
fun BlSkeleton(outline: BlOutline, modifier: Modifier = Modifier, atOnce: Boolean = false, says: String? = null) = Shining(modifier.fillMaxWidth(), atOnce, says) {
    when (outline) {
        BlOutline.LIST -> Rows(7)
        BlOutline.PAGE -> { AmountOutline(); BlCard(Modifier.fillMaxWidth()) { for (part in listOf(0.34f, 0.46f, 0.28f, 0.4f)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Bar(Modifier.fillMaxWidth(part), 12.dp); Bar(Modifier.width(72.dp), 12.dp) } }; Rows(3) }
        BlOutline.PAPER -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(BlRadius.default)).background(BlTheme.colors.surface).padding(BlSpace.xl), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            Bar(Modifier.fillMaxWidth(0.55f), 20.dp); Bar(Modifier.fillMaxWidth(0.35f), 11.dp); BlDivider()
            repeat(9) { i -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.md)) { Bar(Modifier.weight(if (i % 3 == 1) 2.2f else 1.8f), 11.dp); Bar(Modifier.weight(1f), 11.dp); Bar(Modifier.weight(1f), 11.dp) } }
        }
        BlOutline.PICTURE -> { Bar(Modifier.fillMaxWidth().aspectRatio(4f / 3), null, RoundedCornerShape(BlRadius.default)); Bar(Modifier.fillMaxWidth(0.6f), 14.dp); Bar(Modifier.fillMaxWidth(0.4f), 11.dp) }
    }
    if (says != null) BlText(says, BlTheme.type.bodySm, Modifier.fillMaxWidth(), color = BlTheme.colors.onSurfaceSecondary, textAlign = TextAlign.Center)
}

/**
 * The same in the frame of a page: cut off at its lower edge like the list that is coming, and not to be scrolled.
 * [mayBeGone]: the page of one building, room or work, which somebody can have removed. Then nothing comes, and after some seconds the page says so.
 */
@Composable
fun BlSkeletonBody(outline: BlOutline, modifier: Modifier, inner: Modifier, mayBeGone: Boolean = false) {
    var gone by remember { mutableStateOf(false) }; if (mayBeGone) LaunchedEffect(Unit) { delay(GONE_MS); gone = true }
    Box(modifier.verticalScroll(rememberScrollState(), enabled = false), contentAlignment = Alignment.TopCenter) { if (gone) BlEmptyState("search_off", stringResource(R.string.gone), stringResource(R.string.gone_body)) else BlSkeleton(outline, inner) }
}

/** 006 before the figures are there: the project above, the total, the eight actions, today, and the work. */
@Composable
fun BlSkeletonHome() = Shining(Modifier.fillMaxSize().background(BlTheme.colors.background).windowInsetsPadding(WindowInsets.statusBars), atOnce = true, gap = 0.dp) {
    Row(Modifier.fillMaxWidth().padding(horizontal = BlSpace.page, vertical = BlSpace.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.md)) {
        Bar(Modifier.size(40.dp), null, RoundedCornerShape(BlRadius.sm)); Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) { Bar(Modifier.width(140.dp), 14.dp); Bar(Modifier.width(180.dp), 11.dp) }; Bar(Modifier.size(44.dp), null, CircleShape)
    }
    BlDivider()
    Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState(), enabled = false), contentAlignment = Alignment.TopCenter) { Column(Modifier.widthIn(max = BlWindow.WIDE).fillMaxWidth().padding(horizontal = BlSpace.page, vertical = BlSpace.lg)) { BlTwoPane({
        AmountOutline()
        Bar(Modifier.width(96.dp), 12.dp)
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) { repeat(2) { Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) { repeat(4) { Bar(Modifier.weight(1f), 68.dp, RoundedCornerShape(BlRadius.default)) } } } }
    }, {
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) { repeat(2) { BlCard(Modifier.weight(1f), padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm) { Bar(Modifier.fillMaxWidth(0.8f), 11.dp); Bar(Modifier.fillMaxWidth(0.55f), 20.dp); Bar(Modifier.fillMaxWidth(0.7f), 11.dp) } } }
        Rows(3)
    }) } }
}

/** One line of text that isn't known yet: a name in a small window, or a number under the title of a page whose shape says already that it is loading ([silent]). */
@Composable
fun BlSkeletonLine(modifier: Modifier = Modifier, width: Dp = 160.dp, height: Dp = 16.dp, silent: Boolean = false) = Shining(modifier, atOnce = false, says = if (silent) "" else null) { Bar(Modifier.width(width), height) }

@Composable
private fun AmountOutline() = BlCard(Modifier.fillMaxWidth()) {
    Bar(Modifier.width(120.dp), 11.dp); Bar(Modifier.width(170.dp), 26.dp); Bar(Modifier.fillMaxWidth(), 8.dp, RoundedCornerShape(50)); BlDivider()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.md)) { repeat(3) { Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { Bar(Modifier.fillMaxWidth(0.55f), 11.dp); Bar(Modifier.fillMaxWidth(0.85f), 15.dp) } } }
}

@Composable
private fun Rows(count: Int) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
    repeat(count) { i -> BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.md)) {
        Column(Modifier.weight(1f).padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) { Bar(Modifier.fillMaxWidth(if (i % 2 == 0) 0.62f else 0.5f), 14.dp); Bar(Modifier.fillMaxWidth(if (i % 3 == 0) 0.8f else 0.68f), 11.dp) }
        Bar(Modifier.width(68.dp), 14.dp)
    } } }
}

/** Where the light is on its way across the window, from 0 to 1. Null when nothing shall move. */
private val LocalLight = compositionLocalOf<State<Float>?> { null }
private const val PATIENCE_MS = 120; private const val LIGHT_MS = 1_500; private const val GONE_MS = 6_000L

@Composable
private fun Shining(modifier: Modifier, atOnce: Boolean, says: String? = null, gap: Dp = BlSpace.lg, content: @Composable ColumnScope.() -> Unit) {
    val still = LocalReduceMotion.current; val words = says ?: stringResource(R.string.loading); val seen = remember { Animatable(if (atOnce) 1f else 0f) }
    LaunchedEffect(Unit) { if (!atOnce) { if (still) { delay(PATIENCE_MS.toLong()); seen.snapTo(1f) } else seen.animateTo(1f, tween(BlMotion.ENTER_MS, PATIENCE_MS)) } }
    val light = if (still) null else rememberInfiniteTransition(label = "skeleton").animateFloat(0f, 1f, infiniteRepeatable(tween(LIGHT_MS, easing = LinearEasing)), label = "light")
    CompositionLocalProvider(LocalLight provides light) { Column(modifier.graphicsLayer { alpha = seen.value }.clearAndSetSemantics { if (words.isNotEmpty()) contentDescription = words }, verticalArrangement = Arrangement.spacedBy(gap), content = content) }
}

/** The light is one for the whole page: each bar draws the part of it that is passing just there. */
@Composable
private fun Bar(modifier: Modifier, height: Dp?, shape: Shape = RoundedCornerShape(5.dp)) {
    val c = BlTheme.colors; val light = LocalLight.current; var left by remember { mutableFloatStateOf(0f) }; val across = LocalWindowInfo.current.containerSize.width.toFloat()
    val grey = c.onSurface.copy(alpha = if (c.isDark) 0.11f else 0.09f); val shine = Color.White.copy(alpha = if (c.isDark) 0.09f else 0.6f)
    Box((if (height != null) modifier.height(height) else modifier).onPlaced { left = it.positionInWindow().x }.clip(shape).drawBehind {
        drawRect(grey)
        if (light != null) { val wide = across * 0.45f; val at = light.value * (across + 2 * wide) - wide - left; drawRect(Brush.horizontalGradient(listOf(Color.Transparent, shine, Color.Transparent), startX = at - wide / 2, endX = at + wide / 2)) }
    })
}
