package com.buildledger.app.lock

import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.blClickable

/** Android 10 refuses to combine the phone's own lock with strong biometrics only, and closes the app for asking; there every kind the phone accepts for its own lock counts. */
internal fun unlockWith(sdk: Int = android.os.Build.VERSION.SDK_INT) = (if (sdk >= 30) BIOMETRIC_STRONG else BIOMETRIC_WEAK) or DEVICE_CREDENTIAL

/**
 * App lock gate. Biometric (strong) or the device screen lock is always available; the optional app PIN
 * is checked with retry limits. Device credential doubles as the recovery path for a forgotten PIN.
 */
@Composable
fun LockScreen(activity: FragmentActivity, biometric: Boolean, onUnlock: () -> Unit, verifyPin: (String, (String?) -> Unit) -> Unit) {
    val c = BlTheme.colors
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val prompt = remember {
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onUnlock()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { message = errString.toString() }
        })
    }
    val info = remember {
        BiometricPrompt.PromptInfo.Builder().setTitle("Unlock BuildLedger").setSubtitle("Your ledger stays on this device")
            .setAllowedAuthenticators(unlockWith()).build()
    }
    LaunchedEffect(Unit) { if (biometric) prompt.authenticate(info) }
    // Shown in its own window above the app: back leaves the app instead of navigating the hidden screens.
    BackHandler { activity.moveTaskToBack(true) }
    Column(
        Modifier.fillMaxSize()
            // Swallow every touch so nothing underneath the lock can be reached.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
            .background(c.background).windowInsetsPadding(WindowInsets.safeDrawing).padding(BlSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(BlSpace.lg, Alignment.CenterVertically),
    ) {
        BlIcon("lock", size = 40.dp, tint = c.primary)
        BlText("BuildLedger is locked", BlTheme.type.headlineMd)
        BlText("Enter your app PIN or use your fingerprint / screen lock.", BlTheme.type.bodyMd, color = c.onSurfaceSecondary, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            repeat(6) { i -> Box(Modifier.size(12.dp).clip(CircleShape).background(if (i < pin.length) c.onSurface else c.border)) }
        }
        message?.let { BlText(it, BlTheme.type.bodySm, color = c.primary, textAlign = TextAlign.Center) }
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "bio", "0", "del")
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.xl)) {
                row.forEach { k ->
                    Box(Modifier.size(64.dp).clip(CircleShape).background(c.surface).blClickable {
                        when (k) {
                            "del" -> pin = pin.dropLast(1)
                            "bio" -> prompt.authenticate(info)
                            else -> if (pin.length < 8) pin += k
                        }
                    }, contentAlignment = Alignment.Center) {
                        when (k) {
                            "del" -> BlIcon("backspace", size = 22.dp)
                            "bio" -> BlIcon("fingerprint", size = 24.dp)
                            else -> BlText(k, BlTheme.type.displayMdMobile)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(BlSpace.sm))
        BlButton("Unlock", Modifier.fillMaxWidth(), enabled = pin.length >= 4) { verifyPin(pin) { err -> message = err; if (err != null) pin = "" } }
        BlButton("Use device screen lock", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { prompt.authenticate(info) }
    }
}
