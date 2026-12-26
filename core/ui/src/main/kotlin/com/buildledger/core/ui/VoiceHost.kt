package com.buildledger.core.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.LocalAppLocked
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.LocalVoiceEntry
import com.buildledger.core.designsystem.component.VoiceEntry

/** Turns speech into text. */
interface SpeechEngine {
    enum class Problem { UNAVAILABLE, NO_LANGUAGE, NOTHING_HEARD, BUSY, OTHER }
    fun available(context: Context): Boolean
    /** Reports partial texts, then exactly one [done] or [problem]. The returned function stops listening and reports nothing more. */
    fun listen(context: Context, partial: (String) -> Unit, done: (String) -> Unit, problem: (Problem) -> Unit): () -> Unit
}

/**
 * Android's recognizer that works on the phone itself. Never the ordinary one: that may send the voice to a server. Without the on-device one, which came
 * with Android 12, there is simply no voice entry. The app gets text only; it neither records nor keeps sound.
 */
object OnDeviceSpeech : SpeechEngine {
    override fun available(context: Context) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    override fun listen(context: Context, partial: (String) -> Unit, done: (String) -> Unit, problem: (SpeechEngine.Problem) -> Unit): () -> Unit {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) { problem(SpeechEngine.Problem.UNAVAILABLE); return {} }
        val r = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrElse { problem(SpeechEngine.Problem.UNAVAILABLE); return {} }; var over = false
        fun finish(then: () -> Unit) { if (!over) { over = true; r.destroy(); then() } }
        fun Bundle?.best() = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle?) { if (!over) b.best().takeIf { it.isNotEmpty() }?.let(partial) }
            override fun onResults(b: Bundle?) = finish { b.best().let { if (it.isEmpty()) problem(SpeechEngine.Problem.NOTHING_HEARD) else done(it) } }
            override fun onError(e: Int) = finish { problem(when (e) { SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SpeechEngine.Problem.NOTHING_HEARD; SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> SpeechEngine.Problem.NO_LANGUAGE; SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> SpeechEngine.Problem.BUSY; else -> SpeechEngine.Problem.OTHER }) }
            override fun onReadyForSpeech(b: Bundle?) = Unit; override fun onBeginningOfSpeech() = Unit; override fun onRmsChanged(v: Float) = Unit; override fun onBufferReceived(b: ByteArray?) = Unit; override fun onEndOfSpeech() = Unit; override fun onEvent(t: Int, b: Bundle?) = Unit
        })
        fun ask(language: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, language).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        // Which English is on this phone? Asking for another one than that fails, although the phone could listen.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) r.startListening(ask(ENGLISH.first()))
        else r.checkRecognitionSupport(ask(ENGLISH.first()), context.mainExecutor, object : RecognitionSupportCallback {
            override fun onSupportResult(s: RecognitionSupport) { if (!over) english(s.installedOnDeviceLanguages)?.let { r.startListening(ask(it)) } ?: finish { problem(SpeechEngine.Problem.NO_LANGUAGE) } }
            override fun onError(e: Int) { if (!over) r.startListening(ask(ENGLISH.first())) }
        })
        return { finish { } }
    }

    private val ENGLISH = listOf("en-IN", "en-GB", "en-US")
    /** The English to listen in: Indian English if it is there, else British or American, else whichever is installed; null when none is. */
    fun english(installed: List<String>): String? = ENGLISH.firstNotNullOfOrNull { want -> installed.firstOrNull { plain(it) == want.lowercase() } } ?: installed.firstOrNull { plain(it) == "en" || plain(it).startsWith("en-") }
    private fun plain(language: String) = language.replace('_', '-').lowercase()
}

/** Gives every text field a microphone while [on]. Asks for the microphone only when one is tapped. */
@Composable
fun VoiceHost(on: Boolean, engine: SpeechEngine = VoiceEngines.current, content: @Composable () -> Unit) {
    if (!on) { content(); return }
    val context = LocalContext.current; var field by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }; var listening by remember { mutableStateOf(false) }; var heard by remember { mutableStateOf("") }; var problem by remember { mutableStateOf<Int?>(null) }; var round by remember { mutableStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) { listening = true; round++ } else problem = R.string.voice_no_permission }
    val voice = remember { VoiceEntry { name, onText -> field = name to onText; heard = ""; problem = null; listening = false
        if (!engine.available(context)) problem = R.string.voice_unavailable else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { listening = true; round++ } else ask.launch(Manifest.permission.RECORD_AUDIO) } }
    CompositionLocalProvider(LocalVoiceEntry provides voice, content = content)
    val locked = LocalAppLocked.current; LaunchedEffect(locked) { if (locked) { listening = false; field = null; problem = null } }
    val f = field ?: return; val p = problem
    if (listening) DisposableEffect(round) {
        val stop = engine.listen(context, { heard = it }, { f.second(it); listening = false; field = null }, { x -> listening = false; problem = when (x) { SpeechEngine.Problem.UNAVAILABLE -> R.string.voice_unavailable; SpeechEngine.Problem.NO_LANGUAGE -> R.string.voice_no_language; SpeechEngine.Problem.NOTHING_HEARD -> R.string.voice_nothing; SpeechEngine.Problem.BUSY -> R.string.voice_busy; SpeechEngine.Problem.OTHER -> R.string.voice_other } })
        onDispose { stop() }
    }
    if (listening) BlConfirmDialog(stringResource(R.string.voice_listening), f.first, stringResource(R.string.voice_use), onConfirm = { if (heard.isNotBlank()) f.second(heard); listening = false; field = null }, onDismiss = { listening = false; field = null }, icon = "mic", destructive = false, confirmEnabled = heard.isNotBlank(),
        extraContent = { BlText(heard.ifEmpty { stringResource(R.string.voice_speak) }, BlTheme.type.bodyLg, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) })
    else if (p != null) { val again = p == R.string.voice_nothing || p == R.string.voice_busy || p == R.string.voice_other
        BlConfirmDialog(stringResource(R.string.voice_title), stringResource(p), stringResource(if (again) R.string.voice_again else R.string.voice_ok), onConfirm = { problem = null; if (again) { heard = ""; listening = true; round++ } else field = null }, onDismiss = { problem = null; field = null }, icon = "mic", destructive = false) }
}

/** Tests put a stand-in here: an emulator has no on-device recognizer. */
object VoiceEngines { @Volatile var current: SpeechEngine = OnDeviceSpeech }
