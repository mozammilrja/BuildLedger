package com.buildledger.core.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.window.DialogWindowProvider
import com.buildledger.core.designsystem.BlMotion
import com.buildledger.core.designsystem.LocalReduceMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * How a window moves that the app draws itself over a page. It comes into place, follows the finger down (a sheet), gives way a little to the back gesture, and goes when it
 * is let go low or fast enough; otherwise it returns.
 */
class WindowMotion internal constructor(private val scope: CoroutineScope, private val still: Boolean, private val gone: () -> Unit) : NestedScrollConnection {
    /** 0: in place, 1: away. */
    var away by mutableFloatStateOf(if (still) 0f else 1f); private set
    internal var height = 1; internal var pressed = false; private var leaving = false; private var job: Job? = null

    internal fun to(target: Float, after: () -> Unit = {}) { job?.cancel(); job = scope.launch { if (!still) animate(away, target, animationSpec = tween(BlMotion.ENTER_MS, easing = BlMotion.PAGE)) { v, _ -> away = v } else away = target; after() } }
    /** Goes away, then [gone] is told. A second tap changes nothing. */
    fun close() { if (!leaving) { leaving = true; to(1f, gone) } }
    internal fun giveWay(progress: Float) { if (!leaving && !still) { job?.cancel(); away = GIVE * progress } }

    private fun pull(dy: Float): Offset { job?.cancel(); val next = (away + dy / height).coerceIn(0f, 1f); val used = (next - away) * height; away = next; return Offset(0f, used) }
    // Up again before anything in the window scrolls; down only once its content is at the top.
    override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (pressed && !leaving && available.y < 0 && away > 0f) pull(available.y) else Offset.Zero
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (pressed && !leaving && available.y > 0) pull(available.y) else Offset.Zero
    override suspend fun onPreFling(available: Velocity): Velocity { if (away == 0f || leaving) return Velocity.Zero; if (away > FAR || available.y > FAST) close() else to(0f); return available }

    private companion object { const val FAR = 0.3f; const val FAST = 1_200f; const val GIVE = 0.18f }
}

/** For the content of a navigation dialog: Android's own window animation is off, because the window moves by this one. */
@Composable
fun rememberWindowMotion(onDismiss: () -> Unit): WindowMotion {
    val scope = rememberCoroutineScope(); val still = LocalReduceMotion.current; val dismiss by rememberUpdatedState(onDismiss); val m = remember { WindowMotion(scope, still) { dismiss() } }
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window; SideEffect { window?.setWindowAnimations(0) }
    LaunchedEffect(m) { m.to(0f) }
    PredictiveBackHandler { gesture -> try { gesture.collect { m.giveWay(it.progress) }; m.close() } catch (e: CancellationException) { m.to(0f); throw e } }
    return m
}

/** A sheet at the lower edge: moves down as far as it is [WindowMotion.away], and can be pulled. */
fun Modifier.sheetMotion(m: WindowMotion): Modifier = onSizeChanged { m.height = it.height.coerceAtLeast(1) }.graphicsLayer { translationY = m.away * size.height }
    .pointerInput(m) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); m.pressed = e.changes.any { it.pressed } } } }.nestedScroll(m)

/** A card in the middle: fades, and gets a little smaller. */
fun Modifier.cardMotion(m: WindowMotion): Modifier = graphicsLayer { alpha = 1f - m.away; val s = 1f - 0.12f * m.away; scaleX = s; scaleY = s }

/** The dark area behind it. */
fun Modifier.scrimMotion(m: WindowMotion): Modifier = graphicsLayer { alpha = 1f - m.away }
