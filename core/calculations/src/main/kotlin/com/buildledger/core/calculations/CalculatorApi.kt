package com.buildledger.core.calculations

import com.buildledger.core.model.Money
import java.math.BigDecimal

/*
 * Contract between the calculation engines and the generic calculator UI (feature:calculators, feature:tiles).
 * Every calculator is pure Kotlin: values in, result out, no Android. Quantities use BigDecimal; money uses Money.
 * Results are quantity estimates for planning and billing checks, not structural engineering approvals.
 */

enum class InputKind {
    /** Plain decimal number with a unit suffix. */
    NUMBER,
    /** Length in feet; accepts 10.5, 10'6", 10' 6, 10-6 (feet-inches). See [FeetInches]. */
    LENGTH_FT,
    /** Indian rupee amount (parsed with Money.parse). */
    MONEY,
    /** Percentage 0–100. */
    PERCENT,
    /** Whole number count. */
    COUNT,
    /** One of [InputField.options]; the value is the option key. */
    CHOICE,
}

data class Option(val key: String, val label: String)

data class InputField(
    val key: String,
    val label: String,
    val kind: InputKind,
    val unit: String = "",
    /** Default shown in the field, as exact text. Null means the user must enter it. */
    val default: String? = null,
    val required: Boolean = true,
    val min: BigDecimal? = BigDecimal.ZERO,
    val max: BigDecimal? = null,
    val options: List<Option> = emptyList(),
    val help: String = "",
    /** Inputs sharing a group are laid out side by side in a two-column grid (as in the designs). */
    val group: String = "",
)

data class ResultLine(
    val label: String,
    /** Already formatted for display, e.g. "58 bags", "₹1,82,585", "215 CFT". */
    val value: String,
    val emphasis: Boolean = false,
)

data class CalcResult(
    /** Big dot-matrix figure, e.g. "2,809". */
    val primaryValue: String,
    /** Unit shown next to the primary figure, e.g. "sq ft". */
    val primaryUnit: String,
    /** One-line explanation under the figure, e.g. "Gross 3,120 sq ft − 311 sq ft deductions". */
    val caption: String,
    val lines: List<ResultLine>,
    /** Step-by-step working with the user's numbers substituted. */
    val breakdown: List<String>,
    val warnings: List<String> = emptyList(),
    /** Estimated cost when a rate was given; used for "Save to work account". */
    val cost: Money? = null,
    /** Numeric primary quantity, used for saving as a measurement. */
    val quantity: BigDecimal? = null,
    /** Unit of [quantity] when it differs from [Calculator.resultUnit] (147 volume mode, 150 chosen unit). */
    val quantityUnit: String? = null,
    /** Input values (field key → text) handed to the linked result calculator (116→117, 120→121, 129→130...). */
    val carry: Map<String, String> = emptyMap(),
)

sealed interface CalcOutcome {
    data class Success(val result: CalcResult) : CalcOutcome
    /** Field key → message. Key "_" is a form-level error (e.g. deductions exceed gross area, screen 151). */
    data class Invalid(val errors: Map<String, String>) : CalcOutcome
}

enum class CalculatorCategory(val label: String) {
    PLASTER_MASONRY("Plaster & masonry"), CONCRETE("Concrete & RCC"), STEEL("Steel & BBS"), FINISHING("Paint & finishing"),
    EARTHWORK("Earthwork & site"), WOOD("Woodwork"), SERVICES("Plumbing & electrical"), CONVERTERS("Unit converters"),
    GEOMETRY("Area & geometry"), TILES("Tiles & flooring"), LABOUR("Labour & cost"),
}

interface Calculator {
    /** Stable key stored with saved calculations, e.g. "wall_plaster". Never rename. */
    val key: String
    val title: String
    /** Design screen folder this calculator implements, e.g. "111_wall_plastering_calculator". */
    val screen: String
    val category: CalculatorCategory
    val description: String
    /** Human-readable formula shown in the reference card, e.g. "Net = (L × H) − Openings". */
    val formula: String
    val inputs: List<InputField>
    /** Unit of [CalcResult.quantity], used when saving to a work account ("sq ft", "cu ft", "kg"...). */
    val resultUnit: String

    /** [values] maps field key → raw text as typed. Implementations validate, then compute. */
    fun calculate(values: Map<String, String>): CalcOutcome
}
