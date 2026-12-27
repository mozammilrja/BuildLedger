package com.buildledger.app.lock

import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.buildledger.app.R
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlWindow
import com.buildledger.core.designsystem.component.blClickable

/** Android 10 refuses to combine the phone's own lock with strong biometrics only, and closes the app for asking; there every kind the phone accepts for its own lock counts. */
internal fun unlockWith(sdk: Int = android.os.Build.VERSION.SDK_INT) = (if (sdk >= 30) BIOMETRIC_STRONG else BIOMETRIC_WEAK) or DEVICE_CREDENTIAL

/**
 * App lock gate. Biometric (strong) or the device screen lock is always available; the optional app PIN
 * is checked with retry limits. Device credential doubles as the recovery path for a forgotten PIN.
 * With a PIN of [digits] digits it opens with the last one. 0: a PIN of an earlier version, whose length nobody wrote down; it needs "Unlock" once.
 */
@Composable
fun LockScreen(activity: FragmentActivity, biometric: Boolean, digits: Int, onUnlock: () -> Unit, verifyPin: (String, (String?) -> Unit) -> Unit) {
    val c = BlTheme.colors
    var pin by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    // The question for the finger comes by itself. That there is no finger to ask for, or that it was put away to type the PIN, is no news then.
    var asked by remember { mutableStateOf(false) }
    val prompt = remember {
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onUnlock()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { if (asked && errorCode !in PUT_AWAY) message = errString.toString() }
        })
    }
    val info = remember {
        BiometricPrompt.PromptInfo.Builder().setTitle("Unlock BuildLedger").setSubtitle("Your ledger stays on this device")
            .setAllowedAuthenticators(unlockWith()).build()
    }
    LaunchedEffect(Unit) { if (biometric) prompt.authenticate(info) }
    // Shown in its own window above the app: back leaves the app instead of navigating the hidden screens.
    BackHandler { activity.moveTaskToBack(true) }
    fun ask() { asked = true; prompt.authenticate(info) }
    // Every try counts, so one PIN is never sent twice.
    fun check() { if (checking) return; checking = true; verifyPin(pin) { err -> checking = false; message = err; if (err != null) pin = "" } }
    val most = if (digits > 0) digits else 8
    fun press(key: String) { when { key == FINGER -> ask(); checking -> {}; key == DELETE -> pin = pin.dropLast(1); most > pin.length -> { pin += key; if (pin.length == digits) check() } } }

    // On a small phone the words need the room more than the picture: what was wrong has to be seen without scrolling.
    val words = @Composable { roomy: Boolean, half: Boolean ->
        if (roomy) BlIcon("lock", size = 40.dp, tint = c.primary)
        if (!half) BlText("BuildLedger is locked", BlTheme.type.headlineMd, textAlign = TextAlign.Center)
        BlText(message ?: "Enter your app PIN or use your fingerprint / screen lock.", BlTheme.type.bodyMd, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = if (message != null) c.primary else c.onSurfaceSecondary, textAlign = TextAlign.Center)
    }
    val keys = @Composable { key: Dp, gap: Dp ->
        val delete = stringResource(R.string.lock_delete); val finger = stringResource(R.string.lock_finger)
        val places = if (digits > 0) digits else maxOf(4, pin.length); val entered = stringResource(R.string.lock_entered, pin.length)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
            Row(Modifier.height(DOTS).clearAndSetSemantics { contentDescription = entered; liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(BlSpace.md), verticalAlignment = Alignment.CenterVertically) {
                repeat(places) { i -> Box(Modifier.size(12.dp).clip(CircleShape).background(if (i < pin.length) c.onSurface else c.border)) }
            }
            KEYS.chunked(3).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.xl)) { row.forEach { k ->
            Box(Modifier.size(key).clip(CircleShape).background(c.surface).blClickable { press(k) }, contentAlignment = Alignment.Center) { when (k) {
                DELETE -> BlIcon("backspace", size = 22.dp, contentDescription = delete)
                FINGER -> BlIcon("fingerprint", size = 24.dp, contentDescription = finger)
                else -> BlText(k, BlTheme.type.displayMdMobile)
            } }
        } } } }
    }
    val buttons = @Composable { roomy: Boolean ->
        if (digits == 0) BlButton("Unlock", Modifier.fillMaxWidth(), enabled = pin.length >= 4) { check() }
        // The key with the finger does the same.
        if (roomy) BlButton("Use device screen lock", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { ask() }
    }
    BoxWithConstraints(
        // This is a window of its own, so no touch gets to what lies under it. Nothing here may take touches away from the keys: up to 2.1.0 a finger that moved a little while pressing one did nothing.
        Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = BlSpace.xl, vertical = BlSpace.sm),
        contentAlignment = Alignment.Center,
    ) {
        // The dots and all twelve keys can always be seen, on the smallest phone and on one that lies on its side; the words above or beside them scroll if they have to.
        // Half a screen beside another app is the least there can be.
        val roomy = maxHeight >= 600.dp; val half = maxHeight < 440.dp; val gap = if (half) 6.dp else BlSpace.md
        fun key(part: Float) = ((maxHeight * part - DOTS - gap * 4) / 4).coerceIn(48.dp, 68.dp)
        if (maxWidth > maxHeight && maxWidth >= 480.dp) Row(Modifier.widthIn(max = BlWindow.READING).fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(BlSpace.xl), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(BlSpace.md)) { words(true, false); buttons(true) }
            keys(key(1f), gap)
        } else Column(Modifier.widthIn(max = BlWindow.DIALOG).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (half) BlSpace.sm else BlSpace.lg)) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (roomy) BlSpace.lg else BlSpace.sm, Alignment.CenterVertically)) { words(roomy, half) }
            keys(key(0.55f), gap)
            Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) { buttons(roomy) }
        }
    }
}

private val DOTS = 20.dp
private val PUT_AWAY = setOf(BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_CANCELED)
private const val DELETE = "delete"; private const val FINGER = "finger"
private val KEYS = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", FINGER, "0", DELETE)
