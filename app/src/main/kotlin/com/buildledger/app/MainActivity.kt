package com.buildledger.app

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.platform.LocalConfiguration
import com.buildledger.core.designsystem.SameTextSize
import com.buildledger.feature.onboarding.StartPage
import com.buildledger.feature.settings.restartApp
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.backup.RestoreJournal
import com.buildledger.app.lock.AppLockShield
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.compose.rememberNavController
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.buildledger.app.lock.LockScreen
import com.buildledger.core.designsystem.BuildLedgerTheme
import com.buildledger.core.designsystem.LocalAppLocked
import com.buildledger.core.model.ThemePreference
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    private val vm: MainViewModel by viewModels()
    private val shield = AppLockShield(this)
    private val debugRoute = androidx.compose.runtime.mutableStateOf<Any?>(null)

    /** Pickers, camera and other result launchers go through here: returning from them shouldn't relock the app. */
    @Deprecated("Overridden only to note result launches; use the Activity Result APIs")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        vm.onExternalActivity()
        super.startActivityForResult(intent, requestCode, options)
    }

    // The process foreground/background observer and the screen-off receiver live in MainViewModel (registered once, so a
    // configuration change doesn't relock). Results are delivered before onResume: from here a result launch no longer
    // excuses a relock.
    override fun onResume() {
        super.onResume()
        if (RestoreJournal.blocked) return
        vm.onActivityResumed()
        // The process observer has decided about relocking before this point (it runs right after onStart).
        if (!vm.contentHidden) shield.show()
    }

    /** With app lock on, nothing stays drawn while the app is off screen, so coming back can't flash the last screen. */
    override fun onStop() {
        if (!RestoreJournal.blocked && vm.preferences.value?.appLockEnabled != false) shield.hide()
        super.onStop()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        DebugRoutes.fromIntent(intent)?.let { debugRoute.value = it }
    }

    /** English whatever the phone is set to: texts, digits, Android's date picker and the direction of lines. Everything else (size, theme, font) stays the phone's. */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(newBase)
        applyOverrideConfiguration(android.content.res.Configuration().apply { setLocales(android.os.LocaleList(com.buildledger.core.model.AppLocale.SCREEN)) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        // Secure from the first frame of every window; allowed again only once the settings say app lock is off.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        if (RestoreJournal.blocked) { setContent { BuildLedgerTheme(darkTheme = isSystemInDarkTheme()) { RestoreBlockedScreen { restartApp(this) } } }; return }
        debugRoute.value = DebugRoutes.fromIntent(intent)
        // Android shows the icon until the settings are read. Then the app's own start page takes over in the same place ([StartPage]); taking Android's picture away at once
        // keeps the icon still. With the lock on nothing of the app is drawn before it opens, and the very first start has page 001: there Android's picture stays until then.
        splash.setKeepOnScreenCondition { vm.preferences.value.let { it == null || vm.records.value == null && !it.startsOpen() } }
        splash.setOnExitAnimationListener { it.remove(); bars() }
        bars()
        // Back in the page one had left, after Android closed the app in the background: no figures of Home to wait for.
        val again = savedInstanceState != null
        setContent {
            val prefs by vm.preferences.collectAsStateWithLifecycle()
            val locked by vm.locked.collectAsStateWithLifecycle()
            val records by vm.records.collectAsStateWithLifecycle()
            val p = prefs ?: return@setContent; val readable = records; val showLock = p.appLockEnabled && locked
            if (readable == null && !p.startsOpen()) return@setContent
            var starting by remember { mutableStateOf(readable == null) }
            val dark = when (p.theme) { ThemePreference.DARK -> true; ThemePreference.LIGHT -> false; ThemePreference.SYSTEM -> isSystemInDarkTheme() }
            // Also after turning, folding or dividing the screen: Android's helper then sets the bars again, always as it was told the very first time, and that was for the black start page.
            LaunchedEffect(dark || starting, LocalConfiguration.current) { bars(dark || starting) }
            val focus = LocalFocusManager.current
            val keyboard = LocalSoftwareKeyboardController.current
            LaunchedEffect(showLock) {
                // Nothing underneath keeps focus or the keyboard while locked.
                if (showLock) { focus.clearFocus(force = true); keyboard?.hide(); shield.hide() }
                else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) shield.show()
            }
            Box(Modifier.fillMaxSize()) {
                if (readable == true) Opened(p, dark, showLock)
                else if (readable == false) {
                    // Nothing of the records is on this page, so it may be photographed to ask somebody for help.
                    LaunchedEffect(Unit) { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE); shield.show() }
                    BuildLedgerTheme(darkTheme = dark, textScale = p.textScale / 100f) { com.buildledger.feature.settings.RecordsUnreadable(onRetry = { restartApp(this@MainActivity) }) }
                }
                if (starting) StartPage(ready = readable == false || readable == true && (again || figuresThere()), still = p.reduceMotion) { starting = false }
            }
        }
        if (vm.contentHidden) shield.hide()
    }

    /** The way most starts go: nothing to unlock, no introduction, and no page asked for by a test. */
    private fun com.buildledger.core.data.prefs.AppPreferences.startsOpen() = !appLockEnabled && onboardingComplete && debugRoute.value == null

    /** Home says when its figures are drawn; the start page waits for that, but not longer than a moment. A very large ledger shows the shape of the page first. */
    @Composable
    private fun figuresThere(): Boolean {
        var there by remember { mutableStateOf(false) }
        DisposableEffect(Unit) { val drawn = { there = true }; fullyDrawnReporter.addOnReportDrawnListener(drawn); onDispose { fullyDrawnReporter.removeOnReportDrawnListener(drawn) } }
        LaunchedEffect(Unit) { val since = withFrameMillis { it }; while (withFrameMillis { it } - since < FIGURES_MS) { }; there = true }
        return there
    }

    private var darkBars = true
    /** The page goes up to the edges of the screen; the clock and the battery are light on dark pages. */
    private fun bars(dark: Boolean = darkBars) {
        darkBars = dark
        val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    /** The app with its records open. */
    @Composable
    private fun Opened(p: com.buildledger.core.data.prefs.AppPreferences, dark: Boolean, showLock: Boolean) {
            // With app lock on, screenshots, screen recording and the recents preview show nothing (dialogs and sheets
            // inherit the flag). Off by default, so verification screenshots of an unlocked build still work.
            LaunchedEffect(p.appLockEnabled) {
                if (p.appLockEnabled) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            // The navigation state lives above the lock gate: locking shows a window over the app, so the back stack and
            // pending picker/camera results survive a relock.
            val nav = rememberNavController()
            // After a cold start nothing of the app is even loaded before the first unlock.
            var opened by remember { mutableStateOf(false) }
            if (!showLock) SideEffect { opened = true }
            BuildLedgerTheme(darkTheme = dark, dotMatrix = p.dotMatrixNumbers, highContrast = p.highContrast, textScale = p.textScale / 100f, reduceMotion = p.reduceMotion) {
                // While the content is hidden the plain window shows: it has the theme's background, never a flash of white.
                val background = BlTheme.colors.background.toArgb()
                LaunchedEffect(background) { window.setBackgroundDrawable(ColorDrawable(background)) }
                // Dialogs, sheets, pickers and navigation dialogs hide their windows while locked (LocalAppLocked).
                CompositionLocalProvider(LocalAppLocked provides showLock) {
                    // Hardware keys can't drive the hidden screens.
                    Box(Modifier.fillMaxSize().onPreviewKeyEvent { showLock }) {
                        Box(if (showLock) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) {
                            if (opened || !showLock) com.buildledger.core.ui.VoiceHost(p.voiceEntry) { AppNavHost(startOnboarding = !p.onboardingComplete, simple = p.simpleMode, debugRoute = debugRoute.value, nav = nav)
                                LaunchedEffect(Unit) { if (vm.showRestoreCheck) { vm.showRestoreCheck = false; nav.navigate(com.buildledger.core.navigation.S292RestoreCheck) } } }
                        }
                    }
                    // The lock is its own full-screen window, created when locking: it sits above every window already open
                    // (dialogs, bottom sheets, menus) and takes input focus from them.
                    if (showLock) {
                        Dialog(
                            onDismissRequest = {},
                            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false,
                                usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
                        ) {
                            val lockView = LocalView.current
                            DisposableEffect(lockView) { shield.setLockWindow(lockView.rootView); onDispose { } }
                            SameTextSize { LockScreen(activity = this@MainActivity, biometric = p.biometricEnabled, digits = p.pinLength, onUnlock = vm::unlock, verifyPin = vm::verifyPin) }
                        }
                    }
                }
            }
    }

    private companion object { const val FIGURES_MS = 1_500L }
}
