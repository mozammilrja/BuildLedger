package com.buildledger.feature.settings

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.designsystem.component.BlTabPage
import com.buildledger.core.navigation.S246MoreSettingsHub
import com.buildledger.core.navigation.S247GlobalOfflineSearch
import com.buildledger.core.navigation.S248SearchResults
import com.buildledger.core.navigation.S249RemindersAlerts
import com.buildledger.core.navigation.S250AddSiteReminder
import com.buildledger.core.navigation.S251NotificationPreferences
import com.buildledger.core.navigation.S252AppSettings
import com.buildledger.core.navigation.S253ThemeAppearance
import com.buildledger.core.navigation.S254LocalBackupRestore
import com.buildledger.core.navigation.S255AppLockBiometrics
import com.buildledger.core.navigation.S256CurrencyNumberFormat
import com.buildledger.core.navigation.S257OnDeviceStorage
import com.buildledger.core.navigation.S258AboutBuildledger
import com.buildledger.core.navigation.S259ResetLocalDataDialog
import com.buildledger.core.navigation.S260SearchNoResults
import com.buildledger.core.navigation.S261RecoverySetup
import com.buildledger.core.navigation.S262AutomaticBackup
import com.buildledger.core.navigation.S263CloudBackup
import com.buildledger.core.navigation.S264CloudBackups
import com.buildledger.core.navigation.S265Sync
import com.buildledger.core.navigation.S266SyncQuestions
import com.buildledger.core.navigation.S267SyncDecision

/** More, search, reminders, security, backup and settings (246–260). */
fun NavGraphBuilder.settingsGraph(nav: NavController) {
    composable<S246MoreSettingsHub> { BlTabPage { MoreHubScreen(nav) } }
    composable<S247GlobalOfflineSearch> { SearchScreen(nav) }
    composable<S248SearchResults> { SearchResultsScreen(nav) }
    composable<S249RemindersAlerts> { RemindersScreen(nav) }
    composable<S250AddSiteReminder> { AddReminderScreen(nav, it.toRoute<S250AddSiteReminder>().reminderId) }
    composable<S251NotificationPreferences> { NotificationPrefsScreen(nav) }
    composable<S252AppSettings> { AppSettingsScreen(nav) }
    composable<S253ThemeAppearance> { ThemeScreen(nav) }
    composable<S254LocalBackupRestore> { LocalBackupRestore(nav) }
    composable<S255AppLockBiometrics> { AppLockScreen(nav) }
    composable<S256CurrencyNumberFormat> { NumberFormatScreen(nav) }
    composable<S257OnDeviceStorage> { StorageScreen(nav) }
    composable<S258AboutBuildledger> { AboutScreen(nav) }
    composable<S259ResetLocalDataDialog> { ResetDataScreen(nav) }
    composable<S260SearchNoResults> { SearchNoResultsScreen(nav) }
    composable<S261RecoverySetup> { RecoverySetupScreen(nav) }
    composable<S262AutomaticBackup> { AutomaticBackupScreen(nav) }
    composable<S263CloudBackup> { CloudBackupScreen(nav) }
    composable<S264CloudBackups> { CloudBackupsScreen(nav) }
    composable<com.buildledger.core.navigation.S268EaseOfUse> { EaseOfUseScreen(nav) }
    composable<com.buildledger.core.navigation.S292RestoreCheck> { RestoreCheckScreen(nav) }
    composable<S265Sync> { SyncScreen(nav) }
    composable<S266SyncQuestions> { SyncQuestionsScreen(nav) }
    composable<S267SyncDecision> { SyncDecisionScreen(nav, it.toRoute<S267SyncDecision>().conflictId) }
}
