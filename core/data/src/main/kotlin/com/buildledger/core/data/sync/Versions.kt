package com.buildledger.core.data.sync

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Counts the changes of each phone in one record. Written as "phone:3,other:1". */
@JvmInline
value class VersionVector private constructor(private val counts: Map<String, Long>) {
    enum class Order { SAME, OLDER, NEWER, APART }

    /** How this version relates to [o]. APART: each has changes the other doesn't know. */
    fun compare(o: VersionVector): Order {
        val more = counts.any { (d, n) -> n > (o.counts[d] ?: 0) }; val less = o.counts.any { (d, n) -> n > (counts[d] ?: 0) }
        return when { more && less -> Order.APART; more -> Order.NEWER; less -> Order.OLDER; else -> Order.SAME }
    }
    fun next(device: String) = VersionVector(counts + (device to (counts[device] ?: 0) + 1))
    /** Contains both. */
    fun max(o: VersionVector) = VersionVector((counts.keys + o.counts.keys).associateWith { maxOf(counts[it] ?: 0, o.counts[it] ?: 0) })
    val isEmpty get() = counts.isEmpty()
    override fun toString() = counts.toSortedMap().entries.joinToString(",") { "${it.key}:${it.value}" }

    companion object {
        val EMPTY = VersionVector(emptyMap())
        fun parse(s: String?): VersionVector = if (s.isNullOrEmpty()) EMPTY else VersionVector(s.split(',').associate { it.substringBefore(':') to it.substringAfter(':').toLong() })
    }
}

/** What may happen to a record that two phones changed apart. Plain logic, no database. */
object SyncRules {
    /** Money, quantities that become money, and presence. If two phones disagree, only the owner decides; nothing is merged. */
    val FINANCIAL = setOf(
        "payments", "payment_allocations", "payment_recipient_allocations", "advance_recoveries", "charges", "adjustments", "retention_releases", "attendance", "rate_history",
        "contracts", "contract_milestones", "additional_work", "work_accounts", "expenses", "budgets", "purchases", "purchase_items", "stock_movements", "measurements", "measurement_sections",
        "funding_sources", "funding_receipts", "loans", "loan_payments", "stage_links", "quotations", "quotation_items", "estimate_items",
    )
    /** Differences here don't matter: times of writing, and texts the app derives from the records itself. */
    private val IGNORED = setOf("createdAt", "updatedAt", "sortOrder", "detectedAt", "thumbnailPath", "relativePath")
    private val DERIVED = mapOf("reconciliation_issues" to setOf("amountPaise", "description", "relatedPaymentIds"))

    fun differences(table: String, a: JsonObject, b: JsonObject): Set<String> =
        (a.keys + b.keys).filterTo(sortedSetOf()) { it !in IGNORED && it !in DERIVED[table].orEmpty() && (a[it] ?: JsonNull) != (b[it] ?: JsonNull) }

    /**
     * Both phones started from [base]. Returns the merged record, or null when the owner has to decide: always for money, else when both changed the same
     * field to different values.
     */
    fun merge(table: String, base: JsonObject?, local: JsonObject, remote: JsonObject): JsonObject? {
        if (table in FINANCIAL || base == null) return null
        val out = LinkedHashMap<String, JsonElement>()
        // A decision about a finding holds for the amount it was made about, whatever the other phone has worked out meanwhile.
        val decided = if (table in DERIVED) listOf(local, remote).filter { (it["status"] ?: JsonNull) != (base["status"] ?: JsonNull) } else emptyList()
        val decision = decided.minByOrNull { it["amountPaise"]?.jsonPrimitive?.longOrNull ?: Long.MAX_VALUE }
        for (k in local.keys + remote.keys) {
            val l = local[k] ?: JsonNull; val r = remote[k] ?: JsonNull; val b = base[k] ?: JsonNull
            if (decision != null && k in DERIVED[table].orEmpty()) { out[k] = decision[k] ?: JsonNull; continue }
            out[k] = when { l == r || r == b -> l; l == b || k in IGNORED || k in DERIVED[table].orEmpty() -> r; else -> return null }
        }
        return JsonObject(out)
    }

    /** What to do when a new record of another phone has the same natural key (name, day, number) as one here. */
    enum class SameKey {
        /** The same thing entered twice: they become one record. Different contents are then an ordinary conflict. */ ONE_RECORD,
        /** Probably different things with one name: both stay, one gets a mark in its name. */ RENAME,
        /** The same bill entered on two phones would count twice: it waits for the owner. */ ASK,
    }
    fun sameKey(table: String): SameKey = when (table) { "projects", "work_accounts" -> SameKey.RENAME; "purchases" -> SameKey.ASK; else -> SameKey.ONE_RECORD }
    /** The text that tells two of them apart. */
    fun nameColumn(table: String): String = when (table) { "projects" -> "name"; "work_accounts" -> "code"; "purchases" -> "billNumber"; else -> error(table) }
}
