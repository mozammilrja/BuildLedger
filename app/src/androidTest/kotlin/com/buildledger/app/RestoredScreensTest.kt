package com.buildledger.app

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject
import kotlin.reflect.KClass

/**
 * Android closes an app in the background when it needs the memory and rebuilds its screen when the person comes back. Every screen has to be as it was then, with
 * everything typed so far, and a window that was open has to be open. Up to 2.0.0 some forms came back empty, and some with today's date in place of the record's.
 *
 * Without arguments: the forms that change something recorded. All screens: `-e restored S006-S292`. What opens from a screen, with fields in it: `-e opened S031-S036`.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class RestoredScreensTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var sample: SampleHouse
    private val inst = InstrumentationRegistry.getInstrumentation(); private val ctx = ApplicationProvider.getApplicationContext<Context>()

    private fun name(n: SemanticsNode): String = (n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }).orEmpty().ifEmpty { n.children.firstNotNullOfOrNull { name(it).ifEmpty { null } }.orEmpty() }
    /** Only the window in front. Behind it a long list begins at the top again, because its rows are loaded after its position is put back; the screens by themselves are compared as a whole. */
    private var front = false
    private fun all(): List<SemanticsNode> = ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false).let { if (front) it.takeLast(1) else it }.flatMap { r -> buildList {
        // A long list prepares the rows at its edge or not, as it finds time: only what is wholly on the screen counts there. In a form everything counts.
        fun visit(n: SemanticsNode, list: Boolean) { if (list && n.boundsInRoot.height < n.size.height - 1) return; add(n); n.children.forEach { visit(it, list || n.config.contains(SemanticsActions.ScrollToIndex)) } }; visit(r, false) } }
    /** What can be seen: texts, entries, what is chosen and switched on. */
    private fun look() = all().flatMap { n -> n.config.run { getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + listOfNotNull(getOrNull(SemanticsProperties.EditableText)?.let { "field: ${it.text}" }, if (getOrNull(SemanticsProperties.Selected) == true) "chosen: ${name(n)}" else null, getOrNull(SemanticsProperties.ToggleableState)?.let { "$it: ${name(n)}" }) } }
    private fun fields() = all().filter { n -> n.config.getOrNull(SemanticsActions.SetText) != null && !n.config.contains(SemanticsProperties.Disabled) && !n.config.contains(SemanticsProperties.Password) }
    private fun buttons() = all().filter { n -> n.config.getOrNull(SemanticsActions.OnClick)?.action != null && !n.config.contains(SemanticsProperties.Disabled) && !n.config.contains(SemanticsActions.SetText) && n.config.getOrNull(SemanticsProperties.Selected) != true }
    private fun settled(): List<String> { var last = runCatching { look() }.getOrDefault(emptyList()); var since = System.currentTimeMillis(); val end = since + 5_000
        while (System.currentTimeMillis() < end) { Thread.sleep(50); val now = runCatching { look() }.getOrNull() ?: continue; if (now != last || now.isEmpty() || now.any { "Building report" in it || "Rendering" in it || "Loading" in it }) { last = now; since = System.currentTimeMillis() } else if (System.currentTimeMillis() - since > 300) return now }
        return last }
    /** Without the question before everything is deleted (259): the word that confirms it has to be typed again, on purpose. */
    private fun routes(range: String) = SampleHouse.ROUTES.filter { it.simpleName!!.take(4).let { n -> n in range.substringBefore('-')..range.substringAfter('-') && n != "S259" } }

    /**
     * The same as closing the process: first the screen is saved, then everything else is thrown away. What was saved goes through a parcel, as it does on its way
     * to Android and back, so anything that can't make that journey fails here.
     */
    private val closing = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityPostSaveInstanceState(activity: Activity, outState: Bundle) {
            val bytes = Parcel.obtain().run { try { writeBundle(outState); marshall() } finally { recycle() } }
            val back = Parcel.obtain().run { try { unmarshall(bytes, 0, bytes.size); setDataPosition(0); readBundle(activity.classLoader)!! } finally { recycle() } }
            outState.clear(); outState.putAll(back); (activity as MainActivity).viewModelStore.clear()
        }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    /** Types something into every field, as if the phone had rung in the middle of it, lets Android close the app, and says what is different afterwards. */
    private fun interrupted(scenario: ActivityScenario<MainActivity>, window: Boolean = false): String? {
        front = ui.onAllNodes(isRoot()).fetchSemanticsNodes().size > 1 && window; val typed = fields(); inst.runOnMainSync { typed.forEach { n -> val old = n.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty(); n.config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(if (old.isEmpty()) "7" else old + "7")) } }
        val before = settled(); val old = StringBuilder()
        scenario.onActivity { it.application.registerActivityLifecycleCallbacks(closing); old.append(System.identityHashCode(it)); it.recreate() }
        val end = System.currentTimeMillis() + 5_000; var same = true; while (same && System.currentTimeMillis() < end) { Thread.sleep(30); scenario.onActivity { same = System.identityHashCode(it).toString() == "$old" } }
        scenario.onActivity { it.application.unregisterActivityLifecycleCallbacks(closing) }; val after = settled(); front = false
        // The last line of 079 stands exactly at the lower edge, wholly visible at one time and by a hair not at the other.
        if ((before - after.toSet() + (after - before.toSet())).all { it.startsWith("Nothing here is corrected automatically") } && before.isNotEmpty()) return null
        if (before.isEmpty()) return "nothing was on the screen, so nothing was tested"
        return if (before == after) null else "was ${(before - after.toSet()).take(6)}, is ${(after - before.toSet()).take(6)}"
    }

    @Test fun afterAndroidClosedTheApp_everyScreenIsAsItWas() {
        val range = InstrumentationRegistry.getArguments().getString("restored"); val routes = if (range != null) routes(range) else SampleHouse.ROUTES.filter { it.simpleName!!.take(4) in FORMS }; val wrong = ArrayList<String>(); hilt.inject()
        try {
            runBlocking { sample.build(); sample.addCosts() }
            // Started without a route: a rebuilt activity gets this first request again and must not open anything by itself.
            ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java)).use { scenario ->
                for (r in routes) { scenario.openAnew(ui, r, sample.args(r)); settled(); interrupted(scenario)?.let { wrong += "${r.simpleName}: $it" } }
            }
        } finally { runBlocking { sample.remove() } }
        assertTrue("${wrong.size} of ${routes.size} screens came back different:\n${wrong.joinToString("\n")}", wrong.isEmpty())
    }

    @Test fun afterAndroidClosedTheApp_whatWasOpenedIsStillOpen() {
        val range = InstrumentationRegistry.getArguments().getString("opened"); assumeTrue("only when asked for", range != null); val wrong = ArrayList<String>(); var tried = 0; hilt.inject()
        // Cameras, file pickers and other apps are answered with "cancelled".
        val guard = object : Instrumentation.ActivityMonitor() { override fun onStartActivity(i: Intent) = if (i.component?.className == MainActivity::class.java.name) null else Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null) }
        inst.addMonitor(guard)
        try {
            runBlocking { sample.build(); sample.addCosts() }; var written = sample.changes()
            ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java)).use { scenario ->
                fun open(r: KClass<*>) { if (sample.changes() != written) { runBlocking { sample.remove(); sample.build(); sample.addCosts() } }; runBlocking { sample.settings() }
                    scenario.openAnew(ui, r, sample.args(r)); settled(); written = sample.changes() }
                for (r in routes(range!!)) { open(r); val names = buttons().map(::name); val seen = HashMap<String, Int>()
                    for ((i, name) in names.withIndex()) { if (name in LEAVE || i > 40) continue
                        // In a list of alike rows the first two are enough.
                        if (i > 0) open(r); val b = buttons().getOrNull(i) ?: continue; val kind = "${b.parent?.id}|${b.size}|${b.config.getOrNull(SemanticsProperties.Role)}"; if (seen.merge(kind, 1, Int::plus)!! > 2 && b.size.width > b.size.height * 3) continue
                        val was = fields().size; inst.runOnMainSync { b.config[SemanticsActions.OnClick].action!!() }; Thread.sleep(120); settled(); if (fields().size <= was) continue
                        tried++; Log.i("BLRestored", "${r.simpleName} '$name'"); interrupted(scenario, window = true)?.let { wrong += "${r.simpleName!!.take(4)} '$name': $it" } } }
            }
        } finally { inst.removeMonitor(guard); runBlocking { sample.remove(); sample.settings() } }
        assertTrue("$tried opened, ${wrong.size} came back different:\n${wrong.joinToString("\n")}", wrong.isEmpty() && tried > 0); Log.i("BLRestored", "$tried opened from $range")
    }

    private companion object { val FORMS = setOf("S013", "S018", "S020", "S023", "S040", "S043", "S049", "S059", "S065", "S074", "S093", "S099", "S172", "S186", "S188", "S199", "S204", "S250", "S274", "S281", "S294")
        val LEAVE = setOf("Back", "Home", "Work", "Ledger", "Tools", "More", "Quick add", "Restart now", "Load demo project") }
}
