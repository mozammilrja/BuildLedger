package com.buildledger.core.data.repo

import com.buildledger.core.common.TimeSource
import com.buildledger.core.database.dao.SiteDao
import com.buildledger.core.database.entity.AuditLogEntity
import com.buildledger.core.database.entity.SearchIndexEntity
import com.buildledger.core.model.AuditAction
import javax.inject.Inject
import javax.inject.Singleton

/** Writes the audit trail and keeps the full-text search index in step with every repository write. */
@Singleton
class Recorder @Inject constructor(private val site: SiteDao, private val time: TimeSource) {
    suspend fun audit(projectId: Long?, type: String, id: Long, action: AuditAction, summary: String, detail: String = "") {
        site.insertAudit(AuditLogEntity(projectId = projectId, entityType = type, entityId = id, action = action, summary = summary, detail = detail, timestamp = time.nowMillis()))
    }

    suspend fun index(type: String, id: Long, projectId: Long?, title: String, subtitle: String = "", body: String = "") {
        site.deleteSearch(type, id.toString())
        site.insertSearch(SearchIndexEntity(type, id.toString(), projectId?.toString() ?: "", title, subtitle, body))
    }

    suspend fun unindex(type: String, id: Long) = site.deleteSearch(type, id.toString())

    companion object {
        const val PROJECT = "project"; const val BUILDING = "building"; const val FLOOR = "floor"; const val ROOM = "room"
        const val ACCOUNT = "work_account"; const val WORKER = "worker"; const val CONTRACTOR = "contractor"
        const val ATTENDANCE = "attendance"; const val PAYMENT = "payment"; const val EXPENSE = "expense"; const val CONTRACT = "contract"
        const val SUPPLIER = "supplier"; const val MATERIAL = "material"; const val PURCHASE = "purchase"; const val MEASUREMENT = "measurement"
        const val CALCULATION = "calculation"; const val DIARY = "site_log"; const val ISSUE = "site_issue"; const val ATTACHMENT = "attachment"
        const val REMINDER = "reminder"; const val RECONCILIATION = "reconciliation"; const val TILE = "tile_entry"
    }
}
