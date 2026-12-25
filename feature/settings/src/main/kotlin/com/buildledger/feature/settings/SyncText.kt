package com.buildledger.feature.settings

import com.buildledger.core.data.sync.SyncRules
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.ui.inr
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate

/** Records of any kind in words the owner knows, for comparing two versions. No Android in here, so it is tested on the computer. */
internal object SyncText {
    private val kinds = mapOf(
        "projects" to "Project", "work_categories" to "Work category", "contractors" to "Contractor", "worker_groups" to "Worker group", "workers" to "Worker", "rate_history" to "Worker's rate", "suppliers" to "Supplier",
        "tile_catalog" to "Tile", "buildings" to "Building", "floors" to "Floor", "rooms" to "Room", "work_accounts" to "Work account", "budgets" to "Budget", "worker_assignments" to "Worker's assignment", "attendance" to "Attendance",
        "contracts" to "Contract", "contract_milestones" to "Milestone", "additional_work" to "Extra work", "charges" to "Charge", "adjustments" to "Adjustment", "retention_releases" to "Retention release", "materials" to "Material",
        "purchases" to "Purchase", "purchase_items" to "Purchased item", "stock_movements" to "Stock movement", "tile_batches" to "Tile batch", "tile_room_entries" to "Tiles for a room", "payments" to "Payment",
        "payment_allocations" to "Payment allocation", "payment_recipient_allocations" to "Payment recipient", "advance_recoveries" to "Advance recovery", "expenses" to "Expense", "reconciliation_issues" to "Discrepancy",
        "measurements" to "Measurement", "measurement_sections" to "Measured section", "saved_calculations" to "Calculation", "work_progress" to "Work stage", "site_logs" to "Site diary", "site_issues" to "Site issue",
        "checklist_items" to "Checklist item", "curing_schedules" to "Curing", "stage_links" to "Stage of a cost", "stage_dependencies" to "Order of stages", "stage_milestones" to "Stage milestone", "stage_materials" to "Material for a stage", "funding_sources" to "Source of money", "funding_receipts" to "Money received", "loans" to "Loan", "loan_payments" to "Loan payment", "quotations" to "Quotation", "quotation_items" to "Item of a quotation", "estimate_items" to "Estimate", "room_openings" to "Door or window", "room_items" to "Room plan", "inspections" to "Inspection", "inspection_points" to "Inspection point",
        "incidents" to "Incident", "warranties" to "Warranty", "maintenance_tasks" to "Maintenance", "maintenance_log" to "Maintenance done", "handovers" to "Handover", "formulas" to "Formula",
        "attachments" to "Photo or document", "documents" to "Document", "reminders" to "Reminder", "audit_log" to "History entry",
    )
    fun kind(table: String) = kinds[table] ?: "Record"
    val knownTables get() = kinds.keys

    fun parse(s: String): JsonObject? = s.takeIf { it.isNotEmpty() }?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
    private fun JsonObject.text(k: String) = (get(k) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /** What the owner would call it. */
    fun title(table: String, row: JsonObject?): String {
        if (row == null) return kind(table)
        val name = listOf("name", "title", "billNumber", "code", "element", "item", "label", "caption", "originalName", "payeeName", "description").firstNotNullOfOrNull { row.text(it) }
        val day = row.text("epochDay")?.toLongOrNull()?.let { IndianFormat.date(LocalDate.ofEpochDay(it)) }
        return listOfNotNull(kind(table), name ?: day).joinToString(": ")
    }

    fun label(column: String): String = when (column) {
        "sizeBytes" -> "Size"; "isDone" -> "Done"; "fraction" -> "Day share"
        else -> column.removeSuffix("Paise").removeSuffix("EpochDay").removeSuffix("epochDay").removeSuffix("Id").removePrefix("is").ifEmpty { "Date" }
            .replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase().replaceFirstChar(Char::uppercase)
    }

    /** [reference] is the name of the record a value points to, when it is one. */
    fun value(column: String, v: String?, isReference: Boolean, reference: String?, none: String, yes: String, no: String): String = when {
        v.isNullOrBlank() -> none
        isReference -> reference ?: none
        column.endsWith("Paise") -> v.toLongOrNull()?.let { Money(it).inr() } ?: v
        column.endsWith("pochDay") -> v.toLongOrNull()?.let { IndianFormat.date(LocalDate.ofEpochDay(it)) } ?: v
        column.endsWith("At") -> v.toLongOrNull()?.let(IndianFormat::dateTime) ?: v
        column.startsWith("is") || column in setOf("verified", "approved", "checked", "signed", "notify", "challanVerified", "includedInContract", "coversLabourAttendance") -> if (v == "1") yes else no
        v.matches(Regex("[A-Z]+(_[A-Z]+)*")) && v.length > 2 -> v.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)
        else -> v
    }

    /** Columns to compare: the differing ones, or for a record that exists on one side only, its filled ones. */
    fun columns(table: String, local: JsonObject?, remote: JsonObject?): List<String> {
        val empty = JsonObject(emptyMap()); val all = SyncRules.differences(table, local ?: empty, remote ?: empty)
        return (if (local != null && remote != null) all else all.filter { (local ?: remote)?.text(it) != null }).filter { it !in setOf("operationId", "fingerprint", "recipientKey", "inputsJson", "sha256", "relatedPaymentIds") }.sortedBy { if (it.endsWith("Paise")) 0 else 1 }
    }
}
