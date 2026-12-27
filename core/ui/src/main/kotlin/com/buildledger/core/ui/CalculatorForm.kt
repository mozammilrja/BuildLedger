package com.buildledger.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.buildledger.core.calculations.CalcOutcome
import com.buildledger.core.calculations.CalcResult
import com.buildledger.core.calculations.Calculator
import com.buildledger.core.calculations.InputField
import com.buildledger.core.calculations.InputKind
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle

/**
 * Calculator body shared by every calculator screen (111–168): reference card with the formula, two-column input grid
 * (inputs with the same [InputField.group] sit side by side), and the result card (calculator-result-card spec).
 * Pure UI: values in, events out. The calculation itself runs in the ViewModel via the core:calculations engine.
 */
@Composable
fun CalculatorForm(
    calculator: Calculator,
    values: Map<String, String>,
    onValue: (String, String) -> Unit,
    outcome: CalcOutcome?,
    modifier: Modifier = Modifier,
    referenceLabel: String = "Geometric reference",
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BlSpace.lg)) {
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BlOverline(referenceLabel, Modifier.weight(1f))
            }
            CalcDiagram(calculator.category)
            BlText(calculator.formula, BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
        }
        val errors = (outcome as? CalcOutcome.Invalid)?.errors.orEmpty()
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
            groupInputs(calculator.inputs).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    row.forEach { f -> CalcInput(f, values[f.key].orEmpty(), { onValue(f.key, it) }, errors[f.key], Modifier.weight(1f)) }
                    if (row.size == 1 && row.single().group.isNotEmpty()) Spacer(Modifier.weight(1f))
                }
            }
        }
        errors["_"]?.let { BlAlertBanner("Check the measurements", it, tone = BadgeTone.ERROR, icon = "error") }
        (outcome as? CalcOutcome.Success)?.result?.let { CalcResultCard(it) }
    }
}

/** Inputs sharing a non-empty group are laid out in pairs; others take the full width. */
fun groupInputs(inputs: List<InputField>): List<List<InputField>> {
    val rows = mutableListOf<List<InputField>>()
    var i = 0
    while (i < inputs.size) {
        val f = inputs[i]
        val next = inputs.getOrNull(i + 1)
        if (f.group.isNotEmpty() && next != null && next.group == f.group) { rows += listOf(f, next); i += 2 } else { rows += listOf(f); i++ }
    }
    return rows
}

@Composable
private fun CalcInput(f: InputField, value: String, onChange: (String) -> Unit, error: String?, modifier: Modifier) {
    if (f.kind == InputKind.CHOICE) {
        // An untouched choice shows the default the calculation is already using, never a bare "Select".
        val selected = f.options.firstOrNull { it.key == value } ?: f.options.firstOrNull { it.key == f.default }
        BlDropdown(f.options, selected, { it.label }, { onChange(it.key) }, modifier, fieldLabel = f.label, required = f.required, error = error)
        return
    }
    val keyboard = when (f.kind) { InputKind.LENGTH_FT -> KeyboardType.Text; InputKind.COUNT -> KeyboardType.Number; else -> KeyboardType.Decimal }
    BlTextField(value, onChange, modifier, label = f.label, required = f.required, placeholder = f.default ?: if (f.kind == InputKind.LENGTH_FT) "e.g. 10'6\"" else "",
        suffix = f.unit.ifBlank { null }, style = FieldStyle.MONO, keyboardType = keyboard, error = error, placeholderInUse = f.default != null)
}

/** Result card: overline + OFFLINE badge, dot-matrix figure with unit, mono caption, label/value rows, warnings, working. */
@Composable
fun CalcResultCard(r: CalcResult, modifier: Modifier = Modifier, title: String = "Calculated result") {
    val c = BlTheme.colors
    BlCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) { BlOverline(title, Modifier.weight(1f).padding(end = BlSpace.sm)); BlBadge("OFFLINE") }
        Row {
            BlText(r.primaryValue, BlTheme.type.displayLgMobile, Modifier.alignByBaseline())
            Spacer(Modifier.width(BlSpace.sm))
            BlText(r.primaryUnit, BlTheme.type.bodyMd, color = c.onSurfaceSecondary, modifier = Modifier.alignByBaseline())
        }
        if (r.caption.isNotBlank()) BlText(r.caption, BlTheme.type.monoSm, color = c.onSurfaceSecondary)
        if (r.lines.isNotEmpty()) {
            BlDivider()
            r.lines.forEachIndexed { i, l ->
                BlKeyValue(l.label, l.value, emphasis = l.emphasis)
                if (i < r.lines.lastIndex) BlDivider()
            }
        }
        r.warnings.forEach { BlText("• $it", BlTheme.type.bodySm, color = c.warning) }
        if (r.breakdown.isNotEmpty()) {
            BlDivider()
            BlText("Working", BlTheme.type.titleSm, color = c.onSurfaceSecondary)
            r.breakdown.forEach { BlText(it, BlTheme.type.monoSm, color = c.onSurfaceSecondary) }
        }
        BlText("Quantity estimate for planning and billing checks — not a structural design approval.", BlTheme.type.bodySm, color = c.onSurfaceMuted)
    }
}
