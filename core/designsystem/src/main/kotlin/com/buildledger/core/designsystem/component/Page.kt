package com.buildledger.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.buildledger.core.designsystem.BlTheme

/** The menu with the tabs, drawn by the page it belongs to: when the page moves, with the finger or by itself, its menu moves with it and never jumps in afterwards. [side] shows only in wide windows, [bottom] only in the others. */
class BlPageMenu(val side: @Composable () -> Unit, val bottom: @Composable () -> Unit)

/** Set around all pages; it knows itself which page has a menu. */
val LocalPageMenu = staticCompositionLocalOf<BlPageMenu?> { null }

/** A page of one of the tabs, with the menu. Other pages have none, and stand on [BlScreen] or [BlListScreen] alone. */
@Composable
fun BlTabPage(content: @Composable BoxScope.() -> Unit) {
    val menu = LocalPageMenu.current
    // Always the same tree, whatever the shape of the window: turning the phone must not throw away what is open or typed.
    Row(Modifier.fillMaxSize().blPageEdge().background(BlTheme.colors.background)) {
        menu?.side?.invoke()
        Column(Modifier.weight(1f)) {
            Box(Modifier.weight(1f).fillMaxWidth()) { CompositionLocalProvider(LocalPageMenu provides null) { content() } }
            menu?.bottom?.invoke()
        }
    }
}

/** A fine line just outside both sides of a page. It is only seen while the page moves over another one, and tells the two apart where both are black. */
@Composable
internal fun Modifier.blPageEdge(): Modifier { val line = BlTheme.colors.border
    return drawBehind { val w = 1.dp.toPx(); drawRect(line, Offset(-w, 0f), Size(w, size.height)); drawRect(line, Offset(size.width, 0f), Size(w, size.height)) } }
