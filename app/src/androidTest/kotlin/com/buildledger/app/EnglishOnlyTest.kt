package com.buildledger.app

import android.app.LocaleManager
import android.os.LocaleList
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.navigation.S073AddPayment
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import javax.inject.Inject

/** BuildLedger is in English on every phone. The phone is set to Marathi, whose digits differ too, and to Urdu, which runs from right to left. */
@HiltAndroidTest
@SdkSuppress(minSdkVersion = 33)
@RunWith(AndroidJUnit4::class)
class EnglishOnlyTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var sample: SampleHouse
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun setUp(): Unit = runBlocking { hilt.inject(); sample.build(); sample.addCosts() }
    @After fun tearDown(): Unit = runBlocking { speak(""); sample.remove() }

    private fun speak(tag: String) { ctx.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag); val end = System.currentTimeMillis() + 5_000
        if (tag.isNotEmpty()) while (Locale.getDefault().language != Locale.forLanguageTag(tag).language) { check(System.currentTimeMillis() < end) { "still ${Locale.getDefault()}" }; Thread.sleep(50) } }
    private fun words(n: SemanticsNode, out: MutableList<String>) { val c = n.config; out += c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + listOfNotNull(c.getOrNull(SemanticsProperties.EditableText)?.text); n.children.forEach { words(it, out) } }
    /** Letters and digits outside the Latin alphabet; ₹, arrows and icons are none. */
    private fun foreign(s: String) = s.any { (it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN && it !in '\uE000'..'\uF8FF' && it !in "πΔµΩ") || (it.isDigit() && it !in '0'..'9') }

    @Test fun everyScreen_onAPhoneInMarathi() = look("mr-IN")
    @Test fun everyScreen_onAPhoneInUrdu() = look("ur-PK")

    private fun look(tag: String) {
        speak(tag); val wrong = ArrayList<String>(); var seen = 0
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            for (r in SampleHouse.ROUTES) {
                scenario.openAnew(ui, r, sample.args(r)); Thread.sleep(120); runCatching { ui.waitForIdle() }
                val roots = ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false); val w = ArrayList<String>(); roots.forEach { words(it, w) }; seen += w.size
                w.filter(::foreign).forEach { wrong += "${r.simpleName}: $it" }; if (roots.any { it.layoutInfo.layoutDirection == LayoutDirection.Rtl }) wrong += "${r.simpleName}: from right to left"
            }
            // Android's own date picker takes its language from the page.
            scenario.openAnew(ui, S073AddPayment::class, sample.args(S073AddPayment::class)); ui.waitUntil(5_000) { ui.onAllNodes(hasText("Payment date")).fetchSemanticsNodes().isNotEmpty() || ui.onAllNodes(hasContentDescription("Payment date", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            val date = com.buildledger.core.model.IndianFormat.date(java.time.LocalDate.now()); ui.onNode(hasText(date)).performClick(); ui.waitUntil(5_000) { ui.onAllNodes(hasText("Select")).fetchSemanticsNodes().isNotEmpty() }
            val w = ArrayList<String>(); ui.onAllNodes(isRoot()).fetchSemanticsNodes().forEach { words(it, w) }; w.filter(::foreign).forEach { wrong += "date picker: $it" }; assertTrue("the picker names the month: $w", w.any { java.time.LocalDate.now().month.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) in it })
        }
        assertTrue("$seen texts", seen > 5_000); assertEquals("not English", emptyList<String>(), wrong)
    }
}
