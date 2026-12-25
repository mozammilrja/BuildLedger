package com.buildledger.core.data.sync

import androidx.room.withTransaction
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.OperationEntity
import java.util.UUID

/**
 * Carries out a money operation once. The form creates one id when it opens; the id is stored in the same transaction as the records, so a second
 * tap, a retry after a crash or a repeated message returns the first result and records nothing again.
 */
suspend fun BuildLedgerDatabase.once(operationId: String?, kind: String, time: TimeSource, block: suspend () -> Outcome<Long>): Outcome<Long> {
    if (operationId == null) return block()
    return withTransaction {
        syncDao().operation(operationId)?.let { return@withTransaction Outcome.Success(it.resultId) }
        block().also { if (it is Outcome.Success) syncDao().insertOperation(OperationEntity(operationId, kind, it.value, time.nowMillis())) }
    }
}

fun newOperationId(): String = UUID.randomUUID().toString()
