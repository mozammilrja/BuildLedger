package com.buildledger.app

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.DemoDataSeeder
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.model.ThemePreference
import com.buildledger.core.ui.OnDeviceSpeech
import com.buildledger.core.ui.SpeechEngine
import com.buildledger.core.ui.VoiceEngines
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
import javax.inject.Inject

/** Turning the phone, and speaking instead of typing (with a stand-in for the recognizer, which emulators don't have). */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class AdaptiveAndVoiceTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject lateinit var projects: ProjectRepository
    @Inject lateinit var seeder: DemoDataSeeder
    private var project = 0L; private var before = 0L
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    @Before fun setUp(): Unit = runBlocking { hilt.inject(); before = prefs.current().activeProjectId; prefs.setOnboardingComplete(); project = seeder.seed() }
    @After fun tearDown(): Unit = runBlocking { VoiceEngines.current = OnDeviceSpeech; projects.deleteProject(project); prefs.setActiveProject(before); prefs.setVoiceEntry(false); prefs.setEase(simple = false) }

    private fun launch(route: String, args: String = "{}") = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java).putExtra("bl_route", route).putExtra("bl_args", args))
    private fun shown(t: String) = ui.onAllNodes(hasText(t, substring = true), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun await(t: String) = ui.waitUntil("shown: $t", 6_000) { shown(t) }
    private fun click(m: androidx.compose.ui.test.SemanticsMatcher) { ui.waitUntil("button", 6_000) { ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }; val a = ui.onAllNodes(m); val n = a[a.fetchSemanticsNodes().lastIndex]; runCatching { n.performScrollTo() }; n.performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle() }
    private fun ActivityScenario<MainActivity>.turn(landscape: Boolean) { onActivity { it.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }; ui.waitUntil("turned", 8_000) { var w = false; onActivity { val m = it.resources.displayMetrics; w = m.widthPixels > m.heightPixels }; w == landscape }; ui.waitForIdle() }

    @Test fun turningThePhone_keepsWhatWasTyped_andMovesTheNavigation() { launch("S092").use { s ->
        val title = hasSetTextAction() and hasContentDescription("Expense title"); ui.waitUntil(6_000) { ui.onAllNodes(title).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        ui.onNode(title).performTextReplacement("Half typed"); s.turn(true); await("Half typed"); s.turn(false); await("Half typed")
        s.onActivity { it.startActivity(Intent(ctx, MainActivity::class.java).putExtra("bl_route", "S006")) }; await("Quick actions"); val home = hasText("Ledger") and hasClickAction()
        val below = ui.onNode(home).fetchSemanticsNode().boundsInRoot; s.turn(true); val left = ui.onNode(home).fetchSemanticsNode().boundsInRoot
        // At the left edge; on a phone whose camera is there now, right beside the camera and never under it.
        var camera = 0; s.onActivity { camera = ViewCompat.getRootWindowInsets(it.window.decorView)!!.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()).left }
        assertTrue("$below then $left, camera to $camera", below.top > below.left && left.left - camera >= 0 && left.left - camera < 40 && left.top > 0)
        await("₹2,81,835"); val cost = ui.onAllNodes(hasText("₹2,81,835"), useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot; val work = ui.onAllNodes(hasText("Active work accounts"), useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot; assertTrue("side by side: $cost, $work", work.left > cost.right); s.turn(false)
    } }

    /** Clock and battery are dark on light pages and light on dark ones: after the black start page, on its side, upright again, and when the design is changed meanwhile. */
    @Test fun theClockCanBeRead_alsoAfterTurning(): Unit = runBlocking { val theme = prefs.current().theme; try { for (first in listOf(ThemePreference.LIGHT, ThemePreference.DARK)) { prefs.setTheme(first)
        ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java)).use { s -> await("Quick actions")
            fun check(now: ThemePreference, moment: String) { Thread.sleep(700); ui.waitForIdle(); var dark = false; s.onActivity { dark = WindowCompat.getInsetsController(it.window, it.window.decorView).isAppearanceLightStatusBars }; assertEquals("dark symbols, $first at first, $moment", now == ThemePreference.LIGHT, dark) }
            check(first, "started"); s.turn(true); check(first, "turned"); s.turn(false); check(first, "turned back")
            val other = if (first == ThemePreference.LIGHT) ThemePreference.DARK else ThemePreference.LIGHT; runBlocking { prefs.setTheme(other) }; check(other, "changed"); s.turn(true); check(other, "changed and turned") } } } finally { prefs.setTheme(theme) } }

    private class Stub(val answer: (partial: (String) -> Unit, done: (String) -> Unit, problem: (SpeechEngine.Problem) -> Unit) -> Unit, val there: Boolean = true) : SpeechEngine { var stopped = 0
        override fun available(context: Context) = there
        override fun listen(context: Context, partial: (String) -> Unit, done: (String) -> Unit, problem: (SpeechEngine.Problem) -> Unit): () -> Unit { answer(partial, done, problem); return { stopped++ } } }

    @Test fun speaking_fillsTheField_andNothingIsSavedByItself() {
        // An emulator gets the permission by itself. On a phone only its owner gives it; without it this is skipped.
        if (android.os.Build.HARDWARE in setOf("ranchu", "goldfish")) InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(ctx.packageName, android.Manifest.permission.RECORD_AUDIO)
        org.junit.Assume.assumeTrue("the microphone permission wasn't given", ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        runBlocking { prefs.setVoiceEntry(true) }; var tries = 0; val stub = Stub({ p, d, x -> tries++; if (tries == 1) x(SpeechEngine.Problem.NOTHING_HEARD) else if (tries == 2) d("tractor sand") else p("two trips") }); VoiceEngines.current = stub; val n = runBlocking { projects.observeProjects() }
        launch("S092").use { s -> val mic = hasContentDescription("Speak: Expense title"); click(mic); await("Nothing was understood"); click(hasText("Try again")); await("tractor sand"); click(mic); await("two trips"); click(hasText("Use this")); await("tractor sand two trips")
            click(mic); await("Listening"); click(hasText("Cancel")); assertTrue(shown("tractor sand two trips")); assertTrue(stub.stopped >= 3); assertEquals("figures are typed, not spoken", 0, ui.onAllNodes(hasContentDescription("Speak: Amount", substring = true)).fetchSemanticsNodes().size); assertTrue(n.toString().isNotEmpty()); s.close() }
        VoiceEngines.current = Stub({ _, _, _ -> }, there = false); launch("S092").use { click(hasContentDescription("Speak: Expense title")); await("no speech recognition that works without the internet") }
        runBlocking { prefs.setVoiceEntry(false) }; launch("S092").use { await("Expense title"); assertEquals(0, ui.onAllNodes(hasContentDescription("Speak:", substring = true)).fetchSemanticsNodes().size) }
    }
}
