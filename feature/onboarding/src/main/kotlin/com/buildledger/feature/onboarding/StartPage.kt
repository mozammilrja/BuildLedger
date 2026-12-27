package com.buildledger.feature.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.BuildLedgerTheme
import com.buildledger.core.designsystem.LocalReduceMotion
import com.buildledger.core.designsystem.component.BlBricks
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlWindow

/**
 * 001: what is seen while the app starts. Android shows the icon on the same black at once; this page takes over with the icon in the same place, the name comes up below it, and the last
 * brick, the red one, glows until the records are open. Then the page fades and [onGone] is called. It stays at least [LEAST_MS], otherwise it would only flicker on a fast phone.
 * Always black, because the light or dark design isn't known before the settings are read.
 */
@Composable
fun StartPage(ready: Boolean, still: Boolean, leastMs: Long = LEAST_MS, onGone: () -> Unit) = BuildLedgerTheme(darkTheme = true, reduceMotion = still) {
    val c = BlTheme.colors; val out = remember { Animatable(1f) }; val name = remember { Animatable(0f) }; var began by remember { mutableLongStateOf(-1L) }; val gone by rememberUpdatedState(onGone)
    LaunchedEffect(Unit) { began = withFrameMillis { it }; if (still) name.snapTo(1f) else name.animateTo(1f, tween(NAME_MS, easing = FastOutSlowInEasing)) }
    // Frames are counted, not time, so that a test doesn't have to wait.
    LaunchedEffect(ready) { if (!ready) return@LaunchedEffect; while (began < 0 || withFrameMillis { it } - began < leastMs) if (began < 0) withFrameMillis { }; if (still) out.snapTo(0f) else out.animateTo(0f, tween(FADE_MS)); gone() }
    val glow = if (still) null else rememberInfiniteTransition(label = "start").animateFloat(1f, 0.25f, infiniteRepeatable(tween(GLOW_MS), RepeatMode.Reverse), label = "last brick")
    val said = stringResource(R.string.start_said)
    // Nothing behind it can be touched by mistake.
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = out.value }.background(c.background).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }.clearAndSetSemantics { contentDescription = said }) {
        BlBricks(ICON, Modifier.align(Alignment.Center)) { glow?.value ?: 1f }
        Column(Modifier.align(Alignment.Center).offset(y = BELOW).graphicsLayer { alpha = name.value; translationY = (1 - name.value) * 10.dp.toPx() }, horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) { BlText("BuildLedger", BlTheme.type.displayLg, maxLines = 1); Box(Modifier.size(9.dp).clip(CircleShape).background(c.primary)) }
            BlText("Every work. Every rupee.", BlTheme.type.bodyMd, color = c.onSurfaceSecondary, maxLines = 1)
        }
        if (!BlWindow.low) Column(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(BlSpace.xl).graphicsLayer { alpha = name.value }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            Row(Modifier.clip(RoundedCornerShape(50)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BlIcon("lock", size = 14.dp, tint = c.onSurfaceSecondary); BlText("100% Offline · On-Device Storage", BlTheme.type.labelMd, color = c.onSurfaceSecondary) }
            val context = LocalContext.current; val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty().substringBefore('-') }
            BlText("v$version · Android ${android.os.Build.VERSION.RELEASE}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
        }
    }
}

/** The size in which Android draws the icon of an app that is starting, and where the name begins: a little below the bricks. */
private val ICON = 288.dp; private val BELOW = 114.dp
private const val LEAST_MS = 500L; private const val NAME_MS = 340; private const val FADE_MS = 240; private const val GLOW_MS = 620
