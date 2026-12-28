package com.buildledger.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.data.prefs.UserPreferencesRepository
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.min

/**
 * Every page with a field, and every window with one, while the keyboard is on the screen: what is typed stays above it, and everything that can be pressed can be brought above it without closing it.
 * An emulator hides its keyboard unless told otherwise, so no other test sees one. scripts/emulator_keyboard.sh shows it, sets the size of a phone and runs this. Only when asked for:
 * `-e keyboard yes [-e range S001-S060] [-e windows known]`; the windows are those EveryDeviceTest has written down.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class KeyboardTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var sample: SampleHouse
    @Inject lateinit var prefs: UserPreferencesRepository
    private val inst = InstrumentationRegistry.getInstrumentation(); private val ctx = ApplicationProvider.getApplicationContext<Context>(); private val args = InstrumentationRegistry.getArguments()
    private val density get() = ctx.resources.displayMetrics.density
    private val found = sortedMapOf<String, MutableSet<String>>(); private var fields = 0; private var pages = 0; private var windows = 0

    private fun words(n: SemanticsNode): String = (n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }).orEmpty().ifEmpty { n.children.firstNotNullOfOrNull { words(it).ifEmpty { null } }.orEmpty() }
    private fun each(n: SemanticsNode, above: List<SemanticsNode> = emptyList(), f: (SemanticsNode, List<SemanticsNode>) -> Unit) { if (!n.layoutInfo.isPlaced) return; f(n, above); n.children.forEach { each(it, above + n, f) } }
    private fun roots() = ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false)
    /** The page, or the window over it. The little handle below the cursor is a window as well. */
    private fun front() = roots().last { it.size.height > 120 * density }
    private fun big() = roots().count { it.size.height > 120 * density }
    private fun typed(root: SemanticsNode) = buildList { each(root) { n, _ -> if (n.config.contains(SemanticsActions.SetText) && !n.config.contains(SemanticsProperties.Disabled)) add(n) } }
    private fun pressed(root: SemanticsNode) = buildList { each(root) { n, above -> if (n.config.getOrNull(SemanticsActions.OnClick)?.action != null && !n.config.contains(SemanticsProperties.Disabled) && !n.config.contains(SemanticsActions.SetText)) add(n to above) } }
    private fun settle() { Thread.sleep(100); runCatching { ui.waitForIdle() }; ui.untilLoaded(); runCatching { ui.waitForIdle() } }

    /** Where the keyboard begins on the screen, once it is there and stands still. */
    private fun keyboard(): Int? { var last = -1; val end = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < end) { val r = android.graphics.Rect(); inst.uiAutomation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.getBoundsInScreen(r); if (r.height() > 100 * density && r.top == last) return r.top; last = if (r.height() > 100 * density) r.top else -1; Thread.sleep(80) }
        return null }

    /** A form fills in what is stored a moment after it is there, and its fields are then new ones. */
    private fun standsStill() { var ids = emptyList<Int>(); var since = System.currentTimeMillis(); val end = since + 3_000
        while (System.currentTimeMillis() < end) { runCatching { ui.waitForIdle() }; val now = typed(front()).map { it.id }; if (now != ids) { ids = now; since = System.currentTimeMillis() } else if (System.currentTimeMillis() - since > 250) return; Thread.sleep(40) } }
    /** The field with the cursor: what a person looks at while typing. */
    private fun cursor() = typed(front()).firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }

    /** Presses the first and the last field of what is in front, and looks at what the keyboard leaves. */
    private fun check(where: String) { fun note(what: String) { found.getOrPut(what) { sortedSetOf() } += where }
        standsStill(); val n = typed(front()).size; if (n == 0) return
        for (i in setOf(0, n - 1)) { val f = typed(front()).getOrNull(i) ?: continue; val name = words(f).take(30); val one = SemanticsMatcher("this field") { it.id == f.id }; fields++
            runCatching { ui.onNode(one).performScrollTo() }; runCatching { ui.onNode(one).performClick() }.onFailure { note("can't be pressed: '$name'") }
            val top = keyboard() ?: run { note("no keyboard for '$name'"); null } ?: continue
            var y = Float.NaN; for (t in 1..20) { runCatching { ui.waitForIdle() }; val now = cursor()?.positionOnScreen?.y ?: break; if (now == y) break; y = now; Thread.sleep(70) }
            val now = cursor(); if (now == null) { note("no cursor after pressing '$name'"); continue }; if (words(now).take(30) != name) note("the cursor went from '$name' to '${words(now).take(30)}'")
            // The part of it that can be seen: not scrolled away, and above the keyboard.
            val shift = now.positionOnScreen.y - now.positionInWindow.y; val seen = min(now.boundsInWindow.bottom + shift, top.toFloat()) - (now.boundsInWindow.top + shift)
            if (seen < min(now.size.height.toFloat(), 40 * density) - 2) note("typing hidden: '$name', ${(max(seen, 0f) / density).toInt()} of ${(now.size.height / density).toInt()} dp to be seen")
            if (i != n - 1) continue
            // Down to the end, still with the keyboard.
            for (t in 1..120) { var moved = false; val root = front(); ui.runOnIdle { each(root) { s, _ -> val v = s.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange); if (v != null && v.value() < v.maxValue() - 1 && s.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, s.size.height * 0.8f) == true) moved = true } }; if (!moved) break; Thread.sleep(40); runCatching { ui.waitForIdle() } }
            Thread.sleep(120); val still = keyboard(); if (still == null) { note("the keyboard goes when scrolling"); continue }
            for ((b, _) in pressed(front())) { val t = words(b).take(30); if (t in MENU || b.size.height > 0.6f * front().size.height) continue; val end = b.positionOnScreen.y + b.size.height; if (end > still + 2) note("out of reach behind the keyboard: '$t'") }
        }
    }

    @Test fun nothingIsHiddenBehindTheKeyboard() {
        assumeTrue("only when asked for", args.getString("keyboard") == "yes"); hilt.inject(); val range = args.getString("range") ?: "S002-S999"; val list = java.io.File(inst.targetContext.filesDir, "windows.txt")
        val known = if (args.getString("windows") == "known") list.readLines().groupBy({ it.substringBefore('\t') }, { it.substringAfter('\t') }) else null
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        val guard = object : Instrumentation.ActivityMonitor() { override fun onStartActivity(i: Intent) = if (i.isOurs()) null else Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null) }; inst.addMonitor(guard)
        fun house() = runBlocking { sample.settings(); sample.build(); sample.addCosts() }
        try { house(); var written = sample.changes()
            ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java)).use { scenario ->
                for (r in SampleHouse.ROUTES.filter { r -> range.split(',').any { r.simpleName!!.take(4) in it.substringBefore('-')..it.substringAfter('-') } }) { val id = r.simpleName!!.take(4); if (known != null && id !in known) continue
                    fun show() { if (sample.changes() != written) { runBlocking { sample.remove() }; house() }; scenario.openAnew(ui, r, sample.args(r), quick = true); settle(); written = sample.changes() }
                    if (known == null) { show(); if (typed(front()).isNotEmpty()) { pages++; check(id) } }
                    else for (name in known.getValue(id).distinct()) { show(); val before = big(); val b = pressed(front()).map { it.first }.firstOrNull { words(it) == name } ?: continue
                        inst.runOnMainSync { b.config[SemanticsActions.OnClick].action!!() }; Thread.sleep(90); settle(); if (big() > before && typed(front()).isNotEmpty()) { windows++; check("$id>${name.take(22)}") } }
                } }
        } finally { inst.removeMonitor(guard); runBlocking { sample.remove(); sample.settings() } }
        val report = "$pages pages and $windows windows with fields, $fields fields typed into, ${found.size} findings\n" + found.entries.joinToString("\n") { (k, v) -> "$k  [${v.joinToString()}]" }
        java.io.File(inst.targetContext.filesDir, "keyboard.txt").writeText(report); Log.i("BLDevice", report.take(3_000)); assertTrue(report, found.isEmpty() && fields > 0)
    }

    private companion object { /** The menu of the five tabs lies behind the keyboard on purpose. */ val MENU = setOf("Home", "Work", "Ledger", "Tools", "More", "Close sheet") }
}
