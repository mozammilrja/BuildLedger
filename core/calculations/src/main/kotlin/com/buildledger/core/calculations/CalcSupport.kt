package com.buildledger.core.calculations

import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

/*
 * Shared plumbing for the calculators: decimal helpers, input parsing/validation, display formatting.
 * All arithmetic is BigDecimal; division always goes through [over] (MathContext.DECIMAL64). Rounding happens only
 * when a value is turned into a purchasable quantity (bags, boxes, CFT to order) or formatted for display.
 */

internal val MC: MathContext = MathContext.DECIMAL64

internal fun bd(text: String): BigDecimal = BigDecimal(text)
internal fun bd(value: Int): BigDecimal = BigDecimal.valueOf(value.toLong())
internal fun bd(value: Long): BigDecimal = BigDecimal.valueOf(value)

internal val ZERO: BigDecimal = BigDecimal.ZERO
internal val ONE: BigDecimal = BigDecimal.ONE
internal val TWELVE: BigDecimal = bd(12)
internal val HUNDRED: BigDecimal = bd(100)

/** Division with DECIMAL64 precision. Kotlin's `/` on BigDecimal keeps the dividend's scale, so it is never used here. */
internal infix fun BigDecimal.over(divisor: BigDecimal): BigDecimal = divide(divisor, MC)
internal infix fun BigDecimal.over(divisor: Int): BigDecimal = divide(bd(divisor), MC)

/** Percentage (e.g. 10) → multiplier (1.10). */
internal fun BigDecimal.plusPercent(): BigDecimal = ONE + (this over HUNDRED)
internal fun BigDecimal.percentOf(base: BigDecimal): BigDecimal = base * this over HUNDRED

/**
 * Rounds up to a whole number. Values are first rounded to 10 decimals so that DECIMAL64 noise such as
 * 24.0000000000000001 does not add a whole extra bag or box.
 */
internal fun BigDecimal.ceilWhole(): BigDecimal = setScale(10, RoundingMode.HALF_UP).setScale(0, RoundingMode.CEILING)
internal fun BigDecimal.floorWhole(): BigDecimal = setScale(10, RoundingMode.HALF_UP).setScale(0, RoundingMode.FLOOR)
internal fun BigDecimal.roundWhole(): BigDecimal = setScale(0, RoundingMode.HALF_UP)
internal fun BigDecimal.roundTo(scale: Int): BigDecimal = setScale(scale, RoundingMode.HALF_UP)

/** Rounds [value] up to the next multiple of [step]. */
internal fun ceilToMultiple(value: BigDecimal, step: BigDecimal): BigDecimal = (value over step).ceilWhole() * step

/** Cost of [qty] at [rate], rounded half-up to the whole rupee (all calculator outputs are estimates). */
internal fun cost(rate: Money, qty: BigDecimal): Money =
    Money.ofRupees(rate.toRupees().multiply(qty).setScale(0, RoundingMode.HALF_UP))

/** Square root and arctangent in BigDecimal, so geometry never falls back to Double. */
internal object BigMath {
    val PI: BigDecimal = bd("3.14159265358979323846264338327950288")

    /** The square root rounded like every other result here. Java's own `BigDecimal.sqrt`, which gives the same digits, came to Android with Android 13. */
    fun sqrt(x: BigDecimal, mc: MathContext = MC): BigDecimal {
        require(x.signum() >= 0) { "No square root of a negative number" }; val scale = BigDecimal.ZERO.setScale(x.scale() / 2); if (x.signum() == 0) return scale
        // Read as a whole number of 10^-2k it has more than twice the digits wanted, so its whole root has all of them.
        val k = maxOf(0, mc.precision + 2 - Math.floorDiv(x.precision() - x.scale(), 2)); val shifted = x.scaleByPowerOfTen(2 * k); val n = shifted.toBigInteger()
        var root = BigInteger.ONE.shiftLeft((n.bitLength() + 1) / 2)
        while (true) { val next = root.add(n.divide(root)).shiftRight(1); if (next >= root) break; root = next }
        // A root that doesn't end here gets one more digit that says so: a last half is then rounded the right way.
        val ends = root.multiply(root) == n && shifted.compareTo(BigDecimal(n)) == 0
        val r = (if (ends) BigDecimal(root, k) else BigDecimal(root.multiply(BigInteger.TEN).add(BigInteger.ONE), k + 1)).round(mc)
        return r.stripTrailingZeros().add(scale, MathContext(mc.precision, RoundingMode.UNNECESSARY)) // no more zeros behind the point than Java leaves
    }

    fun hypot(a: BigDecimal, b: BigDecimal): BigDecimal = sqrt(a * a + b * b)

    /** Arctangent in radians for x ≥ 0 (argument reduction + Taylor series). */
    fun atan(x: BigDecimal): BigDecimal {
        require(x.signum() >= 0)
        if (x > ONE) return (PI over 2) - atan(ONE over x)
        // atan(x) = 2·atan(x / (1 + √(1 + x²))), applied twice brings |x| below ~0.2.
        var y = x
        var multiplier = 1
        repeat(2) {
            y = y over (ONE + sqrt(ONE + y * y))
            multiplier *= 2
        }
        var term = y
        var sum = y
        val y2 = y * y
        var n = 1
        while (true) {
            term = (term * y2).negate().round(MC)
            val next = term over (2 * n + 1)
            if (next.abs() < bd("1E-30")) break
            sum += next
            n++
        }
        return (sum * bd(multiplier)).round(MC)
    }

    fun toDegrees(radians: BigDecimal): BigDecimal = radians * bd(180) over PI
}

// ---------------------------------------------------------------------------------------------------------------------
// Input fields

/** An input plus the engine-only rule of whether zero is allowed (InputField.min is inclusive). */
internal class Field(val input: InputField, val positive: Boolean)

internal fun numberField(
    key: String, label: String, unit: String, default: String?,
    positive: Boolean = true, required: Boolean = true, max: BigDecimal? = null,
    help: String = "", group: String = "", kind: InputKind = InputKind.NUMBER, min: BigDecimal = ZERO,
) = Field(InputField(key, label, kind, unit, default, required, min, max, help = help, group = group), positive)

internal fun lengthField(
    key: String, label: String, default: String?, positive: Boolean = true, required: Boolean = true,
    max: BigDecimal? = null, help: String = "", group: String = "",
) = numberField(key, label, "ft", default, positive, required, max, help, group, InputKind.LENGTH_FT)

internal fun percentField(key: String, label: String, default: String?, required: Boolean = true, help: String = "", group: String = "", max: Int = 100) =
    numberField(key, label, "%", default, positive = false, required = required, max = bd(max), help = help, group = group, kind = InputKind.PERCENT)

internal fun moneyField(key: String, label: String, unit: String, default: String?, required: Boolean = false, help: String = "", group: String = "") =
    numberField(key, label, unit, default, positive = false, required = required, help = help, group = group, kind = InputKind.MONEY)

internal fun countField(
    key: String, label: String, default: String?, unit: String = "nos", positive: Boolean = true,
    required: Boolean = true, max: Int? = null, help: String = "", group: String = "",
) = numberField(key, label, unit, default, positive, required, max?.let { bd(it) }, help, group, InputKind.COUNT)

internal fun choiceField(key: String, label: String, options: List<Option>, default: String, unit: String = "", help: String = "", group: String = "") =
    Field(InputField(key, label, InputKind.CHOICE, unit, default, true, null, null, options, help, group), false)

internal fun options(vararg pairs: Pair<String, String>) = pairs.map { Option(it.first, it.second) }

/** Parsed, validated input values. Blank optional fields are absent. */
internal class Params(private val values: Map<String, Any>) {
    fun dec(key: String): BigDecimal = values[key] as BigDecimal
    fun decOrNull(key: String): BigDecimal? = values[key] as BigDecimal?
    fun decOr(key: String, fallback: BigDecimal): BigDecimal = decOrNull(key) ?: fallback
    fun money(key: String): Money? = values[key] as Money?
    fun count(key: String): Int = values[key] as Int
    fun countOrNull(key: String): Int? = values[key] as Int?
    fun choice(key: String): String = values[key] as String
}

internal fun invalid(key: String, message: String): CalcOutcome = CalcOutcome.Invalid(mapOf(key to message))
internal fun ok(result: CalcResult): CalcOutcome = CalcOutcome.Success(result)
internal fun line(label: String, value: String, emphasis: Boolean = false) = ResultLine(label, value, emphasis)

/** Form-level error for screen 151: deductions must stay below the gross area. */
internal fun deductionsError(deductions: BigDecimal, gross: BigDecimal): CalcOutcome =
    invalid("_", "Deductions (${Fmt.sqft(deductions)}) can't exceed the gross wall area (${Fmt.sqft(gross)})")

/**
 * Base for every calculator: parses and validates [fields] (required, number format, negatives, zero, min/max,
 * choice keys), then delegates to [compute] for cross-field checks and the formula itself.
 */
internal abstract class BaseCalculator(
    final override val key: String,
    final override val title: String,
    final override val screen: String,
    final override val category: CalculatorCategory,
    final override val description: String,
    final override val formula: String,
    final override val resultUnit: String,
) : Calculator {
    protected abstract val fields: List<Field>
    final override val inputs: List<InputField> by lazy { fields.map { it.input } }

    protected abstract fun compute(p: Params): CalcOutcome

    final override fun calculate(values: Map<String, String>): CalcOutcome {
        val errors = LinkedHashMap<String, String>()
        val parsed = HashMap<String, Any>()
        for (field in fields) {
            val input = field.input
            val raw = (values[input.key] ?: input.default ?: "").trim()
            if (raw.isEmpty()) {
                if (input.required) errors[input.key] = (if (input.kind == InputKind.CHOICE) "Choose " else "Enter ") + lowerFirst(input.label)
                continue
            }
            when (val r = InputParser.parse(field, raw)) {
                is InputParser.Parsed.Ok -> parsed[input.key] = r.value
                is InputParser.Parsed.Error -> errors[input.key] = r.message
            }
        }
        if (errors.isNotEmpty()) return CalcOutcome.Invalid(errors)
        return try {
            compute(Params(parsed))
        } catch (_: ArithmeticException) {
            invalid("_", "These numbers are too large to calculate. Check the values entered.")
        }
    }
}

internal fun lowerFirst(label: String): String =
    if (label.length > 1 && label[1].isUpperCase()) label else label.replaceFirstChar { it.lowercaseChar() }

internal object InputParser {
    sealed interface Parsed {
        data class Ok(val value: Any) : Parsed
        data class Error(val message: String) : Parsed
    }

    private val decimalPattern = Regex("""^(\d+(\.\d*)?|\.\d+)$""")
    private val intPattern = Regex("""^\d+$""")

    /** Plain non-negative decimal with optional Indian/Western thousands commas. */
    fun parseDecimal(raw: String): BigDecimal? {
        val cleaned = raw.replace(",", "").replace(" ", "")
        return if (decimalPattern.matches(cleaned)) BigDecimal(cleaned) else null
    }

    fun parse(field: Field, raw: String): Parsed {
        val input = field.input
        val label = input.label
        val lower = lowerFirst(label)
        if (input.kind != InputKind.CHOICE && (raw.startsWith("-") || raw.startsWith("−"))) {
            return Parsed.Error("$label can't be negative")
        }
        val value: Any = when (input.kind) {
            InputKind.NUMBER, InputKind.PERCENT ->
                parseDecimal(raw) ?: return Parsed.Error("Enter a number for $lower, for example 10.5")
            InputKind.LENGTH_FT ->
                FeetInches.parse(raw) ?: return Parsed.Error("Enter $lower in feet, for example 10.5 or 10'6\"")
            InputKind.MONEY -> {
                val m = Money.parse(raw) ?: return Parsed.Error("Enter an amount for $lower, for example 650 or 1,200.50")
                if (m.isNegative) return Parsed.Error("$label can't be negative")
                return Parsed.Ok(m)
            }
            InputKind.COUNT -> {
                val cleaned = raw.replace(",", "")
                if (!intPattern.matches(cleaned)) return Parsed.Error("Enter a whole number for $lower")
                cleaned.toIntOrNull() ?: return Parsed.Error("$label is too large")
            }
            InputKind.CHOICE -> {
                val option = input.options.firstOrNull { it.key == raw }
                    ?: input.options.firstOrNull { it.label.equals(raw, ignoreCase = true) }
                    ?: return Parsed.Error("Choose a valid option for $lower")
                return Parsed.Ok(option.key)
            }
        }
        val decimal = if (value is Int) bd(value) else value as BigDecimal
        val unit = if (input.unit.isBlank() || input.unit == "%") input.unit else " " + input.unit
        input.min?.let { if (decimal < it) return Parsed.Error("$label must be at least ${Fmt.n(it, 4)}$unit") }
        if (field.positive && decimal.signum() == 0) return Parsed.Error("$label must be more than 0")
        input.max?.let { if (decimal > it) return Parsed.Error("$label can't be more than ${Fmt.n(it, 4)}$unit") }
        return Parsed.Ok(value)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Display formatting

internal object Fmt {
    /** Indian grouping, up to [maxDecimals] fractional digits, trailing zeros dropped (2,809 · 387.2). */
    fun n(value: BigDecimal, maxDecimals: Int = 2): String = IndianFormat.quantity(value, maxDecimals)

    /** Indian grouping with exactly [decimals] fractional digits (3.20). */
    fun fixed(value: BigDecimal, decimals: Int): String {
        val scaled = value.setScale(decimals, RoundingMode.HALF_UP)
        val plain = scaled.abs().toPlainString()
        val sign = if (scaled.signum() < 0) "−" else ""
        val intPart = plain.substringBefore('.')
        val frac = plain.substringAfter('.', "")
        return sign + IndianFormat.groupDigits(intPart) + if (frac.isNotEmpty()) ".$frac" else ""
    }

    fun whole(value: BigDecimal): String = n(value, 0)
    fun rupees(money: Money): String = IndianFormat.rupees(money)
    fun sqft(value: BigDecimal, decimals: Int = 2) = "${n(value, decimals)} sq ft"
    fun cuft(value: BigDecimal, decimals: Int = 2) = "${n(value, decimals)} cu ft"
    fun cft(value: BigDecimal, decimals: Int = 2) = "${n(value, decimals)} CFT"
    fun ft(value: BigDecimal) = "${n(value, 2)} ft"
    fun count(value: BigDecimal, one: String, many: String) = "${whole(value)} ${if (value.compareTo(ONE) == 0) one else many}"
    fun bags(value: BigDecimal) = count(value, "bag", "bags")
    fun boxes(value: BigDecimal) = count(value, "box", "boxes")
    fun kg(value: BigDecimal, decimals: Int = 2) = "${n(value, decimals)} kg"
    fun litres(value: BigDecimal, decimals: Int = 0) = "${n(value, decimals)} L"
    fun ratePer(rate: Money, unit: String) = "@ ${rupees(rate)}/$unit"

    /** Decimal feet → feet-inches with inches rounded to the nearest whole inch: 14.1667 → 14'2". */
    fun feetInches(feet: BigDecimal): String {
        val totalInches = (feet * TWELVE).roundWhole().toLong()
        return "${totalInches / 12}'${totalInches % 12}\""
    }
}
