package com.buildledger.core.designsystem.component

import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import com.buildledger.core.designsystem.HideWindowWhileLocked
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.LocalAppLocked
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.SameTextSize

/** Empty state (screens 007, 069, 105, 152, 175, 195, 205, 220, 245, 260): icon tile, title, body, actions. */
@Composable
fun BlEmptyState(
    icon: String,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    primaryAction: String? = null,
    primaryIcon: String = "add",
    onPrimary: (() -> Unit)? = null,
    secondaryAction: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val c = BlTheme.colors
    Column(modifier.fillMaxWidth().padding(vertical = BlSpace.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(BlRadius.lg)).background(c.surface), contentAlignment = Alignment.Center) {
            BlIcon(icon, size = 32.dp, tint = c.onSurfaceSecondary)
        }
        BlText(title, BlTheme.type.headlineSm, textAlign = TextAlign.Center)
        BlText(body, BlTheme.type.bodyMd, color = c.onSurfaceSecondary, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = BlSpace.lg))
        if (primaryAction != null && onPrimary != null) BlButton(primaryAction, Modifier.fillMaxWidth(), icon = primaryIcon, onClick = onPrimary)
        if (secondaryAction != null && onSecondary != null) BlButton(secondaryAction, Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, onClick = onSecondary)
    }
}

/** Inline loading state (on-device OCR, report generation). */
@Composable
fun BlLoading(message: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(BlSpace.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
        CircularProgressIndicator(color = BlTheme.colors.primary, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
        BlText(message, BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary, textAlign = TextAlign.Center)
    }
}

/** Large result state (payment success 090, import success 228, import error 230). */
@Composable
fun BlResultState(icon: String, title: String, body: String, modifier: Modifier = Modifier, tone: BadgeTone = BadgeTone.SUCCESS) {
    val c = BlTheme.colors
    val accent = when (tone) { BadgeTone.SUCCESS -> c.success; BadgeTone.WARNING -> c.warning; BadgeTone.ERROR, BadgeTone.PRIMARY -> c.primary; BadgeTone.NEUTRAL -> c.onSurface }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
        Box(Modifier.size(88.dp).clip(CircleShape).background(accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            BlIcon(icon, size = 44.dp, tint = accent, filled = true)
        }
        BlText(title, BlTheme.type.headlineMd, textAlign = TextAlign.Center)
        BlText(body, BlTheme.type.bodyMd, color = c.onSurfaceSecondary, textAlign = TextAlign.Center)
    }
}

/**
 * Confirmation dialog for destructive or important actions (086, 055, 104, 194, 219, 259):
 * tinted icon circle, title, body, Cancel + confirm pills.
 */
@Composable
fun BlConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    icon: String = "delete",
    destructive: Boolean = true,
    confirmEnabled: Boolean = true,
    extraContent: (@Composable () -> Unit)? = null,
) {
    // Never opened while locked; one that is already open is hidden, keeping what was typed in it.
    var opened by remember { mutableStateOf(false) }
    if (LocalAppLocked.current && !opened) return
    SideEffect { opened = true }
    val c = BlTheme.colors
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) { SameTextSize {
        HideWindowWhileLocked()
        BlCard(Modifier.widthIn(max = BlWindow.DIALOG).fillMaxWidth().padding(horizontal = BlSpace.page).verticalScroll(rememberScrollState()), background = c.surface, radius = BlRadius.lg,
            padding = androidx.compose.foundation.layout.PaddingValues(BlSpace.xl)) {
            Box(Modifier.size(48.dp).clip(CircleShape).background((if (destructive) c.primary else c.onSurface).copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                BlIcon(icon, size = 24.dp, tint = if (destructive) c.primary else c.onSurface)
            }
            BlText(title, BlTheme.type.headlineSm)
            BlText(body, BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
            extraContent?.invoke()
            BlWindowMessage()
            Spacer(Modifier.height(BlSpace.xs))
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, onClick = onDismiss)
                BlButton(confirmText, Modifier.weight(1f), style = if (destructive) BlButtonStyle.DANGER else BlButtonStyle.PRIMARY, enabled = confirmEnabled, onClick = onConfirm)
            }
        }
    } }
}

/** Inline offline/info note ("Stored only on this device"). */
@Composable
fun BlInfoNote(text: String, modifier: Modifier = Modifier, icon: String = "lock") {
    val c = BlTheme.colors
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(BlRadius.default)).background(c.surface).padding(BlSpace.md), verticalAlignment = Alignment.CenterVertically) {
        BlIcon(icon, size = 16.dp, tint = c.onSurfaceSecondary)
        Spacer(Modifier.size(BlSpace.sm))
        BlText(text, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
}
