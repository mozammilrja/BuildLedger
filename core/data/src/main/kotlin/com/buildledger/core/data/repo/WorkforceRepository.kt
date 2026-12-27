package com.buildledger.core.data.repo

import androidx.room.withTransaction
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.dao.WorkforceDao
import com.buildledger.core.database.entity.AttendanceEntity
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.WorkerAssignmentEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.WorkerGroupEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton

/** Attendance input for one worker on one day. */
data class AttendanceDraft(
    val workerId: Long,
    val workAccountId: Long,
    val epochDay: Long,
    val status: AttendanceStatus,
    val fraction: BigDecimal = BigDecimal(status.defaultFraction),
    val hours: BigDecimal = BigDecimal.ZERO,
    val overtimeHours: BigDecimal = BigDecimal.ZERO,
    val includedInContract: Boolean = false,
    val note: String = "",
)

@Singleton
class WorkforceRepository @Inject constructor(
    private val db: BuildLedgerDatabase,
    private val dao: WorkforceDao,
    private val rec: Recorder,
    private val time: TimeSource,
) {
    fun observeWorkers() = dao.observeWorkers()
    fun observeActiveWorkers() = dao.observeActiveWorkers()
    fun observeWorker(id: Long) = dao.observeWorker(id)
    fun observeContractorWorkers(id: Long) = dao.observeContractorWorkers(id)
    fun observeContractors() = dao.observeContractors()
    fun observeContractor(id: Long) = dao.observeContractor(id)
    fun observeGroups() = dao.observeGroups()
    fun observeRates(workerId: Long) = dao.observeRates(workerId)
    fun observeAllRates() = dao.observeAllRates()
    fun observeAssignments(accountId: Long) = dao.observeAssignments(accountId)
    fun observeWorkerAssignments(workerId: Long) = dao.observeWorkerAssignments(workerId)
    fun observeAllAssignments() = dao.observeAllAssignments()
    suspend fun worker(id: Long) = dao.worker(id)
    suspend fun contractor(id: Long) = dao.contractor(id)
    suspend fun rateOn(workerId: Long, epochDay: Long) = dao.rateOn(workerId, epochDay)

    fun validateWorker(name: String, phone: String, dailyRatePaise: Long?): Map<String, String> = buildMap {
        if (name.isBlank()) put("name", "Enter the worker's name")
        if (phone.isNotBlank() && phone.filter(Char::isDigit).length !in 10..13) put("phone", "Enter a 10-digit mobile number")
        if (dailyRatePaise != null && dailyRatePaise <= 0) put("rate", "Enter a daily rate greater than ₹0")
    }

    /** Creates a worker with their first rate, or updates details (rates change only through [changeRate]). */
    suspend fun saveWorker(worker: WorkerEntity, initialRate: RateHistoryEntity? = null): Outcome<Long> {
        val w = worker.of(WorkerKind.of(worker.role, worker.trade)); val errors = validateWorker(w.name, w.phone, if (w.id == 0L) initialRate?.dailyRatePaise ?: 0 else null).toMutableMap()
        if (w.phone.isNotBlank() && dao.countDuplicates(w.name.trim(), w.phone, w.id) > 0) errors["name"] = "A worker with this name and phone already exists"
        if (errors.isNotEmpty()) return Outcome.Invalid(errors)
        val now = time.nowMillis()
        return Outcome.Success(db.withTransaction {
            val id = if (w.id == 0L) dao.insertWorker(w.copy(name = w.name.trim(), createdAt = now, updatedAt = now))
            else { dao.updateWorker(w.copy(updatedAt = now)); w.id }
            if (w.id == 0L && initialRate != null) dao.insertRate(initialRate.copy(workerId = id, createdAt = now))
            rec.audit(null, Recorder.WORKER, id, if (w.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "${w.kind.label} ${w.name.trim()} ${if (w.id == 0L) "added" else "updated"}")
            rec.index(Recorder.WORKER, id, null, w.name, w.kind.label, w.phone)
            id
        })
    }

    /** With a typed name the role can only say labour or not. */
    private fun WorkerEntity.of(k: WorkerKind) = copy(role = if (k.own.isEmpty()) k.role else if (k.role.isLabour) WorkerRole.LABOUR else WorkerRole.OTHER, trade = k.own)

    /** Everybody who is still called [from] is called [to] from now on: for a name that was misspelt. Their days and wages stay as they are. Returns how many it were. */
    suspend fun renameKind(from: WorkerKind, to: WorkerKind): Int = db.withTransaction {
        val now = time.nowMillis(); val same = dao.allWorkers().filter { it.kind == from }
        same.forEach { old -> val w = old.of(to).copy(updatedAt = now); dao.updateWorker(w); rec.audit(null, Recorder.WORKER, w.id, AuditAction.UPDATE, "${w.name} is now ${to.label}, before ${from.label}"); rec.index(Recorder.WORKER, w.id, null, w.name, w.kind.label, w.phone) }
        same.size
    }

    /**
     * Adds a new rate effective from a date; earlier attendance keeps the rate it captured.
     * A second change on the same effective date replaces that day's rate (same-day correction).
     */
    suspend fun changeRate(workerId: Long, dailyPaise: Long, hourlyPaise: Long, overtimePaise: Long, effectiveFrom: Long, reason: String): Outcome<Long> {
        if (dailyPaise <= 0) return Outcome.Invalid("rate", "Enter a daily rate greater than ₹0")
        return runCatching {
            db.withTransaction {
                dao.deleteRateOn(workerId, effectiveFrom)
                val id = dao.insertRate(RateHistoryEntity(workerId = workerId, dailyRatePaise = dailyPaise, hourlyRatePaise = hourlyPaise,
                    overtimeRatePerHourPaise = overtimePaise, effectiveFromEpochDay = effectiveFrom, reason = reason, createdAt = time.nowMillis()))
                rec.audit(null, Recorder.WORKER, workerId, AuditAction.UPDATE, "Wage rate changed to ₹${dailyPaise / 100}/day", reason)
                id
            }
        }.fold({ Outcome.Success(it) }, { Outcome.Invalid("date", "A rate already starts on this date") })
    }

    suspend fun setWorkerActive(id: Long, active: Boolean, reason: String = "") {
        val w = dao.worker(id) ?: return
        db.withTransaction {
            dao.updateWorker(w.copy(isActive = active, deactivatedReason = if (active) "" else reason, updatedAt = time.nowMillis()))
            rec.audit(null, Recorder.WORKER, id, if (active) AuditAction.RESTORE else AuditAction.ARCHIVE, "${w.name} ${if (active) "reactivated" else "deactivated"}", reason)
        }
    }

    suspend fun saveContractor(c: ContractorEntity): Outcome<Long> {
        if (c.name.isBlank()) return Outcome.Invalid("name", "Enter the contractor's name")
        if (c.phone.isNotBlank() && c.phone.filter(Char::isDigit).length !in 10..13) return Outcome.Invalid("phone", "Enter a 10-digit mobile number")
        if (c.gstin.isNotBlank() && !GSTIN.matches(c.gstin.uppercase())) return Outcome.Invalid("gstin", "GSTIN must be 15 characters (e.g. 06ABCDE1234F1Z5)")
        val now = time.nowMillis()
        return Outcome.Success(db.withTransaction {
            val id = if (c.id == 0L) dao.insertContractor(c.copy(name = c.name.trim(), gstin = c.gstin.uppercase(), createdAt = now, updatedAt = now))
            else { dao.updateContractor(c.copy(gstin = c.gstin.uppercase(), updatedAt = now)); c.id }
            rec.audit(null, Recorder.CONTRACTOR, id, if (c.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Contractor ${c.name.trim()}")
            rec.index(Recorder.CONTRACTOR, id, null, c.name, c.trade, listOf(c.firmName, c.contactPerson).filter(String::isNotBlank).joinToString(" "))
            id
        })
    }

    suspend fun addGroup(name: String, contractorId: Long?): Long = dao.insertGroup(WorkerGroupEntity(name = name.trim(), contractorId = contractorId, createdAt = time.nowMillis()))

    suspend fun assign(workerId: Long, accountId: Long, from: Long) = dao.insertAssignment(WorkerAssignmentEntity(workerId = workerId, workAccountId = accountId, fromEpochDay = from))

    /**
     * Makes [accountId] the worker's primary account from [from] (screen 043): open assignments to other accounts end the day
     * before (or are removed when they start that day), so earlier days keep the account they were on. Null only ends them.
     */
    suspend fun setPrimaryAccount(workerId: Long, accountId: Long?, from: Long) = db.withTransaction {
        val keep = accountId ?: 0L
        dao.deleteOpenAssignmentsFrom(workerId, keep, from)
        dao.closeOpenAssignments(workerId, keep, from)
        if (accountId != null && dao.openAssignmentCount(workerId, accountId) == 0) dao.insertAssignment(WorkerAssignmentEntity(workerId = workerId, workAccountId = accountId, fromEpochDay = from))
        rec.audit(null, Recorder.WORKER, workerId, AuditAction.UPDATE, "Primary work account changed")
    }

    // Attendance
    fun observeDay(projectId: Long, epochDay: Long) = dao.observeDay(projectId, epochDay)
    fun observeRange(projectId: Long, from: Long, to: Long) = dao.observeRange(projectId, from, to)
    fun observeProjectAttendance(projectId: Long) = dao.observeProject(projectId)
    fun observeAccountAttendance(accountId: Long) = dao.observeAccount(accountId)
    fun observeWorkerAttendance(workerId: Long) = dao.observeWorkerAttendance(workerId)
    suspend fun attendance(id: Long) = dao.attendance(id)

    fun validate(d: AttendanceDraft, today: Long): Map<String, String> = buildMap {
        if (d.epochDay > today) put("date", "Attendance can't be marked for a future date")
        if (d.fraction < BigDecimal.ZERO || d.fraction > BigDecimal("1.5")) put("fraction", "Day fraction must be between 0 and 1.5")
        if (d.hours < BigDecimal.ZERO || d.hours > BigDecimal(16)) put("hours", "Hours must be between 0 and 16")
        if (d.overtimeHours < BigDecimal.ZERO || d.overtimeHours > BigDecimal(12)) put("overtime", "Overtime must be between 0 and 12 hours")
    }

    /**
     * Marks or updates attendance for one worker/day/account, capturing the worker's rate on that date.
     * Returns Invalid when the worker has no rate for the date.
     */
    suspend fun mark(projectId: Long, d: AttendanceDraft): Outcome<Long> = markAll(projectId, listOf(d)).let {
        when (it) { is Outcome.Success -> Outcome.Success(it.value.firstOrNull() ?: 0L); is Outcome.Invalid -> it; is Outcome.Failure -> it }
    }

    suspend fun markAll(projectId: Long, drafts: List<AttendanceDraft>): Outcome<List<Long>> {
        val today = time.today().toEpochDay()
        drafts.forEach { d -> validate(d, today).takeIf { it.isNotEmpty() }?.let { return Outcome.Invalid(it) } }
        val now = time.nowMillis()
        return try {
            Outcome.Success(db.withTransaction {
                drafts.map { d ->
                    val rate = dao.rateOn(d.workerId, d.epochDay)
                        ?: throw MissingRate(dao.worker(d.workerId)?.name ?: "Worker")
                    val worker = dao.worker(d.workerId)
                    val existing = dao.find(d.workerId, d.workAccountId, d.epochDay)
                    val row = AttendanceEntity(
                        id = existing?.id ?: 0, projectId = projectId, workerId = d.workerId, workAccountId = d.workAccountId,
                        epochDay = d.epochDay, status = d.status,
                        fraction = if (d.status == AttendanceStatus.ABSENT) BigDecimal.ZERO else d.fraction,
                        // Full/half/custom days are always paid on the daily rate, even for an hourly-basis worker.
                        wageBasis = if (d.status == AttendanceStatus.HOURLY) WageBasis.HOURLY else WageBasis.DAILY,
                        hours = d.hours, overtimeHours = d.overtimeHours,
                        dailyRatePaise = rate.dailyRatePaise, hourlyRatePaise = rate.hourlyRatePaise, overtimeRatePerHourPaise = rate.overtimeRatePerHourPaise,
                        includedInContract = d.includedInContract, note = d.note,
                        createdAt = existing?.createdAt ?: now, updatedAt = now,
                    )
                    val id = if (existing == null) dao.upsertAttendance(row) else { dao.updateAttendance(row); existing.id }
                    rec.audit(projectId, Recorder.ATTENDANCE, id, if (existing == null) AuditAction.CREATE else AuditAction.UPDATE,
                        "${worker?.name ?: "Worker"}: ${d.status.label} on ${com.buildledger.core.model.IndianFormat.date(d.epochDay)}")
                    id
                }
            })
        } catch (e: MissingRate) {
            Outcome.Invalid("rate", "${e.workerName} has no wage rate on this date. Add a rate first.")
        }
    }

    suspend fun deleteAttendance(a: AttendanceEntity) = db.withTransaction {
        dao.deleteAttendance(a)
        rec.audit(a.projectId, Recorder.ATTENDANCE, a.id, AuditAction.DELETE, "Attendance entry deleted")
    }

    private class MissingRate(val workerName: String) : Exception()

    companion object { val GSTIN = Regex("^[0-9]{2}[A-Z0-9]{10}[0-9A-Z]Z[0-9A-Z]$") }
}
