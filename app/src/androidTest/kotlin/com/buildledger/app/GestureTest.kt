package com.buildledger.app

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.activity.BackEventCompat
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.navigation.S026AllConstructionWork
import com.buildledger.core.navigation.S041AllWorkersContractors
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
import kotlin.reflect.KClass

/** The back gesture and the windows that can be pulled down: everything follows the finger, comes back when it is let go early, and goes when it was meant. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class GestureTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var sample: SampleHouse

    @Before fun setUp(): Unit = runBlocking { hilt.inject(); sample.settings(); sample.build() }
    @After fun tearDown(): Unit = runBlocking { sample.remove() }

    private fun open(r: KClass<*>) = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java).putExtra("bl_route", r.simpleName).putExtra("bl_args", "{}"))
    private fun titles(): Map<String, SemanticsNode> = ui.onAllNodes(isHeading()).fetchSemanticsNodes(atLeastOneRootRequired = false).associateBy { it.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { t -> t.text } }
    /** Waits for [ok]; if it doesn't come, says where every page is. */
    private fun until(what: String, ok: () -> Boolean) = try { ui.waitUntil(what, 8_000) { runCatching(ok).getOrDefault(false) } } catch (e: Throwable) { throw AssertionError("$what; pages: ${runCatching { titles().map { (t, n) -> "$t at ${n.positionInRoot.x}" } }.getOrNull()}, menus: ${runCatching { tabs().size }.getOrNull()}, width $pageWidth", e) }
    private fun x(title: String) = titles().getValue(title).positionInRoot.x
    private fun press(name: String) { val m = (hasText(name) or hasContentDescription(name)) and hasClickAction(); until("to press: $name") { ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }; ui.onAllNodes(m).let { it[it.fetchSemanticsNodes().lastIndex] }.performSemanticsAction(SemanticsActions.OnClick) }
    private fun tabs() = ui.onAllNodes(hasText("Ledger") and hasClickAction()).fetchSemanticsNodes(atLeastOneRootRequired = false)
    private val pageWidth get() = ui.onAllNodes(isRoot()).fetchSemanticsNodes().maxOf { it.size.width }.toFloat()
    /** Moves the finger from [from] to [to] (0: at the edge, 1: at the other side) as a hand does, a little in every frame. From 0 it is put down first. */
    private fun ActivityScenario<MainActivity>.finger(from: Float, to: Float, edge: Int, steps: Int = 12) { for (i in 0..steps) { val p = from + (to - from) * i / steps
        onActivity { a -> val at = pageAt(a, p, edge); a.onBackPressedDispatcher.run { if (i == 0 && from == 0f) dispatchOnBackStarted(at) else dispatchOnBackProgressed(at) } }; ui.waitForIdle() } }
    private fun pageAt(a: MainActivity, p: Float, edge: Int): BackEventCompat { val w = a.window.decorView.width; return BackEventCompat(if (edge == BackEventCompat.EDGE_LEFT) w * p else w * (1 - p), 800f, p, edge) }

    /** From the list of works into the list of workers, and back with the finger, from either edge. */
    @Test fun thePageFollowsTheFinger_fromEitherEdge() {
        open(S026AllConstructionWork::class).use { app ->
            until("the works") { "Construction work" in titles() }; val rest = x("Construction work"); press("Ledger"); until("the ledger") { titles().keys.any { it.startsWith("Ledger") } && "Construction work" !in titles() }; press("Work"); until("the works again") { "Construction work" in titles() && titles().size == 1 }
            // A page that has no menu, opened from one that has.
            press("New"); until("the form") { "Create work account" in titles() && titles().size == 1 && tabs().isEmpty() }; val form = x("Create work account"); val w = pageWidth
            for ((edge, side) in listOf(BackEventCompat.EDGE_LEFT to 1, BackEventCompat.EDGE_RIGHT to -1)) {
                app.finger(0f, 0.5f, edge)
                until("both pages, half way") { titles().keys.containsAll(listOf("Create work account", "Construction work")) && kotlin.math.abs((x("Create work account") - form) * side - w / 2) < w * 0.08f }
                assertEquals("the page below comes from the other side", -side * w / 8, x("Construction work") - rest, w * 0.04f); assertEquals("with its menu, before the finger is lifted", 1, tabs().size)
                app.finger(0.5f, 0.3f, edge); until("back with the finger") { kotlin.math.abs((x("Create work account") - form) * side - w * 0.3f) < w * 0.06f }
                // Let go early: everything is as before.
                app.onActivity { it.onBackPressedDispatcher.dispatchOnBackCancelled() }; until("the page is back") { titles().keys == setOf("Create work account") && kotlin.math.abs(x("Create work account") - form) < 2 && tabs().isEmpty() }
            }
            // Meant: slowly, and with a quick flick. Then the button, without any gesture.
            for (how in listOf(12, 2, 0)) { if (how > 0) app.finger(0f, 0.6f, BackEventCompat.EDGE_LEFT, how); if (how > 0) app.onActivity { it.onBackPressedDispatcher.onBackPressed() } else press("Back")
                until("the page before, $how steps") { titles().keys == setOf("Construction work") && kotlin.math.abs(x("Construction work") - rest) < 2 && tabs().size == 1 }; if (how > 0) { press("New"); until("the form again") { titles().keys == setOf("Create work account") } } }
        }
    }

    /** The filter window: pulled a little it returns, pulled far it goes, and nothing was applied. */
    @Test fun aWindowFromBelow_followsTheFinger() {
        open(S041AllWorkersContractors::class).use {
            fun there() = ui.onAllNodes(hasText("Filter crew & status")).fetchSemanticsNodes(atLeastOneRootRequired = false).firstOrNull()
            fun top() = there()!!.positionOnScreen.y
            until("the workers") { "Workers & Crew" in titles() }; press("Filter crew"); until("the window") { there() != null }; ui.waitForIdle(); val rest = top()
            fun pull(px: Float, ms: Long) = ui.onNode(hasText("Filter crew & status")).performTouchInput { swipe(center, Offset(center.x, center.y + px), ms) }
            // Slowly and only a little: it moves and comes back.
            ui.onNode(hasText("Filter crew & status")).performTouchInput { down(center); repeat(10) { moveBy(Offset(0f, 12f), 30) } }; ui.waitForIdle(); assertTrue("it follows the finger: ${top() - rest}", top() - rest > 60f); ui.onNode(hasText("Filter crew & status")).performTouchInput { advanceEventTime(300); up() }
            until("in place again") { kotlin.math.abs(top() - rest) < 2 }
            pull(1_400f, 350); until("gone") { there() == null }; assertTrue("Workers & Crew" in titles())
            // The back gesture closes it too, and only it.
            press("Filter crew"); until("open again") { there() != null }; InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK); until("closed") { there() == null }; assertTrue("Workers & Crew" in titles())
        }
    }
}
