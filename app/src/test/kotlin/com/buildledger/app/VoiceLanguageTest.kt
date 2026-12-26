package com.buildledger.app

import com.buildledger.core.ui.OnDeviceSpeech
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Voice entry listens in an English that is installed, whichever that is; asking for another one fails on the phone. */
class VoiceLanguageTest {
    @Test fun indianEnglish_ifItIsThere() = assertEquals("en-IN", OnDeviceSpeech.english(listOf("de-DE", "en-US", "en-IN")))
    @Test fun otherwise_theEnglishThatIsInstalled() { assertEquals("en-US", OnDeviceSpeech.english(listOf("en-US"))); assertEquals("en-GB", OnDeviceSpeech.english(listOf("en-US", "en-GB"))); assertEquals("en-AU", OnDeviceSpeech.english(listOf("fr-FR", "en-AU"))) }
    @Test fun spelledDifferently() { assertEquals("en_IN", OnDeviceSpeech.english(listOf("en_IN"))); assertEquals("en", OnDeviceSpeech.english(listOf("en"))) }
    @Test fun noEnglish_saysSo() { assertNull(OnDeviceSpeech.english(listOf("hi-IN", "enm"))); assertNull(OnDeviceSpeech.english(emptyList())) }
}
