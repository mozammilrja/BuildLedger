package com.buildledger.app

import androidx.compose.runtime.Composable
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlScreen

/** Shown instead of the app when a failed restore couldn't be undone yet, so nothing is entered into incomplete data. */
@Composable
fun RestoreBlockedScreen(onRetry: () -> Unit) = BlScreen("BuildLedger") {
    BlEmptyState("error", "Finishing a restore", "Your data is safe, but the phone couldn't put it back in place yet. Free some storage and try again. " +
        "Don't clear the app's data or uninstall it.", primaryAction = "Try again", primaryIcon = "refresh", onPrimary = onRetry)
}
