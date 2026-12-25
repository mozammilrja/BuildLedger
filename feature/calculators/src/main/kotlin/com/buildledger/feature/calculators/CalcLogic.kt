package com.buildledger.feature.calculators

import com.buildledger.core.calculations.CalcOutcome
import com.buildledger.core.calculations.CalcResult
import com.buildledger.core.calculations.CalcValues
import com.buildledger.core.calculations.Calculator
import com.buildledger.core.calculations.CalculatorCategory
import com.buildledger.core.calculations.FeetInches
import com.buildledger.core.calculations.InputField
import com.buildledger.core.calculations.InputKind
import com.buildledger.core.calculations.ResultLine
import com.buildledger.core.database.entity.MeasurementEntity
import com.buildledger.core.database.entity.MeasurementSectionEntity
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.reporting.Report
import com.buildledger.core.reporting.ReportSection
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/*
 * Pure logic behind the generic calculator screen and the calculator tools (no Android, unit-tested).
 * Inputs are kept exactly as typed (text); the engine in core:calculations does all validation and maths.
 */

/** Keys used to hand values between back-stack entries (the calculator ViewModel observes its entry's SavedStateHandle). */
object CalcKeys {
    /** JSON map of field key → text merged into the receiving calculator's values (112, 151, 108 → 113/150...). */
    const val PREFILL = "calc.prefill"
    /** "roomId|name|L|W|H" in decimal feet, set by 153 on the calculator that asked for a room. */
    const val PICKED_ROOM = "calc.pickedRoom"
    /** Set on a calculator's own entry before it opens 153, so 153 knows to return the room. */
    const val ROOM_REQUEST = "calc.roomRequest"
    /** JSON {key, values} for the 151 validation state. */
    const val VALIDATION = "calc.validation"
    /** Current values JSON, kept in the calculator entry's SavedStateHandle (read by 112). */
    const val VALUES = "calc.values"
    /** On the hub (106) entry: "calculatorKey|savedId|prefill JSON" to open in the hub's calculator sheet. */
    const val OPEN_CALCULATION = "calc.openCalculation"
}

/** Preferred length input (screen 110). Engines always work in feet; metres are converted before calculating. */
enum class LengthUnit(val key: String, val label: String) {
    FEET_INCHES("ft", "Feet & inches (ft-in)"), DECIMAL_FEET("ft_dec", "Decimal feet (ft)"), METRES("m", "Metres (m)");

    companion object { fun of(key: String?): LengthUnit = entries.firstOrNull { it.key == key } ?: FEET_INCHES }
}

/** Bulk sand / aggregate unit (screen 110), shown as an equivalent next to CFT results. */
enum class BulkUnit(val key: String, val label: String) {
    CFT("cft", "Cubic feet (CFT)"), BRASS("brass", "Brass (100 CFT)"), CUM("m3", "Cubic metre (m³)");

    companion object { fun of(key: String?): BulkUnit = entries.firstOrNull { it.key == key } ?: CFT }
}

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val MC = MathContext.DECIMAL64
private val FT_PER_M = BigDecimal("0.3048")
private val CUM_PER_CFT = BigDecimal("0.0283168")

fun BigDecimal.plain(maxDecimals: Int = 4): String = setScale(maxDecimals, RoundingMode.HALF_UP).stripTrailingZeros().let { if (it.signum() == 0) "0" else it.toPlainString() }

object CalcInputs {
    private val mapSer = MapSerializer(String.serializer(), String.serializer())

    /** Meta keys (room, length unit, openings list) start with "_" and are never sent to the engine. */
    const val META = CalcValues.META
    const val ROOM_ID = "_roomId"
    const val ROOM_NAME = "_roomName"
    const val LENGTH_UNIT = CalcValues.LENGTH_UNIT
    const val OPENINGS = "_openings"

    fun encode(values: Map<String, String>): String = json.encodeToString(mapSer, values.toSortedMap())
    fun decode(text: String?): Map<String, String> = if (text.isNullOrBlank()) emptyMap() else runCatching { json.decodeFromString(mapSer, text) }.getOrDefault(emptyMap())

    fun lengthUnit(values: Map<String, String>): LengthUnit = LengthUnit.of(values[LENGTH_UNIT])

    /** Values as the engine expects them: meta keys removed, metre lengths converted to decimal feet (see [CalcValues]). */
    fun engineValues(calc: Calculator, values: Map<String, String>): Map<String, String> = CalcValues.engineValues(calc, values)

    fun metresToFeetText(text: String): String? = CalcValues.metresToFeetText(text)
    fun feetToMetresText(feet: BigDecimal): String = (feet * FT_PER_M).plain(3)

    fun parseDecimal(text: String): BigDecimal? = text.replace(",", "").trim().takeIf { Regex("""^(\d+(\.\d*)?|\.\d+)$""").matches(it) }?.let(::BigDecimal)

    /** A length typed in [unit] → decimal feet (null if it can't be read). */
    fun feet(text: String?, unit: LengthUnit): BigDecimal? {
        if (text.isNullOrBlank()) return null
        return if (unit == LengthUnit.METRES) parseDecimal(text)?.divide(FT_PER_M, MC) else FeetInches.parse(text)
    }

    /** Decimal feet → text in the calculation's length unit. */
    fun lengthText(feet: BigDecimal, unit: LengthUnit): String = if (unit == LengthUnit.METRES) feetToMetresText(feet) else feet.plain(4)
}

/**
 * The calculator as shown: length fields switch to metres when chosen in 110 (placeholders converted), everything else
 * is delegated to the engine unchanged.
 */
class DisplayCalculator(private val base: Calculator, unit: LengthUnit) : Calculator by base {
    override val inputs: List<InputField> = if (unit != LengthUnit.METRES) base.inputs else base.inputs.map { f ->
        if (f.kind != InputKind.LENGTH_FT) f
        else f.copy(kind = InputKind.NUMBER, unit = "m", default = f.default?.let { d -> FeetInches.parse(d)?.let(CalcInputs::feetToMetresText) })
    }
}

/** Engine errors with metre wording when the calculation is in metres. */
fun displayOutcome(calc: Calculator, outcome: CalcOutcome, unit: LengthUnit): CalcOutcome {
    if (unit != LengthUnit.METRES || outcome !is CalcOutcome.Invalid) return outcome
    val lengths = calc.inputs.filter { it.kind == InputKind.LENGTH_FT }.associateBy { it.key }
    return CalcOutcome.Invalid(outcome.errors.mapValues { (k, msg) ->
        val f = lengths[k]
        if (f != null && msg.contains("in feet")) "Enter ${f.label.replaceFirstChar { it.lowercaseChar() }} in metres, for example 3.5" else msg
    })
}

// ---------------------------------------------------------------------------------------------------------------------
// Rooms (153)

/** Which calculators can take a room's dimensions, and how they map L/W/H (feet) onto their inputs. */
object RoomFill {
    private val areaCalculators = setOf("tile_pattern", "tile_box", "tile_adhesive", "tile_cost")
    private val supported = setOf("wall_plaster", "room_plaster", "ceiling_pop", "floor_tile", "wall_tile", "skirting_tile",
        "laminate_floor", "room_dimensions") + areaCalculators

    fun supports(calc: Calculator): Boolean = calc.key in supported

    /** Input values for a room; [unit] is the calculation's length unit (lengths are written in it). */
    fun values(calc: Calculator, l: BigDecimal, w: BigDecimal, h: BigDecimal?, unit: LengthUnit): Map<String, String> {
        val keys = calc.inputs.associateBy { it.key }
        fun len(v: BigDecimal) = CalcInputs.lengthText(v, unit)
        val perimeter = (l + w) * BigDecimal(2)
        return buildMap {
            when (calc.key) {
                "wall_plaster" -> { put("length", len(perimeter)); h?.let { put("height", len(it)) } }
                "wall_tile", "skirting_tile" -> put("perimeter", len(perimeter))
                in areaCalculators -> put("area", (l * w).plain(2))
                else -> {
                    if ("length" in keys) put("length", len(l))
                    if ("width" in keys) put("width", len(w))
                    if (h != null && keys["height"]?.kind == InputKind.LENGTH_FT) put("height", len(h))
                }
            }
        }
    }

    fun encode(roomId: Long, name: String, l: BigDecimal, w: BigDecimal, h: BigDecimal?): String =
        listOf(roomId.toString(), name.replace("|", "/"), l.plain(6), w.plain(6), h?.plain(6) ?: "").joinToString("|")

    data class Picked(val roomId: Long, val name: String, val length: BigDecimal, val width: BigDecimal, val height: BigDecimal?)

    fun decode(text: String?): Picked? {
        val p = text?.split("|") ?: return null
        if (p.size < 5) return null
        return Picked(p[0].toLongOrNull() ?: 0, p[1], p[2].toBigDecimalOrNull() ?: return null, p[3].toBigDecimalOrNull() ?: return null, p[4].toBigDecimalOrNull())
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Rate presets (146) and wastage defaults (154)

@Serializable
data class RatePreset(
    val id: String,
    val name: String,
    val note: String = "",
    /** Unit the rate is per, e.g. "sq ft", "bag", "kg". */
    val unit: String,
    val ratePaise: Long,
    /** Optional binding: this preset prefills [fieldKey] of [calculatorKey] on new calculations. */
    val calculatorKey: String = "",
    val fieldKey: String = "",
)

object RatePresets {
    private val ser = ListSerializer(RatePreset.serializer())
    fun decode(text: String?): List<RatePreset> = if (text.isNullOrBlank()) emptyList() else runCatching { json.decodeFromString(ser, text) }.getOrDefault(emptyList())
    fun encode(list: List<RatePreset>): String = json.encodeToString(ser, list)

    /** Unit spellings treated as the same unit (after lower-casing and removing spaces, dots and a plural "s"). */
    private val synonyms = mapOf(
        "cft" to "cuft", "cubicft" to "cuft", "cubicfeet" to "cuft", "cubicfoot" to "cuft",
        "rft" to "runningft", "runningfeet" to "runningft", "runningfoot" to "runningft", "rmt" to "runningm",
        "hr" to "hour", "hrs" to "hour",
        "pc" to "piece", "pcs" to "piece", "no" to "piece", "nos" to "piece", "number" to "piece",
        "sqfeet" to "sqft", "squarefeet" to "sqft", "squareft" to "sqft",
    )

    internal fun norm(u: String): String {
        val n = u.lowercase().replace("₹", "").removePrefix("/").replace(" ", "").replace(".", "")
        return synonyms[n] ?: n.removeSuffix("s").let { synonyms[it] ?: it }
    }

    /** Unit of a money field ("₹/sq ft" → "sq ft"); blank for lump sums. */
    fun fieldUnit(f: InputField): String = f.unit.substringAfter("₹/", "")

    /** Presets offered for a money field: bound to it, or with the same unit. */
    fun forField(presets: List<RatePreset>, calcKey: String, f: InputField): List<RatePreset> {
        if (f.kind != InputKind.MONEY) return emptyList()
        val unit = norm(fieldUnit(f))
        return presets.filter { (it.calculatorKey == calcKey && it.fieldKey == f.key) || (unit.isNotEmpty() && norm(it.unit) == unit) }
            .sortedByDescending { it.calculatorKey == calcKey && it.fieldKey == f.key }
    }

    fun rateText(p: RatePreset): String = Money(p.ratePaise).toRupees().plain(2)
}

enum class WastageKind(val label: String, val default: String) {
    BRICKS("Bricks & blocks wastage", "5"), TILES("Floor & wall tiles wastage", "10"),
    STEEL("TMT steel cutting scrap", "3"), CEMENT("Cement & sand handling", "2"),
}

@Serializable
data class WastageDefaults(val bricks: String = "5", val tiles: String = "10", val steel: String = "3", val cement: String = "2") {
    fun get(k: WastageKind): String = when (k) { WastageKind.BRICKS -> bricks; WastageKind.TILES -> tiles; WastageKind.STEEL -> steel; WastageKind.CEMENT -> cement }
    fun with(k: WastageKind, v: String): WastageDefaults = when (k) {
        WastageKind.BRICKS -> copy(bricks = v); WastageKind.TILES -> copy(tiles = v); WastageKind.STEEL -> copy(steel = v); WastageKind.CEMENT -> copy(cement = v)
    }
    fun percent(k: WastageKind): BigDecimal = CalcInputs.parseDecimal(get(k)) ?: BigDecimal(k.default)

    companion object {
        fun decode(text: String?): WastageDefaults = if (text.isNullOrBlank()) WastageDefaults() else runCatching { json.decodeFromString(serializer(), text) }.getOrDefault(WastageDefaults())
        fun encode(w: WastageDefaults): String = json.encodeToString(serializer(), w)

        /** Which default (if any) prefills a calculator's wastage input. */
        fun kindFor(calc: Calculator, f: InputField): WastageKind? {
            val isWastage = f.kind == InputKind.PERCENT && (f.key == "wastage" || (calc.key == "skirting_tile" && f.key == "allowance"))
            if (!isWastage) return null
            return if (calc.category == CalculatorCategory.TILES && calc.key != "paver_block") WastageKind.TILES else WastageKind.BRICKS
        }
    }
}

/** Values for a new calculation: bound rate presets and wastage defaults (still editable). Blank fields use engine defaults. */
fun initialValues(calc: Calculator, presets: List<RatePreset>, wastage: WastageDefaults, unit: LengthUnit): Map<String, String> = buildMap {
    calc.inputs.forEach { f ->
        presets.firstOrNull { it.calculatorKey == calc.key && it.fieldKey == f.key && f.kind == InputKind.MONEY }?.let { put(f.key, RatePresets.rateText(it)) }
        WastageDefaults.kindFor(calc, f)?.let { put(f.key, wastage.get(it)) }
    }
    if (unit != LengthUnit.FEET_INCHES) put(CalcInputs.LENGTH_UNIT, unit.key)
}

// ---------------------------------------------------------------------------------------------------------------------
// Result presentation

private val ALREADY_ESTIMATE = Regex("""\b(estimated|est\.|estimate)""", RegexOption.IGNORE_CASE)
private val bagsValue = Regex("""^([\d,]+(?:\.\d+)?) bags?$""")
private val cftValue = Regex("""^([\d,]+(?:\.\d+)?) (CFT|cu ft)$""")

/**
 * Supplementary lines from the 154 defaults (quantities only, never money): steel cutting scrap on steel results and
 * cement handling on cement bag lines. Bulk CFT values get the 110 bulk-unit equivalent.
 */
fun presentResult(calc: Calculator, r: CalcResult, wastage: WastageDefaults, bulk: BulkUnit): CalcResult {
    val lines = r.lines.map { l -> bulkEquivalent(l, bulk) }.toMutableList()
    val steel = wastage.percent(WastageKind.STEEL)
    if (calc.category == CalculatorCategory.STEEL && calc.resultUnit == "kg" && r.quantity != null && steel.signum() > 0) {
        val kg = (r.quantity!! * (BigDecimal.ONE + steel.divide(BigDecimal(100), MC))).setScale(0, RoundingMode.CEILING)
        lines += ResultLine("To order incl. ${steel.plain(2)}% cutting scrap", "${IndianFormat.quantity(kg, 0)} kg")
    }
    val cement = wastage.percent(WastageKind.CEMENT)
    if (cement.signum() > 0) r.lines.filter { it.label.contains("cement", ignoreCase = true) }.forEach { l ->
        bagsValue.matchEntire(l.value)?.let { m ->
            val bags = CalcInputs.parseDecimal(m.groupValues[1]) ?: return@let
            val withHandling = (bags * (BigDecimal.ONE + cement.divide(BigDecimal(100), MC))).setScale(10, RoundingMode.HALF_UP).setScale(0, RoundingMode.CEILING)
            lines += ResultLine("${l.label} incl. ${cement.plain(2)}% handling", "${IndianFormat.quantity(withHandling, 0)} bags")
        }
    }
    // Cost lines are marked as estimates once ("Est. cost" and "Estimated …" already are).
    return r.copy(lines = lines.map { if (it.label.contains("cost", ignoreCase = true) && !ALREADY_ESTIMATE.containsMatchIn(it.label)) it.copy(label = "Estimated ${it.label.replaceFirstChar { c -> c.lowercaseChar() }}") else it })
}

fun bulkEquivalent(l: ResultLine, bulk: BulkUnit): ResultLine {
    if (bulk == BulkUnit.CFT) return l
    val m = cftValue.matchEntire(l.value) ?: return l
    val cft = CalcInputs.parseDecimal(m.groupValues[1]) ?: return l
    val eq = when (bulk) {
        BulkUnit.BRASS -> "${IndianFormat.quantity(cft.divide(BigDecimal(100), MC), 2)} brass"
        BulkUnit.CUM -> "${IndianFormat.quantity(cft * CUM_PER_CFT, 2)} m³"
        BulkUnit.CFT -> return l
    }
    return l.copy(value = "${l.value} ($eq)")
}

/** One-line summary stored with a saved calculation and shown in history (109). */
fun resultSummary(r: CalcResult): String =
    (listOf("${r.primaryValue} ${r.primaryUnit}".trim()) + r.lines.filter { it.emphasis }.map { "${it.label}: ${it.value}" } +
        listOfNotNull(r.cost?.let { "Estimated cost ${IndianFormat.rupees(it)}" })).joinToString(" · ").take(240)

fun primaryText(r: CalcResult): String = "${r.primaryValue} ${r.primaryUnit}".trim()

/** Inputs as label → display text (blank fields show the engine default that was used). */
fun inputRows(calc: Calculator, values: Map<String, String>): List<Pair<String, String>> {
    val unit = CalcInputs.lengthUnit(values)
    return DisplayCalculator(calc, unit).inputs.map { f ->
        val typed = values[f.key]?.takeIf { it.isNotBlank() }
        val raw = typed ?: f.default.orEmpty()
        val shown = if (f.kind == InputKind.CHOICE) f.options.firstOrNull { it.key == raw }?.label ?: raw else raw
        val suffix = if (f.unit.isBlank() || f.kind == InputKind.CHOICE || shown.isBlank()) "" else " ${f.unit}"
        f.label to (if (shown.isBlank()) "—" else shown + suffix + if (typed == null && shown.isNotBlank()) " (default)" else "")
    } + listOfNotNull(values[CalcInputs.ROOM_NAME]?.takeIf { it.isNotBlank() }?.let { "Room" to it })
}

/** Shareable report of a calculation: inputs, result lines, working, warnings and the estimate disclaimer. */
fun calculationReport(calc: Calculator, title: String, values: Map<String, String>, r: CalcResult, project: String, generatedAt: String): Report =
    Report(
        title = title.ifBlank { calc.title },
        subtitle = listOf(project, calc.title).filter { it.isNotBlank() }.joinToString(" · "),
        generatedAt = generatedAt,
        sections = listOfNotNull(
            ReportSection.KeyValues("Formula", listOf("Formula" to calc.formula)),
            ReportSection.KeyValues("Inputs", inputRows(calc, values)),
            ReportSection.KeyValues("Result", listOf("Result" to primaryText(r)) + (if (r.caption.isBlank()) emptyList() else listOf("Basis" to r.caption)) +
                r.lines.map { it.label to it.value } + listOfNotNull(r.cost?.let { "Estimated cost" to IndianFormat.rupees(it) }), highlight = setOf(0)),
            r.breakdown.takeIf { it.isNotEmpty() }?.let { ReportSection.Paragraph("Working", it.joinToString("\n")) },
            r.warnings.takeIf { it.isNotEmpty() }?.let { ReportSection.Paragraph("Warnings", it.joinToString("\n")) },
            ReportSection.Paragraph("Note", "Quantity estimate for planning and billing checks — not a structural design approval. Estimated costs are not recorded as expenses or payments."),
        ),
    )

// ---------------------------------------------------------------------------------------------------------------------
// Save to work account (149)

/**
 * The measurement created by "Save to work account": one verified section whose quantity equals the calculator's result
 * quantity, in the result's quantity unit (147 volume mode, 150 chosen unit) or else the calculator's result unit.
 * Returns null when the result has no positive quantity.
 */
fun measurementFor(
    calc: Calculator, result: CalcResult, projectId: Long, accountId: Long, roomId: Long?, title: String, note: String, epochDay: Long,
): Pair<MeasurementEntity, List<MeasurementSectionEntity>>? {
    val q = result.quantity?.takeIf { it.signum() > 0 } ?: return null
    val m = MeasurementEntity(projectId = projectId, workAccountId = accountId, roomId = roomId, title = title.ifBlank { calc.title },
        unit = result.quantityUnit ?: calc.resultUnit, epochDay = epochDay, verified = true, notes = note.trim(), createdAt = 0, updatedAt = 0)
    return m to listOf(MeasurementSectionEntity(measurementId = 0, label = title.ifBlank { calc.title }, length = q, count = BigDecimal.ONE))
}

/** True when the work account is billed in a different unit from the measurement (warned on 149). */
fun unitMismatch(accountUnit: String, measurementUnit: String): Boolean {
    fun n(u: String) = u.lowercase().replace(" ", "").replace(".", "").removeSuffix("s")
    return accountUnit.isNotBlank() && n(accountUnit) != n(measurementUnit)
}

// ---------------------------------------------------------------------------------------------------------------------
// Opening deductions (112)

@Serializable
data class Opening(val label: String, val count: String, val height: String, val width: String)

object Openings {
    private val ser = ListSerializer(Opening.serializer())
    fun decode(text: String?): List<Opening> = if (text.isNullOrBlank()) emptyList() else runCatching { json.decodeFromString(ser, text) }.getOrDefault(emptyList())
    fun encode(list: List<Opening>): String = json.encodeToString(ser, list)

    /** Area of one line in sq ft (count × height × width); null when a value can't be read. */
    fun area(o: Opening, unit: LengthUnit): BigDecimal? {
        val n = o.count.trim().toIntOrNull()?.takeIf { it > 0 } ?: return null
        val h = CalcInputs.feet(o.height, unit)?.takeIf { it.signum() > 0 } ?: return null
        val w = CalcInputs.feet(o.width, unit)?.takeIf { it.signum() > 0 } ?: return null
        return BigDecimal(n) * h * w
    }

    fun total(list: List<Opening>, unit: LengthUnit): BigDecimal = list.mapNotNull { area(it, unit) }.fold(BigDecimal.ZERO, BigDecimal::add)
}
