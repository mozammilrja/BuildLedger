package com.buildledger.feature.calculators

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildledger.core.calculations.CalcOutcome
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.navigation.S148EngineeringFormulaReference
import com.buildledger.core.navigation.S172AddTileRoomEntry
import com.buildledger.core.ui.CalculatorForm
import java.math.BigDecimal

/** Shared top bar actions and sheets for the compact calculator layouts (147, 168). */
@Composable
private fun CompactFrame(
    nav: NavController, key: String, calculationId: Long, title: (CalcScreenState) -> String, subtitle: (CalcScreenState) -> String,
    bottom: (@Composable (CalculatorViewModel, CalcScreenState, CalcUi) -> Unit)?, body: @Composable (CalculatorViewModel, CalcScreenState, CalcUi) -> Unit,
) {
    val vm = hiltViewModel<CalculatorViewModel, CalculatorViewModel.Factory>(key = "calc:$key:$calculationId", creationCallback = { it.create(key, calculationId) })
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val ui = rememberCalcUi(vm, snack)
    BridgeEntryValues(vm)
    BlScreen(title(s), loading = !s.loaded, subtitle = subtitle(s), onBack = { nav.popBackStack() }, snackbar = snack,
        actions = {
            BlIconButton("share", "Share calculation") { ui.sheet = CalcSheet.SHARE }
            BlIconButton("functions", "Formula reference") { nav.navigate(S148EngineeringFormulaReference) }
        },
        bottomBar = bottom?.let { b -> { b(vm, s, ui) } }) {
        if (s.loaded) body(vm, s, ui)
    }
    CalcSheets(nav, vm, s, ui, onDeleted = { nav.popBackStack() })
}

@Composable
private fun SavedActions(vm: CalculatorViewModel, s: CalcScreenState, ui: CalcUi) {
    if (s.saved.id > 0) BlBadge("SAVED • ${s.saved.title}", tone = BadgeTone.SUCCESS, icon = "bookmark")
    Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlButton(if (s.saved.id > 0) "Update" else "Save", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "bookmark", height = 40.dp) { openSave(vm, s, ui) }
        if (s.saved.id > 0) {
            BlButton("Duplicate", Modifier.weight(1f), style = BlButtonStyle.OUTLINED, icon = "content_copy", height = 40.dp) { openSave(vm, s, ui, copy = true) }
            BlButton("Delete", Modifier.weight(1f), style = BlButtonStyle.OUTLINED, icon = "delete", height = 40.dp) { ui.sheet = CalcSheet.DELETE }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 147 — Quick dimension pad (compact table as designed)

private const val LINES = 6
private fun labelKey(i: Int) = "${CalcInputs.META}label$i"

/**
 * 147 — Rows of label, L and H (D in volume mode, Nos optional) with each row's area and the subtotal, as in the design.
 * Values are the dimension-sheet calculator's inputs (labels are stored with them but ignored by the formula).
 */
@Composable
fun DimensionPadScreen(nav: NavController, calculationId: Long) = CompactFrame(nav, "dimension_sheet", calculationId,
    title = { "Quick dimension pad" }, subtitle = { s -> s.saved.title.ifBlank { "Rapid site measurement" } },
    bottom = { vm, s, _ -> BlButton("Save Measurement", Modifier.fillMaxWidth()) { saveToAccount(nav, vm, s) } },
) { vm, s, ui ->
    val c = BlTheme.colors
    val volume = s.values["mode"] == "volume"
    var counts by rememberSaveable { mutableStateOf((1..LINES).any { !s.values["n$it"].isNullOrBlank() }) }
    val filled = (1..LINES).filter { i -> !s.values["l$i"].isNullOrBlank() || !s.values["b$i"].isNullOrBlank() || !s.values[labelKey(i)].isNullOrBlank() || s.calculator.inputs.any { it.key == "l$i" && it.default != null } }
    var shown by rememberSaveable { mutableStateOf(maxOf(filled.maxOrNull() ?: 0, 2)) }
    val errors = (s.outcome as? CalcOutcome.Invalid)?.errors.orEmpty()
    // Blank fields use the calculator's defaults (as the formula does), so rows and subtotal always agree.
    val defaults = s.calculator.inputs.associate { it.key to it.default }
    val u = if (s.unit == LengthUnit.METRES) "m" else "ft"
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(BlSpace.xs), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
        BlChip("Area", !volume) { vm.set("mode", "area") }
        BlChip("Volume", volume) { vm.set("mode", "volume") }
        BlChip("Nos", counts) { counts = !counts }
    }
    BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.xs) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlText("Label", BlTheme.type.labelMd, Modifier.weight(1.1f), color = c.onSurfaceSecondary)
            BlText("L ($u)", BlTheme.type.labelMd, Modifier.weight(1f), color = c.onSurfaceSecondary)
            BlText(if (volume) "B ($u)" else "H ($u)", BlTheme.type.labelMd, Modifier.weight(1f), color = c.onSurfaceSecondary)
            if (volume) BlText("D ($u)", BlTheme.type.labelMd, Modifier.weight(1f), color = c.onSurfaceSecondary)
            if (counts) BlText("Nos", BlTheme.type.labelMd, Modifier.weight(0.7f), color = c.onSurfaceSecondary)
            BlText(if (volume) "Vol" else "Area", BlTheme.type.labelMd, Modifier.weight(0.9f), color = c.onSurfaceSecondary)
        }
        for (i in 1..shown) {
            val area = lineQuantity(CalcInputs.engineValues(s.calculator, s.values), i, volume, defaults)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                BlTextField(s.values[labelKey(i)] ?: if (i == 1 && filled.isEmpty()) "" else "", { vm.set(labelKey(i), it) }, Modifier.weight(1.1f), description = "Name of line $i",
                    placeholder = listOf("North", "East", "South", "West", "Ceiling", "Floor").getOrElse(i - 1) { "Line $i" })
                BlTextField(s.values["l$i"].orEmpty(), { vm.set("l$i", it) }, Modifier.weight(1f), description = "Length, line $i", style = FieldStyle.MONO, placeholder = defaults["l$i"] ?: "0", placeholderInUse = defaults["l$i"] != null, error = errors["l$i"]?.let { "!" })
                BlTextField(s.values["b$i"].orEmpty(), { vm.set("b$i", it) }, Modifier.weight(1f), description = "Breadth or height, line $i", style = FieldStyle.MONO, placeholder = defaults["b$i"] ?: "0", placeholderInUse = defaults["b$i"] != null, error = errors["b$i"]?.let { "!" })
                if (volume) BlTextField(s.values["d$i"].orEmpty(), { vm.set("d$i", it) }, Modifier.weight(1f), description = "Depth, line $i", style = FieldStyle.MONO, placeholder = "0", error = errors["d$i"]?.let { "!" })
                if (counts) BlTextField(s.values["n$i"].orEmpty(), { vm.set("n$i", it) }, Modifier.weight(0.7f), description = "Number, line $i", style = FieldStyle.MONO, keyboardType = KeyboardType.Number, placeholder = "1")
                BlText(area?.let { IndianFormat.quantity(it, 2) } ?: "—", BlTheme.type.monoMd, Modifier.weight(0.9f))
            }
        }
        if (shown < LINES) BlButton("Add line", Modifier.fillMaxWidth(), style = BlButtonStyle.GHOST, icon = "add", height = 36.dp) { shown++ }
        errors.entries.firstOrNull { it.key != "_" }?.let { BlText(it.value, BlTheme.type.bodySm, color = c.error) }
    }
    BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BlText("Subtotal", BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm))
            BlText("${s.result?.primaryValue ?: "0"} ${if (volume) "cu ft" else "sq ft"}", BlTheme.type.displayMdMobile)
        }
        errors["_"]?.let { BlText(it, BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
    }
    SavedActions(vm, s, ui)
    BlText("Lengths accept feet-inches such as 10'6\". Save Measurement adds the subtotal to a work account (149).", BlTheme.type.bodySm, color = c.onSurfaceMuted)
}

/** Quantity of one dimension-pad line as typed (feet or feet-inches), or null when incomplete. */
internal fun lineQuantity(values: Map<String, String>, i: Int, volume: Boolean, defaults: Map<String, String?> = emptyMap()): BigDecimal? {
    fun len(k: String) = (values[k]?.takeIf { it.isNotBlank() } ?: defaults[k])?.let { com.buildledger.core.calculations.FeetInches.parse(it) }
    val l = len("l$i") ?: return null; val b = len("b$i") ?: return null
    val d = if (volume) (len("d$i") ?: return null) else BigDecimal.ONE
    val n = values["n$i"]?.takeIf { it.isNotBlank() }?.toBigDecimalOrNull() ?: BigDecimal.ONE
    return l * b * d * n
}

// ---------------------------------------------------------------------------------------------------------------------
// 168 — Tiling cost breakdown (compact summary as designed)

/** 168 — Total tiling budget and its three parts, as designed; the inputs are one tap away (Adjust inputs). */
@Composable
fun TileCostSummaryScreen(nav: NavController, calculationId: Long) = CompactFrame(nav, "tile_cost", calculationId,
    title = { "Tiling cost breakdown" },
    subtitle = { s -> listOfNotNull(s.values["area"]?.takeIf { it.isNotBlank() }?.let { "$it sq ft" } ?: "1,204 sq ft", s.projectName.ifBlank { null }).joinToString(" • ") },
    bottom = null,
) { vm, s, ui ->
    val c = BlTheme.colors
    var editing by rememberSaveable { mutableStateOf(false) }
    val r = s.shown ?: s.result
    BlCard(Modifier.fillMaxWidth()) {
        BlOverline("Total tiling budget")
        BlText(r?.primaryValue ?: "—", BlTheme.type.displayLgMobile)
        if (r == null) BlText("Check the inputs below", BlTheme.type.bodySm, color = c.error)
    }
    if (r != null) BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.xs) {
        r.lines.forEach { BlKeyValue(it.label, it.value) }
    }
    BlButton(if (editing) "Hide inputs" else "Adjust inputs", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "tune") { editing = !editing }
    if (editing) {
        CalculatorForm(s.display, s.values, vm::set, (s.outcome as? CalcOutcome.Invalid))
        BlDivider()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlButton("Add to Tile Schedule", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, height = 40.dp, horizontalPadding = 8.dp) {
            CalcNav.navigateWithPrefill(nav, S172AddTileRoomEntry(0), tileSchedulePrefill(s.calculator, s.values, s.result))
        }
        BlButton("Save to account", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, height = 40.dp) { saveToAccount(nav, vm, s) }
    }
    SavedActions(vm, s, ui)
    BlText("A planning estimate — not recorded as an expense or purchase.", BlTheme.type.bodySm, color = c.onSurfaceMuted)
}
