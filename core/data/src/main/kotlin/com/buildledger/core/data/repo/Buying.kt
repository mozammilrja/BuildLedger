package com.buildledger.core.data.repo

import androidx.room.withTransaction
import com.buildledger.core.common.Outcome
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A purchase, and its payment if it was paid at the counter: both are recorded, or neither, and a second tap records nothing again. The payment is an ordinary one to the supplier,
 * so what is owed and what was paid are right everywhere.
 */
@Singleton
class Buying @Inject constructor(private val db: BuildLedgerDatabase, private val materials: MaterialRepository, private val ledger: LedgerRepository) {
    private class Stop(val outcome: Outcome<Long>) : RuntimeException()

    /** [bill]: another material on this bill; 0 = a new one. [paid]: how it was paid; null = it is added to what is owed to the supplier. */
    suspend fun buy(p: PurchaseEntity, line: PurchaseItemEntity, usedOn: Long?, paid: PaymentMode?, operationId: String, bill: Long = 0): Outcome<Long> = try {
        db.withTransaction {
            val r = if (bill > 0) materials.addToPurchase(bill, line, usedOn, operationId) else materials.savePurchase(p, listOf(line), operationId, usedOn); if (r !is Outcome.Success) throw Stop(r)
            val amount = Money(line.ratePaise).times(line.quantity) + Money(if (bill > 0) 0 else p.transportPaise)
            if (paid != null && amount.isPositive) { val b = checkNotNull(db.materialDao().purchase(r.value))
                val payment = ledger.savePayment(PaymentEntity(projectId = b.projectId, supplierId = b.supplierId, type = PaymentType.PAYMENT, amountPaise = amount.paise, epochDay = b.epochDay, mode = paid, reference = b.billNumber.orEmpty(),
                    payeeName = db.materialDao().supplier(b.supplierId)?.name.orEmpty(), createdAt = 0, updatedAt = 0), operationId = "$operationId-paid")
                if (payment !is Outcome.Success) throw Stop(payment) }
            r
        }
    } catch (s: Stop) { s.outcome }
}
