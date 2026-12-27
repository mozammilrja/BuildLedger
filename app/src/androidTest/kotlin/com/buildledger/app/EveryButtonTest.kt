package com.buildledger.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.data.prefs.UserPreferencesRepository
import androidx.work.Configuration
import androidx.work.WorkManager
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import javax.inject.Inject
import kotlin.reflect.KClass

/**
 * Presses everything that can be pressed on every screen, one thing at a time, each time on the freshly opened screen, and the buttons of a dialog or sheet that
 * opens. Finds crashes, buttons that do nothing, and buttons that lead to an empty screen. Cameras, file pickers, share sheets and permission questions are
 * answered with "cancelled" before Android opens them, so no other app ever comes to the front.
 *
 * Takes long, so it runs only when asked for: `-e class com.buildledger.app.EveryButtonTest -e buttons S006-S060`. What was done is in files/buttons.txt.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class EveryButtonTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject lateinit var sample: SampleHouse
    private val inst = InstrumentationRegistry.getInstrumentation()

    /** Something to press: its name, and which one of that name it is, counted from the top. */
    private data class Button(val name: String, val number: Int, val layer: Int)
    private class View(val nodes: List<Pair<Int, SemanticsNode>>) {
        val layers = nodes.maxOfOrNull { it.first } ?: 0
        val words by lazy { nodes.flatMap { (_, n) -> own(n) } }
        /** Everything that can be seen: texts, choices, switches, what is open, and how far it is scrolled. */
        val look by lazy { nodes.joinToString("\n") { (l, n) -> "$l${own(n)}${n.config.getOrNull(SemanticsProperties.Selected)}${n.config.getOrNull(SemanticsProperties.ToggleableState)}${n.config.getOrNull(SemanticsProperties.StateDescription)}${n.config.contains(SemanticsProperties.Disabled)}${n.config.getOrNull(SemanticsProperties.Focused)}${n.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)?.value?.invoke()}${n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.value?.invoke()}${n.config.getOrNull(SemanticsProperties.IsPopup) != null}" } }
        val buttons by lazy {
            val seen = HashMap<Pair<Int, String>, Int>()
            nodes.mapNotNull { (l, n) -> if (!pressable(n)) null else { val name = name(n); val k = l to name; val i = seen.merge(k, 1, Int::plus)!! - 1; Button(name, i, l) to n } }
        }
        fun find(b: Button) = buttons.firstOrNull { it.first == b }?.second
        companion object {
            fun own(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + listOfNotNull(n.config.getOrNull(SemanticsProperties.EditableText)?.text)
            private fun all(x: SemanticsNode): List<String> = own(x) + x.children.flatMap(::all)
            fun name(n: SemanticsNode): String = all(n).filter { it.isNotBlank() }.joinToString(" ").replace('\n', ' ').take(60).ifEmpty { "(${n.config.getOrNull(SemanticsProperties.Role)})" }
            /** Not a text field, not switched off, and not the choice that is chosen already. */
            fun pressable(n: SemanticsNode) = n.config.getOrNull(SemanticsActions.OnClick)?.action != null && !n.config.contains(SemanticsProperties.Disabled) && !n.config.contains(SemanticsActions.SetText) && n.config.getOrNull(SemanticsProperties.Selected) != true
        }
    }

    private fun view(): View = View(ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false).flatMapIndexed { l, r -> buildList { fun visit(n: SemanticsNode) { add(l to n); n.children.forEach(::visit) }; visit(r) } })
    /** Waits until the screen has looked the same for a moment. */
    private fun settled(most: Long = 2_500): View { var last = runCatching { view() }.getOrNull(); var same = System.currentTimeMillis(); val end = same + most
        while (System.currentTimeMillis() < end) { Thread.sleep(40); val v = runCatching { view() }.getOrNull() ?: continue; if (last == null || v.look != last.look || runCatching { ui.stillLoading() }.getOrDefault(true)) { last = v; same = System.currentTimeMillis() } else if (System.currentTimeMillis() - same > 200) return v }
        return last ?: view() }

    @Test fun everythingThatCanBePressed_doesSomething() {
        val range = InstrumentationRegistry.getArguments().getString("buttons"); assumeTrue("only when asked for", range != null)
        val from = range!!.substringBefore('-'); val to = range.substringAfter('-'); val routes = SampleHouse.ROUTES.filter { it.simpleName!!.take(4) in from..to }
        hilt.inject(); val out = File(inst.targetContext.filesDir, "buttons.txt").apply { delete() }; var pressed = 0; var alike = 0; val nothing = ArrayList<String>(); val empty = ArrayList<String>(); val gone = ArrayList<String>(); val outside = sortedSetOf<String>(); var leaving: String? = null
        val ctx = ApplicationProvider.getApplicationContext<Context>(); fun intent(r: KClass<*>) = Intent(ctx, MainActivity::class.java).putExtra("bl_route", r.simpleName).putExtra("bl_args", sample.args(r))
        val guard = object : Instrumentation.ActivityMonitor() { override fun onStartActivity(i: Intent): Instrumentation.ActivityResult? = if (i.isOurs()) null else { leaving = i.action ?: i.component?.className ?: "?"; Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null) } }
        inst.addMonitor(guard)
        // The app starts Android's work scheduler itself; the test application that takes its place doesn't, and "Daily alerts" needs it.
        if (!WorkManager.isInitialized()) WorkManager.initialize(ctx, Configuration.Builder().build())
        try {
            runBlocking { sample.settings(); sample.build(); sample.addCosts() }; var written = sample.changes(); val settings = runBlocking { prefs.current() }.copy(activeProjectId = 0)
            ActivityScenario.launch<MainActivity>(intent(HOME)).use { scenario ->
                fun open(r: KClass<*>): View { if (sample.changes() != written) { runBlocking { sample.remove(); sample.build(); sample.addCosts() }; written = sample.changes() }
                    runBlocking { if (prefs.current().copy(activeProjectId = 0) != settings) sample.settings() }
                    scenario.openAnew(ui, r, sample.args(r)); val v = settled(); written = sample.changes(); return v }
                fun press(v: View, b: Button): Boolean { val a = v.find(b)?.config?.getOrNull(SemanticsActions.OnClick)?.action ?: return false; inst.runOnMainSync { a() }; return true }
                /** Presses [path] one after the other; returns what was seen before and after the last one, or null if it isn't there. */
                fun go(r: KClass<*>, path: List<Button>): Pair<View, View>? { var v = open(r); var old = v; for (b in path) { old = v; leaving = null; if (!press(v, b)) return null
                    val end = System.currentTimeMillis() + 3_000; do { Thread.sleep(40); v = runCatching { view() }.getOrDefault(old) } while (v.look == old.look && leaving == null && System.currentTimeMillis() < end); v = settled() }; return old to v }
                // On a screen that is itself a window over another one, only its own buttons can be reached.
                for (r in routes) {
                    val screen = r.simpleName!!.take(4); val first = open(r)
                    // Every screen has at least a way back. Without one nothing was there to be tested, for example because the phone's screen has gone dark.
                    if (first.buttons.isEmpty()) { empty += "$screen shows nothing to press: ${first.words.take(5)}"; out.appendText("$screen | NOTHING TO PRESS\n"); continue }
                    val kinds = first.buttons.associate { (b, n) -> b to "${n.parent?.id}|${n.size.width}|${n.config.getOrNull(SemanticsProperties.Role)}|" }; val same = HashMap<Pair<String, String>, Int>(); val todo = ArrayDeque(first.buttons.filter { it.first.layer == first.layers }.map { listOf(it.first) }.filter { it.single().name !in TABS || screen in TAB_SCREENS }.take(MOST))
                    while (todo.isNotEmpty()) {
                        val path = todo.removeFirst(); val kind = kinds[path.first()].orEmpty() + path.size
                        // The tenth row of a list that opens the same kind of screen as the first three isn't opened.
                        if (same.any { (k, n) -> k.first == kind && n >= 3 }) { alike++; continue }
                        val what = "$screen " + path.joinToString(" > ") { "'${it.name}'${if (it.number > 0) "#${it.number + 1}" else ""}" }; if (path.any { SKIP.any { s -> s in it.name } }) continue
                        Log.i("BLButtons", what); val seen = go(r, path); pressed++
                        if (seen == null) { gone += what; continue }
                        val (old, now) = seen; val left = leaving
                        val result = when { left != null -> { outside += left; "asks Android: $left" }; now.look == old.look && sample.changes() == written -> { nothing += what; "NOTHING" }; now.words.count { it.isNotBlank() } < 3 && now.buttons.none { it.first.name != "Back" } -> { empty += "$what: ${now.words}"; "EMPTY ${now.words}" }; now.layers > old.layers -> "opens a dialog"; now.look == old.look -> "stored"; else -> "-> ${now.words.firstOrNull { it.length > 2 && it != "Back" }.orEmpty().take(40)}" }
                        out.appendText("$what | $result\n"); if (result.startsWith("->")) same.merge(kind to result, 1, Int::plus)
                        // What a dialog or sheet offers, one level deep.
                        if (path.size == 1 && now.layers > old.layers) now.buttons.map { it.first }.filter { it.layer == now.layers }.take(12).forEach { todo.addFirst(path + it) }
                    }
                }
            }
        } finally { WorkManager.getInstance(ctx).cancelAllWork(); inst.removeMonitor(guard); runBlocking { runCatching { sample.remove() }; sample.settings() } }
        val summary = "$pressed pressed on ${routes.size} screens, $alike more like others in the same list. Asked Android for: $outside\nNOTHING HAPPENS (${nothing.size}):\n${nothing.joinToString("\n")}\nEMPTY SCREEN (${empty.size}):\n${empty.joinToString("\n")}\nNOT FOUND AGAIN (${gone.size}):\n${gone.joinToString("\n")}"
        out.appendText("== $summary\n"); assertTrue(summary, nothing.isEmpty() && empty.isEmpty())
    }

    private companion object {
        val HOME = SampleHouse.ROUTES.first { it.simpleName!!.startsWith("S072") }
        const val MOST = 45
        /** The bar at the bottom is the same everywhere; pressed on these screens only. */
        val TABS = setOf("Home", "Work", "Ledger", "Tools", "More"); val TAB_SCREENS = setOf("S006", "S026", "S246")
        /** Ends the app or restarts it, which would end the test: tested elsewhere. */
        val SKIP = listOf("Restart now", "Load demo project")
    }
}
