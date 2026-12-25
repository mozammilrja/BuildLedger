package com.buildledger.core.finance.plan

import com.buildledger.core.model.Money
import java.math.BigDecimal
import java.math.RoundingMode

data class QuoteLine(val description: String, val quantity: BigDecimal, val unit: String, val rate: Money) { val amount: Money get() = rate.times(quantity) }

/** An offer. Tax is on what is left after the discount, transport included. */
data class Quote(val id: Long, val party: String, val lines: List<QuoteLine>, val discount: Money = Money.ZERO, val transport: Money = Money.ZERO, val taxBasisPoints: Int = 0) {
    val items: Money get() = lines.fold(Money.ZERO) { a, l -> a + l.amount }
    val taxable: Money get() = (items - discount + transport).coerceAtLeastZero()
    val tax: Money get() = Money(BigDecimal(taxable.paise).multiply(BigDecimal(taxBasisPoints)).divide(BigDecimal(10_000), 0, RoundingMode.HALF_UP).toLong())
    val total: Money get() = taxable + tax
}

/** One asked-for item across all offers; null = this offer doesn't have it. */
data class CompareRow(val description: String, val unit: String, val rates: Map<Long, QuoteLine?>) {
    /** The lowest rate, only when at least two offers have the item. */
    val cheapest: Money? get() = rates.values.filterNotNull().map { it.rate }.takeIf { it.size > 1 }?.minOrNull()
}

data class Comparison(val quotes: List<Quote>, val rows: List<CompareRow>) {
    fun missing(q: Quote): Int = rows.count { it.rates[q.id] == null }
    /** Offers with every item. Only their totals can be compared fairly. */
    val complete: List<Quote> get() = quotes.filter { missing(it) == 0 }
    val best: Quote? get() = complete.takeIf { it.size > 1 }?.minByOrNull { it.total }

    companion object {
        /** Same words and unit, whatever the spaces and capitals. */
        fun key(l: QuoteLine) = l.description.trim().lowercase().replace(Regex("\\s+"), " ") + "|" + l.unit.trim().lowercase()
        fun of(quotes: List<Quote>): Comparison {
            val keys = LinkedHashMap<String, QuoteLine>(); quotes.forEach { q -> q.lines.forEach { keys.putIfAbsent(key(it), it) } }
            return Comparison(quotes, keys.map { (k, first) -> CompareRow(first.description, first.unit, quotes.associate { q -> q.id to q.lines.firstOrNull { key(it) == k } }) })
        }
    }
}

data class Opening(val door: Boolean, val width: BigDecimal, val height: BigDecimal, val count: Int) { val area: BigDecimal get() = width * height * BigDecimal(count) }

/** Areas of a rectangular room in feet. Doors and windows are taken off the walls, doors off the skirting. */
data class RoomShape(val length: BigDecimal, val width: BigDecimal, val height: BigDecimal, val openings: List<Opening> = emptyList()) {
    val floor: BigDecimal get() = length * width
    val perimeter: BigDecimal get() = (length + width) * BigDecimal(2)
    val grossWalls: BigDecimal get() = perimeter * height
    val openingArea: BigDecimal get() = openings.fold(BigDecimal.ZERO) { a, o -> a + o.area }
    val walls: BigDecimal get() = (grossWalls - openingArea).max(BigDecimal.ZERO)
    val skirting: BigDecimal get() = (perimeter - openings.filter { it.door }.fold(BigDecimal.ZERO) { a, o -> a + o.width * BigDecimal(o.count) }).max(BigDecimal.ZERO)
}

enum class EstimateKind { MATERIAL, LABOUR, OTHER }
data class EstimateLine(val kind: EstimateKind, val description: String, val quantity: BigDecimal, val unit: String)

/** Quantities for the usual finishes of a room. Quantities only: prices differ from town to town, so the owner enters the rates. */
object RoomEstimator {
    private val WASTE = BigDecimal("1.10")
    /** 1 litre covers about 60 sq ft with two coats; one 20 kg bag of putty about 200 sq ft. */
    private val PAINT = BigDecimal(60); private val PUTTY = BigDecimal(200)
    fun lines(r: RoomShape): List<EstimateLine> {
        fun q(v: BigDecimal) = v.setScale(1, RoundingMode.HALF_UP)
        fun up(v: BigDecimal, per: BigDecimal) = v.divide(per, 0, RoundingMode.CEILING)
        val painted = r.walls + r.floor
        return listOf(
            EstimateLine(EstimateKind.MATERIAL, "Floor tiles, 10 % extra for cutting", q(r.floor * WASTE), "sq ft"), EstimateLine(EstimateKind.MATERIAL, "Skirting", q(r.skirting), "ft"),
            EstimateLine(EstimateKind.MATERIAL, "Wall and ceiling paint, two coats", up(painted, PAINT), "l"), EstimateLine(EstimateKind.MATERIAL, "Putty, 20 kg bags", up(painted, PUTTY), "bag"),
            EstimateLine(EstimateKind.LABOUR, "Tile laying", q(r.floor), "sq ft"), EstimateLine(EstimateKind.LABOUR, "Plastering walls", q(r.walls), "sq ft"), EstimateLine(EstimateKind.LABOUR, "Painting walls and ceiling", q(painted), "sq ft"),
        ).filter { it.quantity.signum() > 0 }
    }
}

/** Planned against real quantity of one estimate line. */
data class QuantityCheck(val planned: BigDecimal, val actual: BigDecimal?) {
    val difference: BigDecimal? get() = actual?.minus(planned)
    val percent: Int? get() = if (actual == null || planned.signum() == 0) null else actual.multiply(BigDecimal(100)).divide(planned, 0, RoundingMode.HALF_UP).toInt()
}

/** A house before anything is known: area times a rate, divided by the usual shares. A rule of thumb, not an offer. */
object HouseEstimate {
    val SHARES = listOf("Foundation and structure" to 45, "Walls and plaster" to 15, "Flooring and tiles" to 10, "Doors and windows" to 8, "Electrical" to 7, "Plumbing and bathrooms" to 8, "Painting" to 5, "Planning, permits and other" to 2)
    /** The parts add up to the total to the paisa. */
    fun parts(area: BigDecimal, ratePerSqFt: Money): List<Pair<String, Money>> { val total = ratePerSqFt.times(area); var left = total; return SHARES.mapIndexed { i, (n, s) -> val m = if (i == SHARES.lastIndex) left else Money(total.paise / 100 * s); left -= m; n to m } }
}
