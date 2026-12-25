package com.buildledger.core.data.repo

import androidx.room.withTransaction
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.dao.RetentionDao
import com.buildledger.core.database.entity.AdjustmentEntity
import com.buildledger.core.database.entity.RetentionReleaseEntity
import com.buildledger.core.finance.Holdback
import com.buildledger.core.finance.RetentionMath
import com.buildledger.core.finance.RetentionRelease
import com.buildledger.core.model.AdjustmentKind
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Retention holdbacks and append-only releases (schema v4). All validation runs inside the same Room transaction as the
 * insert; SQLite serialises write transactions, so concurrent releases can never exceed the held amount.
 */
@Singleton
class RetentionRepository @Inject constructor(
    private val db: BuildLedgerDatabase,
    private val dao: RetentionDao,
    private val ledger: LedgerRepository,
    private val rec: Recorder,
    private val time: TimeSource,
) {
    fun observeHoldbacks(accountId: Long) = dao.observeHoldbacks(accountId)
    fun observeProjectHoldbacks(projectId: Long) = dao.observeProjectHoldbacks(projectId)
    fun observeAccountReleases(accountId: Long) = dao.observeAccountReleases(accountId)
    fun observeProjectReleases(projectId: Long) = dao.observeProjectReleases(projectId)

    /** A new id for one release request. Callers keep it (e.g. in SavedStateHandle) so retries reuse it. */
    fun newOperationId(): String = UUID.randomUUID().toString()

    /** Records a holdback on an account, optionally tied to a contract / milestone of the same account. */
    suspend fun addHoldback(projectId: Long, workAccountId: Long, amountPaise: Long, reason: String, epochDay: Long, contractId: Long? = null, milestoneId: Long? = null): Outcome<Long> {
        if (amountPaise <= 0) return Outcome.Invalid("amount", "Enter an amount greater than ₹0")
        if (reason.isBlank()) return Outcome.Invalid("reason", "Add a reason, e.g. 5% defects liability")
        return db.withTransaction {
            sameAccountCheck(workAccountId, contractId, milestoneId)?.let { return@withTransaction Outcome.Invalid("contract", it) }
            val id = db.ledgerDao().insertAdjustment(AdjustmentEntity(workAccountId = workAccountId, kind = AdjustmentKind.RETENTION, amountPaise = amountPaise,
                reason = reason.trim(), epochDay = epochDay, createdAt = time.nowMillis(), contractId = contractId, milestoneId = milestoneId))
            rec.audit(projectId, Recorder.ACCOUNT, workAccountId, AuditAction.CREATE, "Retention held ${IndianFormat.rupees(Money(amountPaise))}", reason)
            Outcome.Success(id)
        }
    }

    /**
     * Releases part or all of a holdback. Returns the release id. With the same [operationId] and the same holdback and
     * amount, returns the existing release (retry / double tap / restart); with different details, it's rejected.
     */
    suspend fun release(
        projectId: Long,
        holdbackId: Long,
        amountPaise: Long,
        epochDay: Long,
        note: String,
        operationId: String,
        expectedContractId: Long? = null,
    ): Outcome<Long> {
        val result: Outcome<Long> = db.withTransaction {
            val h = dao.holdback(holdbackId)
            val holdback = h?.let { Holdback(it.id, Money(it.amountPaise), it.contractId, it.milestoneId) }
            val releases = dao.releasesFor(holdbackId).map(::line)
            val existing = dao.byOperation(operationId)
            when (val check = RetentionMath.validate(holdback, expectedContractId, Money(amountPaise), operationId, existing?.let(::line), releases)) {
                is RetentionMath.Check.AlreadyApplied -> Outcome.Success(check.existing.id)
                is RetentionMath.Check.Rejected -> Outcome.Invalid("amount", check.reason)
                RetentionMath.Check.Ok -> {
                    if (epochDay > time.today().toEpochDay()) return@withTransaction Outcome.Invalid("date", "Release date can't be in the future")
                    if (epochDay < h!!.epochDay) return@withTransaction Outcome.Invalid("date", "Release date can't be before the holdback (${IndianFormat.date(h.epochDay)})")
                    val id = dao.insertRelease(RetentionReleaseEntity(holdbackId = h.id, workAccountId = h.workAccountId, contractId = h.contractId, milestoneId = h.milestoneId,
                        amountPaise = amountPaise, epochDay = epochDay, note = note.trim(), operationId = operationId, createdAt = time.nowMillis()))
                    rec.audit(projectId, Recorder.ACCOUNT, h.workAccountId, AuditAction.UPDATE, "Retention released ${IndianFormat.rupees(Money(amountPaise))}", note)
                    Outcome.Success(id)
                }
            }
        }
        if (result is Outcome.Success) dao.holdback(holdbackId)?.let { ledger.detectDiscrepancies(projectId, it.workAccountId) }
        return result
    }

    /** Remaining held amount of one holdback (for the "maximum releasable" hint). */
    suspend fun remaining(holdbackId: Long): Money {
        val h = dao.holdback(holdbackId) ?: return Money.ZERO
        return RetentionMath.remaining(Holdback(h.id, Money(h.amountPaise)), dao.releasesFor(holdbackId).map(::line))
    }

    /** Contract and milestone must belong to the holdback's account. Returns an error message, or null when consistent. */
    private suspend fun sameAccountCheck(workAccountId: Long, contractId: Long?, milestoneId: Long?): String? {
        val ledgerDao = db.ledgerDao()
        val contract = contractId?.let { ledgerDao.contract(it) ?: return "Contract not found" }
        if (contract != null && contract.workAccountId != workAccountId) return "The contract belongs to a different work account"
        if (milestoneId != null) {
            val m = ledgerDao.milestone(milestoneId) ?: return "Milestone not found"
            if (contract != null && m.contractId != contract.id) return "The milestone belongs to a different contract"
            if (contract == null && ledgerDao.contract(m.contractId)?.workAccountId != workAccountId) return "The milestone belongs to a different work account"
        }
        return null
    }

    companion object {
        fun line(r: RetentionReleaseEntity) = RetentionRelease(r.id, r.holdbackId, Money(r.amountPaise), r.epochDay, r.operationId)
    }
}
