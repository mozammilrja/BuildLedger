package com.buildledger.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.dialog
import com.buildledger.core.designsystem.HideWindowWhileLocked
import com.buildledger.core.designsystem.SameTextSize

/** A navigation dialog destination that is never visible above the app lock. Use instead of `dialog<>` (LockCoverageTest). */
inline fun <reified T : Any> NavGraphBuilder.lockAwareDialog(noinline content: @Composable (NavBackStackEntry) -> Unit) =
    dialog<T>(dialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { entry ->
        HideWindowWhileLocked()
        SameTextSize { content(entry) }
    }
