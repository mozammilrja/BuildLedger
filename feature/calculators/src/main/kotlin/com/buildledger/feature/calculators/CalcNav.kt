package com.buildledger.feature.calculators

import androidx.navigation.NavController
import com.buildledger.core.calculations.CalcResult
import com.buildledger.core.calculations.Calculator
import com.buildledger.core.calculations.CalculatorRegistry
import com.buildledger.core.calculations.InputKind
import com.buildledger.core.navigation.S106CalculatorsMeasurementHub

/** Navigation helpers shared by the calculator and tile screens. */
object CalcNav {
    /**
     * Opens [calc] (reopening [calculationId] when not 0) with optional [prefill] values. Calculators without a route live
     * in the hub (106): the hub is opened and asked ("key|id|prefill JSON") to show them, prefilled, in its calculator sheet.
     */
    fun open(nav: NavController, calc: Calculator, calculationId: Long = 0, prefill: Map<String, String>? = null) {
        val route = CalcRoutes.route(calc.screen, calculationId)
        if (route == null) {
            val hub = runCatching { nav.getBackStackEntry<S106CalculatorsMeasurementHub>() }.getOrNull()
            if (hub == null) nav.navigate(S106CalculatorsMeasurementHub) { launchSingleTop = true }
            else nav.popBackStack<S106CalculatorsMeasurementHub>(inclusive = false)
            runCatching { nav.getBackStackEntry<S106CalculatorsMeasurementHub>() }.getOrNull()?.savedStateHandle?.set(CalcKeys.OPEN_CALCULATION,
                "${calc.key}|$calculationId|${if (prefill.isNullOrEmpty()) "" else CalcInputs.encode(prefill)}")
            return
        }
        nav.navigate(route)
        if (!prefill.isNullOrEmpty()) nav.currentBackStackEntry?.savedStateHandle?.set(CalcKeys.PREFILL, CalcInputs.encode(prefill))
    }

    fun open(nav: NavController, calculatorKey: String, calculationId: Long = 0, prefill: Map<String, String>? = null) {
        CalculatorRegistry.byKey(calculatorKey)?.let { open(nav, it, calculationId, prefill) }
    }

    /** Opens a screen and hands it [prefill] through its new back-stack entry. */
    fun navigateWithPrefill(nav: NavController, route: Any, prefill: Map<String, String>) {
        nav.navigate(route)
        if (prefill.isNotEmpty()) nav.currentBackStackEntry?.savedStateHandle?.set(CalcKeys.PREFILL, CalcInputs.encode(prefill))
    }
}

/**
 * Values carried from a calculator to its linked result screen (111→114, 116→117, 120→121, 129→130, 125→126): inputs
 * with the same key and kind (choices only when the target offers the option), plus the computed quantities the source
 * result hands over ([CalcResult.carry]: masonry volume, dry concrete volume, primer / putty / emulsion).
 */
fun carryOver(from: Calculator, to: Calculator, values: Map<String, String>, result: CalcResult?): Map<String, String> = buildMap {
    val target = to.inputs.associateBy { it.key }
    // 125 → 126: the stirrup bar is a different bar from the main bars, so only rates carry across (stirrups stay 8 mm).
    val ratesOnly = from.key == "steel_bbs" && to.key == "stirrups"
    from.inputs.forEach { f ->
        val t = target[f.key] ?: return@forEach
        val v = values[f.key]?.takeIf { it.isNotBlank() } ?: return@forEach
        if (t.kind != f.kind || t.unit != f.unit || t.kind == InputKind.LENGTH_FT) return@forEach
        if (ratesOnly && t.kind != InputKind.MONEY) return@forEach
        if (t.kind == InputKind.CHOICE && t.options.none { it.key == v }) return@forEach
        put(f.key, v)
    }
    result?.carry?.forEach { (k, v) -> if (k in target && v.isNotBlank()) put(k, v) }
    val quantity = result?.quantity
    if (quantity != null && quantity.signum() > 0 && from.key == "wall_plaster" && to.key == "plaster_mortar") put("area", quantity.plain(2))
    values[CalcInputs.ROOM_ID]?.let { put(CalcInputs.ROOM_ID, it) }
    values[CalcInputs.ROOM_NAME]?.let { put(CalcInputs.ROOM_NAME, it) }
}

/** Linked result screens the designs open from a calculator. */
val LINKED_RESULTS: Map<String, String> = mapOf(
    "wall_plaster" to "plaster_mortar", "brickwork" to "brick_mortar", "concrete_slab" to "concrete_mix", "paint_putty" to "paint_cost",
    "steel_bbs" to "stirrups",
)

/** Footer labels of calculators whose design footer opens the linked result (116, 120, 125, 129). */
val LINKED_ACTIONS: Map<String, String> = mapOf(
    "brickwork" to "View Full Mortar Breakdown", "concrete_slab" to "View Mix & Cost Breakdown",
    "steel_bbs" to "Calculate Stirrups & Rings", "paint_putty" to "View Paint Cost Breakdown",
)
