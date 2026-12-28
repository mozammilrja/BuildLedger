package com.buildledger.core.data.repo

import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.StockMovementType
import com.buildledger.core.model.sumOfMoney
import java.math.BigDecimal
import java.math.RoundingMode

data class MaterialLine(val materialId: Long, val material: MaterialEntity?, val quantity: BigDecimal, val avgRatePaise: BigDecimal?, val value: Money?, val entries: Int)

/** Material used on an account, valued at each material's average purchase rate (informational; purchases already carry the cost). */
data class MaterialUse(val lines: List<MaterialLine>, val movements: List<StockMovementEntity>, /** Transport on the bills that were bought for this work. */ val transport: Money = Money.ZERO) {
    val totalValue: Money get() = lines.fold(transport) { a, l -> a + (l.value ?: Money.ZERO) }

    companion object {
        /** See [MaterialPrices]; for several works of a project, make that once and ask it for each. */
        fun of(moves: List<StockMovementEntity>, mats: List<MaterialEntity>, items: List<PurchaseItemEntity>, purchases: List<PurchaseEntity>, all: List<StockMovementEntity> = moves): MaterialUse = MaterialPrices(mats, items, purchases, all).use(moves)
    }
}

/**
 * What was bought for a work costs what its bill says, whatever the same material costs elsewhere or later. What came out of the store costs the average of the other bills.
 * [all]: the entries of the whole project, which tell the two apart.
 */
class MaterialPrices(mats: List<MaterialEntity>, items: List<PurchaseItemEntity>, purchases: List<PurchaseEntity>, all: List<StockMovementEntity>) {
    private val material = mats.associateBy { it.id }; private val counted = purchases.filter(FinanceRepository::countsAsCost).associateBy { it.id }; private val billed = items.filter { it.purchaseId in counted }
    private val lineOf = billed.associateBy { it.id }; private val linesOf = billed.groupBy { it.materialId }; private val bill = billed.groupBy { it.purchaseId }; private val forAWork = all.mapNotNull { direct(it)?.id }.toSet(); private val inStore = HashMap<Long, BigDecimal?>()

    private fun direct(mv: StockMovementEntity) = lineOf[mv.purchaseItemId]?.takeIf { mv.type == StockMovementType.OUT_CONSUMPTION }
    private fun cost(l: List<PurchaseItemEntity>) = l.fold(BigDecimal.ZERO) { a, i -> a + BigDecimal.valueOf(i.ratePaise) * i.quantity }
    private fun average(l: List<PurchaseItemEntity>): BigDecimal? { val q = l.fold(BigDecimal.ZERO) { a, i -> a + i.quantity }; return if (q.signum() > 0) cost(l).divide(q, 2, RoundingMode.HALF_UP) else null }
    private fun net(l: List<StockMovementEntity>) = l.fold(BigDecimal.ZERO) { a, mv -> if (mv.type == StockMovementType.IN_RETURN_FROM_SITE) a - mv.quantity else if (mv.type.sign < 0) a + mv.quantity else a }
    private fun store(id: Long): BigDecimal? = inStore.getOrPut(id) { val bought = linesOf[id].orEmpty(); average(bought.filter { it.id !in forAWork }) ?: average(bought) ?: material[id]?.defaultRatePaise?.takeIf { it > 0 }?.let(BigDecimal::valueOf) }

    /** The entries [moves] of one work, or of several together. */
    fun use(moves: List<StockMovementEntity>): MaterialUse {
        val lines = moves.groupBy { it.materialId }.map { (mid, list) ->
            val (own, other) = list.partition { direct(it) != null }; val store = store(mid)
            val qty = net(list); val rest = net(other); val fromStore = if (rest.signum() == 0) BigDecimal.ZERO else store?.times(rest)
            // The whole line, also what arrived broken: it was paid for this work.
            val value = fromStore?.plus(cost(own.mapNotNull(::direct))); val each = if (own.isEmpty() || value == null || qty.signum() <= 0) store else value.divide(qty, 2, RoundingMode.HALF_UP)
            MaterialLine(mid, material[mid], qty, each, value?.let { Money(it.setScale(0, RoundingMode.HALF_UP).longValueExact()) }, list.size)
        }.sortedByDescending { it.value?.paise ?: 0 }
        // The transport of a bill with materials for several works is divided by what they cost.
        val transport = moves.mapNotNull(::direct).groupBy { it.purchaseId }.entries.fold(Money.ZERO) { a, (id, own) -> val whole = bill.getValue(id); val all = cost(whole); val share = Money(counted.getValue(id).transportPaise).toRupees()
            a + Money.ofRupees(if (all.signum() > 0) share.multiply(cost(own)).divide(all, 2, RoundingMode.HALF_UP) else share.multiply(BigDecimal(own.size)).divide(BigDecimal(whole.size), 2, RoundingMode.HALF_UP)) }
        return MaterialUse(lines, moves, transport)
    }
}

/** All that was bought of one material, on every bill together: what it cost, and for which works. Without the transport of the bills, which belongs to no single material. */
data class Bought(val material: MaterialEntity, val quantity: BigDecimal, val amount: Money, /** The works it was bought for or used by, the largest part first; empty while all of it is in the store. */ val works: List<Long>) {
    /** What one unit cost; the average when the price changed. */
    val rate: Money get() = if (quantity.signum() <= 0) Money.ZERO else Money(BigDecimal.valueOf(amount.paise).divide(quantity, 0, RoundingMode.HALF_UP).longValueExact())

    companion object {
        /** What cost most first. Orders that haven't come and bills that were taken back cost nothing and aren't in it. */
        fun of(materials: List<MaterialEntity>, items: List<PurchaseItemEntity>, purchases: List<PurchaseEntity>, moves: List<StockMovementEntity>): List<Bought> {
            val counted = purchases.filter(FinanceRepository::countsAsCost).map { it.id }.toSet(); val lines = items.filter { it.purchaseId in counted }.groupBy { it.materialId }
            val used = moves.filter { it.workAccountId != null && (it.type == StockMovementType.OUT_CONSUMPTION || it.type == StockMovementType.IN_RETURN_FROM_SITE) }.groupBy { it.materialId }
            return materials.mapNotNull { m -> val l = lines[m.id] ?: return@mapNotNull null
                val works = used[m.id].orEmpty().groupBy { it.workAccountId!! }.mapValues { (_, x) -> x.fold(BigDecimal.ZERO) { a, mv -> if (mv.type == StockMovementType.OUT_CONSUMPTION) a + mv.quantity else a - mv.quantity } }.filterValues { it.signum() > 0 }.entries.sortedByDescending { it.value }.map { it.key }
                Bought(m, l.fold(BigDecimal.ZERO) { a, i -> a + i.quantity }, l.sumOfMoney { Money(it.ratePaise).times(it.quantity) }, works)
            }.filter { it.quantity.signum() > 0 }.sortedWith(compareByDescending<Bought> { it.amount.paise }.thenBy { it.material.name.lowercase() })
        }
    }
}

/** What the total recorded cost of a house consists of. The parts are the ledger's own figures and always add up to it. */
data class CostParts(/** Labour and mistri by the day or hour. */ val people: Money, /** Work for an agreed price or rate. */ val agreed: Money, /** The bills of the suppliers, with transport and tax. */ val material: Money, /** Site expenses. */ val other: Money) {
    val total: Money get() = people + agreed + material + other

    companion object {
        fun of(f: ProjectFinance): CostParts { val (byDay, byPrice) = f.workAccounts.partition { it.first.pricing == PricingMethod.DAILY_WAGE || it.first.pricing == PricingMethod.HOURLY }
            return CostParts(byDay.sumOfMoney { it.second.totalCost }, byPrice.sumOfMoney { it.second.totalCost }, f.supplierAccounts.sumOfMoney { it.second.totalCost }, f.expenseAccount?.totalCost ?: Money.ZERO) }
    }
}

/** What was bought for each work or taken from the store for it, in rupees, with its share of the transport. */
fun materialByWork(f: ProjectFinance, materials: List<MaterialEntity>, moves: List<StockMovementEntity>): Map<Long, Money> {
    val own = moves.filter { it.workAccountId != null }.groupBy { it.workAccountId!! }; if (own.isEmpty()) return emptyMap(); val prices = MaterialPrices(materials, f.ledger.purchaseItems, f.ledger.purchases, moves)
    return own.mapValues { (_, l) -> prices.use(l).totalValue }.filterValues { it.isPositive }
}
