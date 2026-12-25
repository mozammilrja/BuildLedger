package com.buildledger.core.designsystem

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/**
 * Call inside the content of every window that isn't the activity's own (dialog, sheet, navigation dialog): the whole window
 * is hidden while the app is locked, so it can't be seen, touched or focused above the lock. Its content stays composed, so
 * typed text is still there after unlocking. The activity hides open windows itself the moment the app leaves the screen;
 * this covers windows created while it is locked.
 */
@Composable
fun HideWindowWhileLocked() {
    val locked = LocalAppLocked.current
    val view = LocalView.current
    DisposableEffect(locked, view) {
        view.rootView.visibility = if (locked) View.INVISIBLE else View.VISIBLE
        onDispose { }
    }
}
