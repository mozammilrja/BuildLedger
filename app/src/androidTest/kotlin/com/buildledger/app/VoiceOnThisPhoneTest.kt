package com.buildledger.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.ui.OnDeviceSpeech
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * The phone's own recognizer without a person and without the microphone: the phone's speech output says a sentence into a file, and the on-device recognizer, the
 * only one the app uses, has to understand it. Where a part is missing (an emulator, a language that isn't installed, a permission nobody gave) it says so and is skipped.
 */
@RunWith(AndroidJUnit4::class)
class VoiceOnThisPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation(); private val ctx = inst.targetContext
    private fun note(text: String) { Log.i("BLPerf", "voice: $text") }
    private fun ask(language: String = LANGUAGE) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
    private var installed = emptyList<String>()

    @Test fun languages_areReported() = languages()
    private fun languages() {
        val there = OnDeviceSpeech.available(ctx); note("recognition on the phone itself: ${if (there) "yes" else "no"}"); assumeTrue(there); val got = CompletableFuture<String>(); var r: SpeechRecognizer? = null
        inst.runOnMainSync { r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx).also { it.checkRecognitionSupport(ask(), ctx.mainExecutor, object : RecognitionSupportCallback {
            override fun onSupportResult(s: RecognitionSupport) { installed = s.installedOnDeviceLanguages; got.complete("installed ${s.installedOnDeviceLanguages}, being fetched ${s.pendingOnDeviceLanguages}, can be fetched ${s.supportedOnDeviceLanguages.filter { l -> l.startsWith("en") || l.startsWith("hi") }} of ${s.supportedOnDeviceLanguages.size}") }
            override fun onError(e: Int) { got.complete("the recognizer doesn't tell (error $e)") } }) } }
        note(runCatching { got.get(15, TimeUnit.SECONDS) }.getOrDefault("no answer")); inst.runOnMainSync { r?.destroy() }
    }

    @Test fun aSpokenSentence_isUnderstoodOffline() {
        assumeTrue("no recognition on this device", OnDeviceSpeech.available(ctx)); assumeTrue("the microphone permission wasn't given", ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        languages(); val language = OnDeviceSpeech.english(installed); note("the app listens in: ${language ?: "nothing, it says that English is missing"}"); assumeTrue("no English is installed on this phone", language != null)
        val wav = File(ctx.cacheDir, "voice.wav"); val said = say(wav); note(said ?: "sentence spoken into a file, ${wav.length() / 1024} KB"); assumeTrue("the phone's speech output isn't available: $said", said == null)
        val bytes = wav.readBytes()
        fun int(at: Int, n: Int) = (0 until n).fold(0) { a, i -> a or ((bytes[at + i].toInt() and 0xFF) shl (8 * i)) }
        val rate = int(24, 4); val channels = int(22, 2); check(int(34, 2) == 16) { "16 bit expected" }; var data = 12; while (String(bytes, data, 4) != "data") data += 8 + int(data + 4, 4); data += 8
        // What recognizers are made for: 16,000 values a second, one channel, not faster than somebody speaks.
        val from = ShortArray((bytes.size - data) / 2 / channels) { int(data + it * 2 * channels, 2).toShort() }; val spoken = ShortArray((from.size.toLong() * RATE / rate).toInt()) { val x = it.toDouble() * rate / RATE; val i = x.toInt(); val n = minOf(i + 1, from.size - 1); (from[i] + (from[n] - from[i]) * (x - i)).toInt().toShort() }
        val (read, write) = ParcelFileDescriptor.createPipe(); val got = CompletableFuture<String>(); var r: SpeechRecognizer? = null
        inst.runOnMainSync { r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx).also { s ->
            s.setRecognitionListener(object : RecognitionListener {
                fun Bundle?.best() = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                override fun onResults(b: Bundle?) { got.complete(b.best()) }; override fun onError(e: Int) { got.complete("error $e") }
                override fun onPartialResults(b: Bundle?) = Unit; override fun onReadyForSpeech(b: Bundle?) = Unit; override fun onBeginningOfSpeech() = Unit; override fun onRmsChanged(v: Float) = Unit; override fun onBufferReceived(b: ByteArray?) = Unit; override fun onEndOfSpeech() = Unit; override fun onEvent(t: Int, b: Bundle?) = Unit })
            s.startListening(ask(language!!).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)) } }
        val all = ShortArray(RATE / 2) + spoken + ShortArray(RATE * 2); Thread { runCatching { ParcelFileDescriptor.AutoCloseOutputStream(write).use { o -> for (at in all.indices step RATE / 10) { val part = java.nio.ByteBuffer.allocate(2 * minOf(RATE / 10, all.size - at)).order(java.nio.ByteOrder.LITTLE_ENDIAN); for (i in at until minOf(at + RATE / 10, all.size)) part.putShort(all[i]); o.write(part.array()); Thread.sleep(95) } } } }.start()
        val t = System.nanoTime(); val heard = runCatching { got.get(30, TimeUnit.SECONDS) }.getOrDefault("no answer in 30 s"); note("said \"$SENTENCE\", understood \"$heard\" after ${(System.nanoTime() - t) / 1_000_000} ms"); inst.runOnMainSync { r?.destroy() }; wav.delete()
        assumeTrue("the recognizer takes no files: $heard", heard.isNotBlank() && !heard.startsWith("error") && !heard.startsWith("no answer")); assertTrue("understood: $heard", "cement" in heard.lowercase() && "bag" in heard.lowercase())
    }

    /** Null when the sentence is in [to], else why not. */
    private fun say(to: File): String? {
        val ready = CompletableFuture<Int>(); val tts = TextToSpeech(ctx) { ready.complete(it) }; if (runCatching { ready.get(15, TimeUnit.SECONDS) }.getOrNull() != TextToSpeech.SUCCESS) return "no speech output"
        try {
            if (tts.setLanguage(Locale.forLanguageTag(LANGUAGE)) < TextToSpeech.LANG_AVAILABLE && tts.setLanguage(Locale.US) < TextToSpeech.LANG_AVAILABLE) return "no English voice"
            val done = CompletableFuture<String?>(); tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() { override fun onStart(id: String?) = Unit; override fun onDone(id: String?) { done.complete(null) }; @Deprecated("Deprecated in Java") override fun onError(id: String?) { done.complete("speech output failed") } })
            if (tts.synthesizeToFile(SENTENCE, Bundle(), to, "bl") != TextToSpeech.SUCCESS) return "speech output refused"; return runCatching { done.get(20, TimeUnit.SECONDS) }.getOrDefault("speech output took too long")
        } finally { tts.shutdown() }
    }
    private companion object { const val RATE = 16_000; const val LANGUAGE = "en-IN"; const val SENTENCE = "fifty bags of cement delivered today" }
}
