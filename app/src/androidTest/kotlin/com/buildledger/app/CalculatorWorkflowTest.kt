package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.calculations.CalcOutcome
import com.buildledger.core.calculations.CalcResult
import com.buildledger.core.calculations.Calculator
import com.buildledger.core.calculations.CalculatorRegistry
import com.buildledger.core.calculations.InputKind
import com.buildledger.core.data.prefs.AppPreferences
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.feature.calculators.CalcRoutes
import com.buildledger.feature.calculators.LengthUnit
import com.buildledger.feature.calculators.WastageDefaults
import com.buildledger.feature.calculators.initialValues
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/**
 * All 50 calculators through their real screens, as a user does it: the example values give the engine's result, a changed
 * input gives the new result, an unusable value is refused, and the calculation can be saved and opened again.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class CalculatorWorkflowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var site: SiteRepository
    @Inject lateinit var prefs: UserPreferencesRepository
    /** The expected figures are in feet and CFT, so these are the units, whatever was chosen before. */
    @Before fun setUp(): Unit = runBlocking { hilt.inject(); val new = AppPreferences(); prefs.setLengthUnit(new.lengthUnit); prefs.setBulkUnit(new.bulkUnit) }

    private fun shown(m: SemanticsMatcher) = ui.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun await(what: String, check: () -> Boolean) {
        try { ui.waitUntil(6_000) { check() } } catch (e: Throwable) {
            val texts = ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false)
                .map { n -> n.config[SemanticsProperties.Text].joinToString { it.text } }
            throw AssertionError("not shown: $what; on screen: ${texts.takeLast(12)}", e)
        }
    }
    private fun click(text: String) {
        val m = hasText(text) and hasClickAction()
        await("button $text") { ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        val all = ui.onAllNodes(m); val last = all[all.fetchSemanticsNodes().lastIndex]
        runCatching { last.performScrollTo() }
        last.performSemanticsAction(SemanticsActions.OnClick)
    }

    /** The figure, its caption and every result line are on the screen. */
    private fun awaitResult(calc: Calculator, r: CalcResult, step: String) {
        if (calc.key == "dimension_sheet") return await("$step ${r.primaryValue}") { shown(hasText("${r.primaryValue} ${r.primaryUnit}")) }
        await("$step ${r.primaryValue}") { shown(hasText(r.primaryValue)) }
        if (calc.key != "tile_cost" && r.caption.isNotBlank()) await("$step ${r.caption}") { shown(hasText(r.caption)) }
        r.lines.forEach { l -> await("$step ${l.label} ${l.value}") { shown(hasText(l.value)) } }
    }

    private fun launch(route: String, args: String = "{}") = ActivityScenario.launch<MainActivity>(
        Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java).putExtra("bl_route", route).putExtra("bl_args", args))

    /** Opens the calculator the way the app offers it: its own screen, a hub row, or a "Related calculators" chip. */
    private fun open(calc: Calculator): ActivityScenario<MainActivity> = when {
        CalcRoutes.route(calc.screen) != null -> launch("S" + calc.screen.take(3))
        calc.key == "labour_wage" -> launch("S106").also { click("Labour wages") }
        calc.key == "equipment_rental" -> launch("S106").also { click("Equipment rental & transport") }
        else -> launch("S" + CalculatorRegistry.byCategory(calc.category).first { CalcRoutes.route(it.screen) != null }.screen.take(3)).also { click(calc.title) }
    }

    private fun ok(calc: Calculator, values: Map<String, String>) = (calc.calculate(values) as? CalcOutcome.Success)?.result

    private fun workflow(calc: Calculator) {
        // Untouched fields use the calculator's example values; wastage fields start from the saved wastage defaults (154).
        val typed = runBlocking { prefs.current() }.let { p -> initialValues(calc, emptyList(), WastageDefaults.decode(p.wastageDefaultsJson), LengthUnit.FEET_INCHES) }.toMutableMap()
        open(calc).use {
            // Fields without an example value are filled in first.
            if (calc.key == "tile_cost") click("Adjust inputs")
            fun field(key: String): SemanticsMatcher = hasSetTextAction() and hasContentDescription(calc.inputs.first { it.key == key }.label)
            fun type(key: String, value: String) {
                typed[key] = value
                if (calc.key == "dimension_sheet") { ui.onAllNodes(hasSetTextAction())[if (key == "l1") 1 else 2].performTextReplacement(value); return }
                await("field $key") { shown(field(key)) }
                ui.onNode(field(key)).performTextReplacement(value)
            }
            if (calc.key == "dimension_sheet") await("rows") { shown(hasSetTextAction()) }
            calc.inputs.filter { it.default == null && it.required && it.kind != InputKind.CHOICE }.forEach { type(it.key, "10") }
            val first = ok(calc, typed) ?: throw AssertionError("example values give no result: ${calc.calculate(typed)}")
            awaitResult(calc, first, "example")

            // A changed input changes the result.
            val numeric = calc.inputs.filter { it.kind != InputKind.CHOICE && calc.inputs.count { o -> o.label == it.label } == 1 }
            val (key, value) = (if (calc.key == "dimension_sheet") numeric.filter { it.key == "l1" } else numeric)
                .flatMap { f -> listOf("7", "12", "23", "2", "120", "1500").map { f.key to it } }
                .firstOrNull { (k, v) -> ok(calc, typed + (k to v))?.let { r -> r.primaryValue != first.primaryValue || r.caption != first.caption } == true } ?: throw AssertionError("no input changes the result")
            val before = typed[key].orEmpty()
            type(key, value)
            val changed = ok(calc, typed)!!
            awaitResult(calc, changed, "after $key=$value")

            // Something that isn't a number is refused with the engine's message, and no figure is left standing.
            val errors = (calc.calculate(typed + (key to "abc")) as? CalcOutcome.Invalid)?.errors ?: throw AssertionError("abc accepted for $key")
            type(key, "abc")
            await("message ${errors.values.first()}") { shown(hasText(errors.values.first())) }
            if (calc.key != "dimension_sheet") assertTrue("old figure still shown", ui.onAllNodes(hasText(changed.caption), useUnmergedTree = true).fetchSemanticsNodes().isEmpty() || changed.caption.isBlank())
            type(key, value)
            awaitResult(calc, changed, "corrected $before→$value")

            click("Save"); await("save dialog") { shown(hasText("Save calculation")) }; click("Save")
            await("saved") { runBlocking { site.observeCalculations().first().any { it.calculatorKey == calc.key } } }
        }
        val saved = runBlocking { site.observeCalculations().first().first { it.calculatorKey == calc.key } }
        try {
            val expected = ok(calc, typed)!!
            assertEquals("${expected.primaryValue} ${expected.primaryUnit}".trim(), saved.primaryResult)
            if (CalcRoutes.route(calc.screen) != null) launch("S" + calc.screen.take(3), "{\"calculationId\":${saved.id}}").use { awaitResult(calc, expected, "reopened") }
        } finally { runBlocking { site.deleteCalculation(saved) } }
    }

    private fun run(calcs: List<Calculator>) {
        val failures = calcs.mapNotNull { c -> runCatching { workflow(c) }.exceptionOrNull()?.let { "${c.key}: ${it.message?.take(300)}" } }
        assertEquals("", failures.joinToString("\n"))
    }

    /** Whoever is told to correct a value and does so can share at once. Until 2.1.4 sharing waited until the message had gone, up to four seconds, and the button seemed dead. */
    @Test fun sharingDoesNotWait_forTheMessageBefore() {
        val calc = CalculatorRegistry.all.first { CalcRoutes.route(it.screen) != null && it.inputs.none { i -> i.default == null && i.required && i.kind != InputKind.CHOICE } }
        val example = runBlocking { prefs.current() }.let { p -> initialValues(calc, emptyList(), WastageDefaults.decode(p.wastageDefaultsJson), LengthUnit.FEET_INCHES) }
        // A value that gives another result than the example, so that one can see when it is there.
        val (key, value) = calc.inputs.filter { it.kind != InputKind.CHOICE && calc.inputs.count { o -> o.label == it.label } == 1 }.flatMap { f -> listOf("7", "12", "23", "120").map { f to it } }.first { (f, v) -> ok(calc, example + (f.key to v))?.let { it.primaryValue != ok(calc, example)?.primaryValue } == true }
        val asked = java.util.concurrent.atomic.AtomicInteger(); val inst = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val other = object : android.app.Instrumentation.ActivityMonitor() { override fun onStartActivity(i: Intent) = if (i.isOurs()) null else { asked.incrementAndGet(); android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_CANCELED, null) } }
        inst.addMonitor(other); try { open(calc).use {
            val field = hasSetTextAction() and hasContentDescription(key.label); val icon = hasContentDescription("Share calculation") and hasClickAction()
            fun share() { await("the share button") { shown(icon) }; ui.onAllNodes(icon)[0].performSemanticsAction(SemanticsActions.OnClick); click("Share as text") }
            await("the field") { shown(field) }; ui.onNode(field).performTextReplacement("abc"); share(); await("the message") { shown(hasText("Fix the highlighted values before sharing")) }; assertEquals(0, asked.get())
            ui.onNode(field).performTextReplacement(value); awaitResult(calc, ok(calc, example + (key.key to value))!!, "corrected")
            assertTrue("the message is still there", shown(hasText("Fix the highlighted values before sharing"))); val from = ui.mainClock.currentTime; share(); await("Android's own list of apps") { asked.get() == 1 }
            assertTrue("it took ${ui.mainClock.currentTime - from} ms", ui.mainClock.currentTime - from < 2_000) } } finally { inst.removeMonitor(other) }
    }

    @Test fun there_are50() = assertEquals(50, CalculatorRegistry.all.size)
    @Test fun calculators_01to17() = run(CalculatorRegistry.all.subList(0, 17))
    @Test fun calculators_18to34() = run(CalculatorRegistry.all.subList(17, 34))
    @Test fun calculators_35to50() = run(CalculatorRegistry.all.subList(34, 50))
}
