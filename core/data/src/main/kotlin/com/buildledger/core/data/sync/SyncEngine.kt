package com.buildledger.core.data.sync

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.sync.VersionVector.Order
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.SyncSchema
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** A batch ready to be stored. [device] is another phone's id only for batches found unsent in a restored backup. */
class OutgoingBatch(val device: String, val number: Long, val body: ByteArray)

class ApplyReport {
    var written = 0; var deleted = 0; var conflicts = 0
    /** Work accounts whose ledger changed: their discrepancy checks run again. */
    val accounts = HashSet<Long>()
    /** Local files of deleted attachments, removed once the changes are stored. */
    val orphanFiles = ArrayList<Pair<String?, String?>>()
}

enum class ApplyOutcome { APPLIED, ALREADY_KNOWN, WAITS_FOR_ANOTHER, NEEDS_NEWER_APP, BROKEN_CHAIN }
enum class Decision { THIS_PHONE, OTHER_PHONE, BOTH }

/**
 * Exchanges changes with the owner's other phones as batches of records.
 *
 * The database stays the only truth; a batch is applied completely or not at all, and applying one twice changes nothing. Records travel under their
 * permanent ids and get local numbers on arrival. A change made apart on two phones is never overwritten: see [SyncRules]. This class knows nothing about
 * networks or encryption.
 */
@Singleton
class SyncEngine(private val db: BuildLedgerDatabase, private val time: TimeSource, private val device: () -> String) {
    @Inject constructor(@ApplicationContext context: Context, db: BuildLedgerDatabase, time: TimeSource) : this(db, time, { DeviceId.get(context) })

    private val sql: SupportSQLiteDatabase get() = db.openHelper.writableDatabase
    private val me get() = device()

    // ---- Structure of the tables, read from the database itself -----------------------------------------------------------------------------------

    private class Column(val name: String, val text: Boolean, val required: Boolean, val hasDefault: Boolean)
    /** [cascade]: the row goes with its parent. [blocks]: the parent can't go while the row exists. */
    private class Parent(val column: String, val table: String, val cascade: Boolean, val blocks: Boolean)
    private class Table(val name: String, val columns: List<Column>, val parents: List<Parent>, val unique: List<List<String>>)

    private val tables: Map<String, Table> by lazy {
        SyncSchema.TABLES.associateWith { t ->
            val columns = rows("PRAGMA table_info(`$t`)") { Column(it.getString(1), it.getString(2).equals("TEXT", true), it.getInt(3) == 1, !it.isNull(4)) }.filter { it.name != "id" }
            val parents = rows("PRAGMA foreign_key_list(`$t`)") { Parent(it.getString(3), it.getString(2), it.getString(6) == "CASCADE", it.getString(6) != "CASCADE" && it.getString(6) != "SET NULL") }
            val unique = rows("PRAGMA index_list(`$t`)") { it.getString(1) to it.getInt(2) }.filter { it.second == 1 }.map { (i, _) -> rows("PRAGMA index_info(`$i`)") { it.getString(2) } }
            Table(t, columns, parents, unique)
        }
    }
    private val children: Map<String, List<Pair<Table, Parent>>> by lazy { tables.values.flatMap { t -> t.parents.map { it.table to (t to it) } }.groupBy({ it.first }, { it.second }) }

    // ---- Small database helpers --------------------------------------------------------------------------------------------------------------------

    private fun <T> rows(q: String, vararg args: Any?, map: (android.database.Cursor) -> T): List<T> = sql.query(q, args).use { c -> buildList { while (c.moveToNext()) add(map(c)) } }
    private fun <T> row(q: String, vararg args: Any?, map: (android.database.Cursor) -> T): T? = sql.query(q, args).use { c -> if (c.moveToFirst()) map(c) else null }
    private fun run(q: String, vararg args: Any?) = sql.execSQL(q, args)

    private class Rec(val table: String, val rowId: Long, val uuid: String, val deleted: Boolean, val deletedAt: Long)
    private fun canonical(uuid: String): String { var u = uuid; repeat(8) { u = row("SELECT canonical FROM sync_aliases WHERE uuid = ?", u) { it.getString(0) } ?: return u }; return u }
    private fun record(uuid: String): Rec? = row("SELECT tableName, rowId, uuid, deletedAt FROM sync_records WHERE uuid = ?", uuid) { Rec(it.getString(0), it.getLong(1), it.getString(2), !it.isNull(3), it.getLong(3)) }
    private fun uuidOf(table: String, id: Long): String? = row("SELECT uuid FROM sync_records WHERE tableName = ? AND rowId = ?", table, id) { it.getString(0) }
    private fun vector(uuid: String) = VersionVector.parse(row("SELECT vector FROM sync_versions WHERE uuid = ?", uuid) { it.getString(0) })
    private fun base(uuid: String): JsonObject? = row("SELECT base FROM sync_versions WHERE uuid = ?", uuid) { if (it.isNull(0)) null else it.getString(0) }?.let(::json)
    /** Changed here since it was last sent. */
    private fun isDirty(r: Rec) = row("SELECT 1 FROM sync_changes WHERE tableName = ? AND rowId = ?", r.table, r.rowId) { true } == true
    private fun setVersion(uuid: String, v: VersionVector, base: JsonObject?) =
        if (base == null) { run("INSERT OR IGNORE INTO sync_versions (uuid, vector) VALUES (?, ?)", uuid, "$v"); run("UPDATE sync_versions SET vector = ? WHERE uuid = ?", "$v", uuid) }
        else run("INSERT OR REPLACE INTO sync_versions (uuid, vector, base) VALUES (?, ?, ?)", uuid, "$v", "$base")
    private fun setDirty(table: String, id: Long, dirty: Boolean) { run("DELETE FROM sync_changes WHERE tableName = ? AND rowId = ?", table, id); if (dirty) run("INSERT INTO sync_changes (tableName, rowId) VALUES (?, ?)", table, id) }
    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    /** Writes made in [block] are another phone's (or already accounted for): the triggers leave them alone. */
    private inline fun <T> applying(block: () -> T): T {
        run("INSERT OR REPLACE INTO sync_state (`key`, `value`) VALUES ('applying', '1')")
        return try { block() } finally { run("DELETE FROM sync_state WHERE `key` = 'applying'") }
    }
    private suspend fun <T> transaction(block: () -> T): T = db.withTransaction { run("PRAGMA defer_foreign_keys = ON"); block() }

    // ---- References: local numbers <-> permanent ids ----------------------------------------------------------------------------------------------

    private val ownerTables = mapOf("PROJECT" to "projects", "WORK_ACCOUNT" to "work_accounts", "WORKER" to "workers", "CONTRACTOR" to "contractors", "PAYMENT" to "payments", "EXPENSE" to "expenses", "PURCHASE" to "purchases",
        "SUPPLIER" to "suppliers", "SITE_LOG" to "site_logs", "SITE_ISSUE" to "site_issues", "CONTRACT" to "contracts", "MEASUREMENT" to "measurements", "ROOM" to "rooms")
    /** Names used by the audit trail and the search index. */
    private val entityTables = mapOf("project" to "projects", "building" to "buildings", "floor" to "floors", "room" to "rooms", "work_account" to "work_accounts", "worker" to "workers", "contractor" to "contractors",
        "payment" to "payments", "expense" to "expenses", "contract" to "contracts", "supplier" to "suppliers", "material" to "materials", "purchase" to "purchases", "measurement" to "measurements", "calculation" to "saved_calculations",
        "site_log" to "site_logs", "site_issue" to "site_issues", "attachment" to "attachments", "reminder" to "reminders", "tile_entry" to "tile_room_entries", "reconciliation" to "reconciliation_issues", "attendance" to "attendance", "progress" to "work_progress")
    private val searchTypes = entityTables.entries.associate { (type, table) -> table to type }

    /** References without a foreign key. The ones marked late can point to records that come after their own table. */
    private class Soft(val table: String, val late: Boolean = false)
    private val soft = mapOf("projects.coverAttachmentId" to Soft("attachments", true), "payments.receiptAttachmentId" to Soft("attachments", true), "purchases.attachmentId" to Soft("attachments", true),
        "payment_recipient_allocations.workAccountId" to Soft("work_accounts"), "audit_log.projectId" to Soft("projects"))

    /** Translates one value; [one] turns a single reference into the other notation (null = unknown). Every place a reference can hide is listed here. */
    private fun translate(t: Table, column: String, value: String, get: (String) -> String?, one: (table: String, ref: String) -> String?): String? {
        t.parents.firstOrNull { it.column == column }?.let { return one(it.table, value) }
        soft["${t.name}.$column"]?.let { return one(it.table, value) }
        // A payment not known here yet stays in the list under its permanent id: nothing is lost, and it is replaced by a number when it arrives.
        fun list() = value.split(',').map(String::trim).filter { it.isNotEmpty() }.mapNotNull { one("payments", it) ?: it.takeIf { x -> x.toLongOrNull() == null } }
        return when ("${t.name}.$column") {
            "attachments.ownerId" -> ownerTables[get("ownerType")]?.let { one(it, value) }
            "quotations.resultId" -> ownerTables[get("resultType")]?.let { one(it, value) }
            "stage_links.targetId" -> ownerTables[get("targetType")]?.let { one(it, value) }
            "audit_log.entityId" -> entityTables[get("entityType")]?.let { one(it, value) } ?: "0"
            "payment_recipient_allocations.recipientKey" -> when (value.substringBefore(':')) { "W" -> one("workers", value.substringAfter(':'))?.let { "W:$it" }; "C" -> one("contractors", value.substringAfter(':'))?.let { "C:$it" }; else -> value } ?: value
            "reconciliation_issues.relatedPaymentIds" -> list().joinToString(",")
            // The detector sorts by local number, so the order differs from phone to phone.
            "reconciliation_issues.fingerprint" -> if (value == "overpayment") value else list().let { l -> if (l.all { it.toLongOrNull() != null }) l.sortedBy { it.toLong() } else l.sorted() }.joinToString(",")
            "saved_calculations.inputsJson" -> runCatching { json(value) }.getOrNull()?.let { j -> j["_roomId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { r -> JsonObject(j + ("_roomId" to JsonPrimitive(one("rooms", r).orEmpty()))).toString() } } ?: value
            else -> value
        }
    }
    /** References without a foreign key: nothing in the database keeps them right, so an unknown target is remembered in sync_loose. */
    private fun isLoose(t: Table, column: String) = "${t.name}.$column" in soft || "${t.name}.$column" in setOf("attachments.ownerId", "stage_links.targetId", "quotations.resultId", "audit_log.entityId")
    private fun isReference(t: Table, column: String) = t.parents.any { it.column == column } || "${t.name}.$column" in soft || "${t.name}.$column" in setOf("attachments.ownerId", "stage_links.targetId", "quotations.resultId", "audit_log.entityId")

    /** The other phone may still name something by an id that has become another one here (both had made it): compare and store the common one. */
    private fun canonicalRefs(t: Table, cols: JsonObject): JsonObject = JsonObject(cols.mapValues { (k, v) ->
        val raw = (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapValues v
        translate(t, k, raw, { c -> (cols[c] as? JsonPrimitive)?.contentOrNull }) { _, u -> canonical(u) }?.let { if (it == raw) v else JsonPrimitive(it) } ?: v
    })

    /** The local row as it travels: permanent ids instead of numbers, nothing that only means something on this phone. */
    private fun read(table: String, id: Long): JsonObject? {
        val t = tables.getValue(table)
        val values = row("SELECT * FROM `$table` WHERE id = ?", id) { c -> t.columns.associate { col -> col.name to c.getColumnIndexOrThrow(col.name).let { i -> if (c.isNull(i)) null else c.getString(i) } } } ?: return null
        val loose = if (t.columns.any { isLoose(t, it.name) }) rows("SELECT columnName, uuid FROM sync_loose WHERE tableName = ? AND rowId = ?", table, id) { it.getString(0) to it.getString(1) }.toMap() else emptyMap()
        return buildJsonObject {
            t.columns.filter { it.name != "thumbnailPath" }.forEach { col ->
                val v = loose[col.name]?.takeIf { (values[col.name] ?: "0") == "0" }?.let(::canonical) ?: values[col.name]?.let { raw -> translate(t, col.name, raw, values::get) { tab, r -> r.toLongOrNull()?.let { uuidOf(tab, it) } } }
                put(col.name, when { v == null -> JsonNull; col.text || isReference(t, col.name) -> JsonPrimitive(v); else -> JsonPrimitive(v.toLong()) })
            }
        }
    }

    private fun readSearch(table: String, id: Long): JsonObject? {
        // A document is found under its file.
        val (type, key) = if (table == "documents") "attachment" to (row("SELECT attachmentId FROM documents WHERE id = ?", id) { it.getLong(0) } ?: return null) else (searchTypes[table] ?: return null) to id
        return row("SELECT projectId, title, subtitle, body FROM search_index WHERE entityType = ? AND entityId = ?", type, "$key") { c ->
            buildJsonObject { put("p", c.getString(0)?.toLongOrNull()?.let { uuidOf("projects", it) }); put("t", c.getString(1)); put("s", c.getString(2)); put("b", c.getString(3)) } }
    }
    private fun writeSearch(table: String, id: Long, s: JsonObject?) {
        val type = if (table == "documents") "attachment" else searchTypes[table] ?: return
        val key = if (table == "documents") row("SELECT attachmentId FROM documents WHERE id = ?", id) { it.getLong(0) } ?: return else id
        if (s == null && table == "documents") return
        run("DELETE FROM search_index WHERE entityType = ? AND entityId = ?", type, "$key")
        fun text(k: String) = s?.get(k)?.jsonPrimitive?.contentOrNull.orEmpty()
        if (s != null) run("INSERT INTO search_index (entityType, entityId, projectId, title, subtitle, body) VALUES (?, ?, ?, ?, ?, ?)", type, "$key", text("p").takeIf { it.isNotEmpty() }?.let { record(canonical(it))?.rowId?.toString() }.orEmpty(), text("t"), text("s"), text("b"))
    }

    // ---- Sending ----------------------------------------------------------------------------------------------------------------------------------

    /** Turns everything changed here into the next batch and stores it in the outbox, all in one transaction. Returns false when there is nothing. */
    suspend fun collect(): Boolean = transaction {
        val changes = rows("SELECT c.seq, c.tableName, c.rowId, s.uuid, s.deletedAt, s.updatedAt FROM sync_changes c JOIN sync_records s ON s.tableName = c.tableName AND s.rowId = c.rowId ORDER BY c.seq") {
            Pair(it.getLong(0), Rec(it.getString(1), it.getLong(2), it.getString(3), !it.isNull(4), it.getLong(5))) }
        val order = SyncSchema.TABLES.withIndex().associate { it.value to it.index }; val id = me
        val out = changes.map { it.second }.sortedWith(compareBy({ order[it.table] }, { it.rowId })).mapNotNull { r ->
            val old = vector(r.uuid)
            // Made and removed again before anyone else saw it.
            if (r.deleted && old.isEmpty) return@mapNotNull null
            val v = old.next(id); val cols = if (r.deleted) null else read(r.table, r.rowId) ?: return@mapNotNull null
            setVersion(r.uuid, v, cols)
            buildJsonObject {
                put("t", r.table); put("u", r.uuid); put("v", "$v"); put("at", r.deletedAt); if (r.deleted) put("d", true)
                if (cols != null) { put("c", cols); readSearch(r.table, r.rowId)?.let { put("s", it) } }
            }
        }
        run("DELETE FROM sync_changes")
        // Which records turned out to be one: another phone may know them only under the other id.
        val same = rows("SELECT uuid, canonical FROM sync_aliases WHERE told = 0") { it.getString(0) to it.getString(1) }; run("UPDATE sync_aliases SET told = 1")
        if (out.isEmpty() && same.isEmpty()) return@transaction false
        val peers = peers(); val last = peers[id]; val number = (last?.first ?: 0) + 1
        val body = buildJsonObject {
            put("format", FORMAT); put("schema", BuildLedgerDatabase.VERSION); put("device", id); put("number", number); put("previous", last?.second.orEmpty()); put("made", time.nowMillis())
            // What this phone knew when it made the batch: the receiver must know as much first.
            put("seen", JsonObject((peers - id).mapValues { JsonPrimitive(it.value.first) })); put("same", JsonObject(same.associate { it.first to JsonPrimitive(it.second) })); put("rows", JsonArray(out))
        }.toString().toByteArray()
        val packed = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(body) } }.toByteArray()
        (packed.indices step PART).forEachIndexed { i, at -> run("INSERT INTO sync_outbox (deviceId, number, part, body) VALUES (?, ?, ?, ?)", id, number, i, packed.copyOfRange(at, minOf(at + PART, packed.size))) }
        run("INSERT OR REPLACE INTO sync_peers (deviceId, lastNumber, lastHash) VALUES (?, ?, ?)", id, number, hash(packed))
        true
    }

    /** Batches not yet stored elsewhere, oldest first. After a restore this can include some of the phone the backup came from: they are sent for it, unchanged. */
    suspend fun outbox(): List<OutgoingBatch> = db.withTransaction {
        rows("SELECT DISTINCT deviceId, number FROM sync_outbox ORDER BY number") { it.getString(0) to it.getLong(1) }.map { (d, n) ->
            val o = ByteArrayOutputStream(); rows("SELECT body FROM sync_outbox WHERE deviceId = ? AND number = ? ORDER BY part", d, n) { it.getBlob(0) }.forEach(o::write); OutgoingBatch(d, n, o.toByteArray()) }
    }
    suspend fun stored(b: OutgoingBatch) = db.withTransaction { run("DELETE FROM sync_outbox WHERE deviceId = ? AND number = ?", b.device, b.number) }

    /** Phone id to the number and hash of its last batch known here. */
    private fun peers(): Map<String, Pair<Long, String>> = rows("SELECT deviceId, lastNumber, lastHash FROM sync_peers") { it.getString(0) to (it.getLong(1) to it.getString(2)) }.toMap()
    suspend fun positions(): Map<String, Long> = db.withTransaction { peers().mapValues { it.value.first } }
    /** SHA-256 of the contents of every attachment, with its place on this phone. */
    suspend fun attachments(): List<Triple<Long, String, String>> = db.withTransaction { rows("SELECT id, relativePath, sha256 FROM attachments WHERE sha256 <> ''") { Triple(it.getLong(0), it.getString(1), it.getString(2)) } }
    /** Contents of attachments in use, and of those deleted after [since]. */
    suspend fun neededFiles(since: Long): Set<String> = db.withTransaction {
        rows("SELECT sha256 FROM attachments WHERE sha256 <> ''") { it.getString(0) }.toHashSet() +
            rows("SELECT v.base FROM sync_records s JOIN sync_versions v ON v.uuid = s.uuid WHERE s.tableName = 'attachments' AND s.deletedAt > ? AND v.base IS NOT NULL", since) { it.getString(0) }.mapNotNull { json(it)["sha256"]?.jsonPrimitive?.contentOrNull }
    }
    suspend fun undecided(): Boolean = db.withTransaction { row("SELECT 1 FROM sync_conflicts WHERE resolvedAt IS NULL", map = { true }) == true }
    suspend fun setThumbnail(id: Long, path: String) = transaction { applying { run("UPDATE attachments SET thumbnailPath = ? WHERE id = ?", path, id) } }

    // ---- Receiving --------------------------------------------------------------------------------------------------------------------------------

    private class In(val table: String, val uuid: String, val vector: VersionVector, val at: Long, val deleted: Boolean, val cols: JsonObject?, val search: JsonObject?, val by: String)

    /** Applies one batch of [from] in one transaction. */
    suspend fun apply(from: String, number: Long, packed: ByteArray, report: ApplyReport = ApplyReport()): ApplyOutcome {
        val b = GZIPInputStream(ByteArrayInputStream(packed)).use { json(it.readBytes().decodeToString()) }
        fun long(k: String) = b.getValue(k).jsonPrimitive.long
        require(b.getValue("device").jsonPrimitive.content == from && long("number") == number) { "A batch is stored under the wrong name" }
        if (long("format") > FORMAT || long("schema") > BuildLedgerDatabase.VERSION) return ApplyOutcome.NEEDS_NEWER_APP
        return transaction {
            val peers = peers(); val last = peers[from]
            if (number <= (last?.first ?: 0)) return@transaction ApplyOutcome.ALREADY_KNOWN
            if (number != (last?.first ?: 0) + 1 || b.getValue("previous").jsonPrimitive.content != last?.second.orEmpty()) return@transaction ApplyOutcome.BROKEN_CHAIN
            if (b.getValue("seen").jsonObject.any { (d, n) -> d != me && n.jsonPrimitive.long > (peers[d]?.first ?: 0) }) return@transaction ApplyOutcome.WAITS_FOR_ANOTHER
            applying { (b["same"] as? JsonObject)?.forEach { (u, c) -> sameRecord(u, c.jsonPrimitive.content, told = true) } }
            val all = b.getValue("rows").jsonArray.map { e ->
                val r = e.jsonObject; fun s(k: String) = r.getValue(k).jsonPrimitive.content
                In(s("t").also { require(it in tables) { "Unknown kind of record" } }, canonical(s("u")), VersionVector.parse(s("v")), s("at").toLong(), "d" in r, r["c"]?.jsonObject, r["s"]?.jsonObject, from)
            }
            applying { Applier(all, report).run() }
            run("INSERT OR REPLACE INTO sync_peers (deviceId, lastNumber, lastHash) VALUES (?, ?, ?)", from, number, hash(packed))
            // Received changes count as changes for "is there anything new to back up?".
            run("UPDATE sqlite_sequence SET seq = seq + 1 WHERE name = 'sync_changes'")
            ApplyOutcome.APPLIED
        }
    }

    private enum class Wrote { DONE, LATER, HELD }
    private class Fixup(val table: String, val id: Long, val column: String, val target: String)

    /** Must run inside a transaction, with the triggers off. */
    private inner class Applier(incoming: List<In>, private val report: ApplyReport) {
        private val upserts = incoming.filter { !it.deleted }; private val deletes = incoming.filter { it.deleted }
        private val waiting = LinkedHashMap<String, In>().also { m -> upserts.forEach { m[it.uuid] = it } }
        private val fixups = ArrayList<Fixup>()

        fun run() {
            val later = applyDeletes(deletes)
            applyUpserts()
            // Deletions whose children first had to move elsewhere.
            if (later.isNotEmpty()) applyDeletes(later, last = true)
            retryHeld()
            settleReferences(fixups); settleFindings()
        }

        // -- deletions

        private fun applyDeletes(list: List<In>, last: Boolean = false): List<In> {
            val go = LinkedHashMap<String, Pair<In, Rec>>(); val blocked = HashSet<String>(); val postponed = HashSet<String>()
            list.forEach { d ->
                closeConflicts(d.uuid, d.vector)
                val rec = record(d.uuid)
                if (rec == null) { tombstone(d.table, d.uuid, d.vector, d.at, d.by); return@forEach }
                val order = d.vector.compare(vector(d.uuid))
                if (order == Order.OLDER || order == Order.SAME) return@forEach
                if (rec.deleted) { setVersion(d.uuid, d.vector.max(vector(d.uuid)), null); return@forEach }
                go[d.uuid] = d to rec
                if (order != Order.NEWER || isDirty(rec)) blocked += d.uuid
            }
            // Deletions belong together as far as one is the parent of the other: a house goes with all its records or not at all.
            val group = HashMap<String, String>().also { g -> go.keys.forEach { g[it] = it } }
            fun find(u: String): String { var x = u; while (group[x] != x) x = group.getValue(x); return x }
            val hasParent = HashSet<String>()
            go.values.forEach { (d, rec) ->
                children[rec.table].orEmpty().filter { it.second.cascade || it.second.blocks }.forEach { (t, p) ->
                    rows("SELECT s.uuid FROM `${t.name}` c JOIN sync_records s ON s.tableName = '${t.name}' AND s.rowId = c.id WHERE c.`${p.column}` = ?", rec.rowId) { it.getString(0) }.forEach { child ->
                        when { child in go -> { group[find(child)] = find(d.uuid); if (p.cascade && child != d.uuid) hasParent += child }
                            !last && child in waiting -> postponed += d.uuid
                            // Something here the other phone didn't know about when it deleted this.
                            else -> blocked += d.uuid }
                    }
                }
            }
            val stop = blocked.mapTo(HashSet(), ::find); val wait = postponed.mapTo(HashSet(), ::find) - stop
            val order = SyncSchema.TABLES.withIndex().associate { it.value to it.index }
            go.values.sortedByDescending { order[it.second.table] }.forEach { (d, rec) -> val g = find(d.uuid); if (g !in stop && g !in wait) delete(d, rec) }
            go.values.filter { find(it.first.uuid) in stop }.groupBy { find(it.first.uuid) }.values.forEach { members ->
                val roots = members.filter { it.first.uuid !in hasParent }.ifEmpty { members.take(1) }
                roots.forEach { (d, rec) -> hold("DELETED_THERE", d, read(rec.table, rec.rowId)) }
                members.filter { m -> roots.none { it.first === m.first } }.forEach { (d, _) -> hold("WAITING", d, null, parent = roots.first().first.uuid) }
            }
            return go.values.filter { find(it.first.uuid) in wait }.map { it.first }
        }

        private fun delete(d: In, rec: Rec) {
            noteAccount(rec.table, rec.rowId)
            if (rec.table == "attachments") row("SELECT relativePath, thumbnailPath FROM attachments WHERE id = ?", rec.rowId) { it.getString(0) to it.getString(1) }?.let(report.orphanFiles::add)
            run("DELETE FROM `${rec.table}` WHERE id = ?", rec.rowId); writeSearch(rec.table, rec.rowId, null)
            run("UPDATE sync_records SET deletedAt = ?, updatedAt = ?, revision = revision + 1, deviceId = ? WHERE uuid = ?", d.at, d.at, d.by, d.uuid)
            setVersion(d.uuid, d.vector, null); setDirty(rec.table, rec.rowId, false); report.deleted++
        }

        // -- new and changed records

        private fun applyUpserts() {
            val order = SyncSchema.TABLES.withIndex().associate { it.value to it.index }
            var queue = upserts.sortedBy { order[it.table] }; var final = false
            while (queue.isNotEmpty()) {
                val again = queue.filter { r -> val done = upsert(r, final); if (done) waiting.remove(r.uuid); !done }
                // Nothing moved any more: what is left depends on something that isn't there, and is kept for the owner.
                if (again.size == queue.size) { check(!final) { "Records couldn't be applied" }; final = true }
                queue = again
            }
        }

        /** False = try again after the others. With [final] it always comes to a decision. */
        private fun upsert(r: In, final: Boolean): Boolean {
            val t = tables.getValue(r.table); val cols = canonicalRefs(t, checkNotNull(r.cols)); val rec = record(r.uuid); val mine = vector(r.uuid)
            if (rec != null) when (r.vector.compare(mine)) { Order.OLDER, Order.SAME -> return true; else -> Unit }
            // Its parent has to be here.
            for (p in t.parents) {
                val target = cols[p.column]?.jsonPrimitive?.contentOrNull?.let(::canonical) ?: continue
                val parent = record(target)
                if (parent != null && !parent.deleted) continue
                if (target in waiting && target != r.uuid && !final) return false
                if (!p.cascade && !p.blocks) continue // may stand without it
                hold(if (parent?.deleted == true && open(target) == null) "PARENT_DELETED" else "WAITING", r, rec?.takeIf { !it.deleted }?.let { read(it.table, it.rowId) }, parent = target); return true
            }
            if (rec == null) return insertNew(r, t, cols, final)
            val clean = r.vector.compare(mine) == Order.NEWER && !isDirty(rec)
            if (rec.deleted) { if (clean) return write(r, cols, rec, revive = true, final) != Wrote.LATER; hold("DELETED_HERE", r, base(r.uuid)); return true }
            if (clean) return write(r, cols, rec, revive = false, final) != Wrote.LATER
            return reconcile(r, cols, rec, final)
        }

        /** Changed here and there. */
        private fun reconcile(r: In, cols: JsonObject, rec: Rec, final: Boolean): Boolean {
            val local = checkNotNull(read(rec.table, rec.rowId)); val mine = vector(r.uuid)
            if (SyncRules.differences(r.table, local, cols).isEmpty()) { setVersion(r.uuid, mine.max(r.vector), local); closeConflicts(r.uuid, r.vector); return true }
            // The stored base is an ancestor of the other version only if that version contains everything exchanged so far.
            val merged = if (r.vector.compare(mine) == Order.NEWER) SyncRules.merge(r.table, base(r.uuid), local, cols) else null
            if (merged == null) { hold("EDIT", r, local); return true }
            when (write(r, merged, rec, revive = false, final)) { Wrote.LATER -> return false; Wrote.HELD -> return true; Wrote.DONE -> Unit }
            setVersion(r.uuid, r.vector, cols); setDirty(rec.table, rec.rowId, true) // the merged record is news for the other phone
            return true
        }

        private fun insertNew(r: In, t: Table, cols: JsonObject, final: Boolean): Boolean {
            val other = collision(t, cols, null) ?: return insertRow(r, t, cols)
            val theirs = checkNotNull(uuidOf(t.name, other))
            if (theirs in waiting && !final) return false
            when (SyncRules.sameKey(t.name)) {
                SyncRules.SameKey.ASK -> hold("DUPLICATE", r, read(t.name, other))
                SyncRules.SameKey.RENAME -> {
                    // Both phones come to the same names without talking to each other: the later id gets the mark.
                    val column = SyncRules.nameColumn(t.name)
                    if (r.uuid > theirs) { insertRow(r, t, JsonObject(cols + (column to JsonPrimitive(marked(cols.getValue(column).jsonPrimitive.content, r.uuid))))); record(r.uuid)!!.let { setVersion(r.uuid, r.vector, cols); touched(it) } }
                    else {
                        run("UPDATE `${t.name}` SET `$column` = ? WHERE id = ?", marked(row("SELECT `$column` FROM `${t.name}` WHERE id = ?", other) { it.getString(0) }!!, theirs), other); touched(record(theirs)!!)
                        insertRow(r, t, cols)
                    }
                }
                SyncRules.SameKey.ONE_RECORD -> {
                    val first = sameRecord(theirs, r.uuid, told = false)
                    return reconcile(In(r.table, first, r.vector, r.at, false, cols, r.search, r.by), cols, record(first)!!, final)
                }
            }
            return true
        }

        private fun insertRow(r: In, t: Table, cols: JsonObject): Boolean {
            val id = insert(t, cols, null, fixups = { c, target, id -> fixups += Fixup(t.name, id, c, target) })
            run("INSERT INTO sync_records (tableName, rowId, uuid, revision, deviceId, updatedAt) VALUES (?, ?, ?, 1, ?, ?)", t.name, id, r.uuid, r.by, r.at)
            setVersion(r.uuid, r.vector, cols); writeSearch(t.name, id, r.search); noteAccount(t.name, id); closeConflicts(r.uuid, r.vector); report.written++
            return true
        }

        private fun write(r: In, cols: JsonObject, rec: Rec, revive: Boolean, final: Boolean): Wrote {
            val t = tables.getValue(r.table)
            // Its name or number is taken here by something else: a question for the owner. It must stay open, so only a real write closes questions.
            collision(t, cols, rec.rowId)?.let { other -> if (uuidOf(t.name, other) in waiting && !final) return Wrote.LATER; if (revive) hold("DELETED_HERE", r, base(r.uuid)) else hold("EDIT", r, read(rec.table, rec.rowId)); return Wrote.HELD }
            noteAccount(t.name, rec.rowId); forgetLoose(t.name, rec.rowId)
            if (revive) insert(t, cols, rec.rowId) { c, target, id -> fixups += Fixup(t.name, id, c, target) }
            else {
                val values = local(t, cols) { c, target -> fixups += Fixup(t.name, rec.rowId, c, target) }.filter { it.key in cols }
                run("UPDATE `${t.name}` SET ${values.keys.joinToString { "`$it` = ?" }} WHERE id = ?", *values.values.toTypedArray(), rec.rowId)
            }
            run("UPDATE sync_records SET deletedAt = NULL, updatedAt = ?, revision = revision + 1, deviceId = ? WHERE uuid = ?", r.at, r.by, r.uuid)
            setVersion(r.uuid, r.vector, cols); writeSearch(t.name, rec.rowId, r.search); noteAccount(t.name, rec.rowId); closeConflicts(r.uuid, r.vector); report.written++
            return Wrote.DONE
        }

        /** Records kept back for something that has been settled meanwhile. */
        private fun retryHeld() {
            // Deletions that waited for a question no longer open are looked at again on their own.
            val deletions = conflicts("kind = 'WAITING' AND remoteJson = ''").filter { open(it.parent) == null }
            if (deletions.isNotEmpty()) {
                deletions.forEach { run("UPDATE sync_conflicts SET resolvedAt = ?, resolution = 'again' WHERE id = ?", time.nowMillis(), it.id) }
                applyDeletes(deletions.map { In(it.table, it.uuid, it.vector, it.at, true, null, null, it.by) }, last = true)
            }
            do {
                val ready = rows("SELECT id, tableName, uuid, remoteVector, remoteDeviceId, remoteJson, searchJson, detectedAt, parentUuid FROM sync_conflicts WHERE resolvedAt IS NULL AND kind IN ('WAITING', 'PARENT_DELETED') AND remoteJson <> ''") {
                    Triple(it.getLong(0), In(it.getString(1), canonical(it.getString(2)), VersionVector.parse(it.getString(3)), it.getLong(7), false, json(it.getString(5)), it.getString(6).takeIf { s -> s.isNotEmpty() }?.let(::json), it.getString(4)), canonical(it.getString(8))) }
                    .filter { (_, _, parent) -> record(parent)?.deleted == false }
                ready.forEach { (id, r, _) -> run("UPDATE sync_conflicts SET resolvedAt = ?, resolution = 'arrived' WHERE id = ?", time.nowMillis(), id); upsert(r, true) }
            } while (ready.isNotEmpty())
            // What they waited for stays deleted: that is now a question of its own.
            conflicts("kind = 'WAITING' AND remoteJson <> ''").filter { open(it.parent) == null && record(it.parent)?.deleted == true }.forEach { run("UPDATE sync_conflicts SET kind = 'PARENT_DELETED' WHERE id = ?", it.id); report.conflicts++ }
        }

        fun retry() = run()

        // -- conflicts

        private fun hold(kind: String, r: In, local: JsonObject?, parent: String = "") {
            // A newer version from the same line replaces the one already waiting.
            val known = rows("SELECT id, remoteVector FROM sync_conflicts WHERE resolvedAt IS NULL AND uuid = ?", r.uuid) { it.getLong(0) to VersionVector.parse(it.getString(1)) }
            if (known.any { r.vector.compare(it.second) in setOf(Order.OLDER, Order.SAME) }) return
            known.filter { r.vector.compare(it.second) == Order.NEWER }.forEach { run("DELETE FROM sync_conflicts WHERE id = ?", it.first) }
            run("INSERT INTO sync_conflicts (tableName, uuid, localJson, remoteJson, remoteDeviceId, remoteRevision, detectedAt, resolution, kind, parentUuid, remoteVector, searchJson) VALUES (?, ?, ?, ?, ?, 0, ?, '', ?, ?, ?, ?)",
                r.table, r.uuid, local?.toString().orEmpty(), if (r.deleted) "" else r.cols.toString(), r.by, time.nowMillis(), kind, parent, "${r.vector}", r.search?.toString().orEmpty())
            if (kind != "WAITING") report.conflicts++
        }
        private fun open(uuid: String): Long? = row("SELECT id FROM sync_conflicts WHERE resolvedAt IS NULL AND uuid = ?", uuid) { it.getLong(0) }

        private fun noteAccount(table: String, id: Long) {
            if (table == "work_accounts") report.accounts += id
            else if (tables.getValue(table).columns.any { it.name == "workAccountId" }) row("SELECT workAccountId FROM `$table` WHERE id = ?", id) { if (it.isNull(0)) null else it.getLong(0) }?.let { report.accounts += it }
        }
    }

    /** Fills in references whose target is here by now, also ones left from earlier; the others are remembered. */
    private fun settleReferences(new: List<Fixup>) {
        new.forEach { f -> val u = canonical(f.target); val r = record(u)
            if (r != null && !r.deleted) run("UPDATE `${f.table}` SET `${f.column}` = ? WHERE id = ?", r.rowId, f.id)
            else if (isLoose(tables.getValue(f.table), f.column)) run("INSERT OR REPLACE INTO sync_loose (tableName, rowId, columnName, uuid) VALUES (?, ?, ?, ?)", f.table, f.id, f.column, u) }
        rows("SELECT l.tableName, l.rowId, l.columnName, s.rowId FROM sync_loose l JOIN sync_records s ON s.uuid = l.uuid WHERE s.deletedAt IS NULL") { Fixup(it.getString(0), it.getLong(1), it.getString(2), it.getString(3)) }.forEach { f ->
            run("UPDATE `${f.table}` SET `${f.column}` = ? WHERE id = ?", f.target.toLong(), f.id); run("DELETE FROM sync_loose WHERE tableName = ? AND rowId = ? AND columnName = ?", f.table, f.id, f.column) }
    }
    private fun settleFindings() = rows("SELECT id, fingerprint, relatedPaymentIds FROM reconciliation_issues WHERE relatedPaymentIds GLOB '*[a-f]*' OR (fingerprint <> 'overpayment' AND fingerprint GLOB '*[a-f]*')") { Triple(it.getLong(0), it.getString(1), it.getString(2)) }.forEach { (id, f, p) ->
        fun known(l: String) = l.split(',').map { x -> if (x.toLongOrNull() != null) x else record(canonical(x))?.takeIf { !it.deleted }?.rowId?.toString() ?: x }
        val finding = if (f == "overpayment") f else known(f).let { l -> if (l.all { it.toLongOrNull() != null }) l.sortedBy(String::toLong) else l }.joinToString(",")
        run("UPDATE OR IGNORE reconciliation_issues SET fingerprint = ?, relatedPaymentIds = ? WHERE id = ?", finding, known(p).joinToString(","), id)
    }
    private fun forgetLoose(table: String, id: Long) = run("DELETE FROM sync_loose WHERE tableName = ? AND rowId = ?", table, id)

    /** Settled elsewhere: a version that contains the waiting one has arrived. */
    private fun closeConflicts(uuid: String, v: VersionVector) = rows("SELECT id, remoteVector FROM sync_conflicts WHERE resolvedAt IS NULL AND uuid = ?", uuid) { it.getLong(0) to VersionVector.parse(it.getString(1)) }
        .filter { it.second.compare(v) in setOf(Order.OLDER, Order.SAME) }.forEach { run("UPDATE sync_conflicts SET resolvedAt = ?, resolution = 'elsewhere' WHERE id = ?", time.nowMillis(), it.first) }

    private fun marked(name: String, uuid: String) = "$name (${uuid.take(4)})"
    /**
     * Two ids mean one record. Every phone settles on the smaller one, whatever the order it hears of it. If both exist here as rows, what belongs to the
     * second moves to the first; if one was deleted while the other lives, it lives. Returns the id that stays.
     */
    private fun sameRecord(a: String, b: String, told: Boolean): String {
        val x = canonical(a); val y = canonical(b); if (x == y) return x
        val first = minOf(x, y); val second = maxOf(x, y); val one = record(first); val two = record(second)
        run("INSERT OR REPLACE INTO sync_aliases (uuid, canonical, told) VALUES (?, ?, ?)", second, first, if (told) 1 else 0); run("UPDATE sync_loose SET uuid = ? WHERE uuid = ?", first, second)
        run("UPDATE sync_conflicts SET uuid = ? WHERE uuid = ?", first, second); run("UPDATE sync_conflicts SET parentUuid = ? WHERE parentUuid = ?", first, second)
        if (two == null) return first
        val v = vector(first).max(vector(second)); val base = base(second)
        if (one == null || (one.deleted && !two.deleted)) {
            if (one != null) { run("DELETE FROM sync_records WHERE uuid = ?", first); run("DELETE FROM sync_changes WHERE tableName = ? AND rowId = ?", one.table, one.rowId) }
            run("UPDATE sync_records SET uuid = ? WHERE uuid = ?", first, second); setVersion(first, v, base); if (one != null) touched(record(first)!!)
        } else if (!one.deleted && !two.deleted) {
            children[two.table].orEmpty().forEach { (t, p) -> run("UPDATE OR IGNORE `${t.name}` SET `${p.column}` = ? WHERE `${p.column}` = ?", one.rowId, two.rowId) }
            // Something of the second can't move because the first has the same (one bill number, one day): then the second stays, as a record of its own. Nothing is deleted.
            val left = children[two.table].orEmpty().filter { it.second.cascade || it.second.blocks }.flatMap { (t, p) -> rows("SELECT id FROM `${t.name}` WHERE `${p.column}` = ?", two.rowId) { t.name to it.getLong(0) } }
            if (left.isNotEmpty()) { val own = java.util.UUID.randomUUID().toString().replace("-", ""); run("UPDATE sync_records SET uuid = ? WHERE uuid = ?", own, second); touched(record(own)!!); left.forEach { (t, id) -> uuidOf(t, id)?.let { u -> touched(record(u)!!) } } }
            else { run("DELETE FROM `${two.table}` WHERE id = ?", two.rowId); writeSearch(two.table, two.rowId, null); run("DELETE FROM sync_changes WHERE tableName = ? AND rowId = ?", two.table, two.rowId); run("DELETE FROM sync_records WHERE uuid = ?", second) }
            setVersion(first, v, null); touched(record(first)!!)
        }
        run("DELETE FROM sync_versions WHERE uuid = ?", second); return first
    }

    /** Changed by the app itself: goes out with the next batch. */
    private fun touched(r: Rec) { run("UPDATE sync_records SET revision = revision + 1, deviceId = ?, updatedAt = ? WHERE uuid = ?", me, time.nowMillis(), r.uuid); setDirty(r.table, r.rowId, true) }

    /** A deletion of something this phone never had: remembered, so it can't come back by accident. */
    private fun tombstone(table: String, uuid: String, v: VersionVector, at: Long, by: String): Long {
        val id = maxOf(row("SELECT seq FROM sqlite_sequence WHERE name = ?", table) { it.getLong(0) } ?: 0, row("SELECT MAX(rowId) FROM sync_records WHERE tableName = ?", table) { it.getLong(0) } ?: 0) + 1
        // The number is used up, or a later record would take over the tombstone's place.
        run("DELETE FROM sqlite_sequence WHERE name = ?", table); run("INSERT INTO sqlite_sequence (name, seq) VALUES (?, ?)", table, id)
        run("INSERT INTO sync_records (tableName, rowId, uuid, revision, deviceId, updatedAt, deletedAt) VALUES (?, ?, ?, 1, ?, ?, ?)", table, id, uuid, by, at, at); setVersion(uuid, v, null)
        return id
    }

    /** Local column values of a travelling record. Late references not here yet become null and go to [late]. */
    private fun local(t: Table, cols: JsonObject, late: (String, String) -> Unit): Map<String, Any?> = t.columns.associate { col ->
        val raw = (cols[col.name] as? JsonPrimitive)?.contentOrNull
        var v: Any? = raw?.let { translate(t, col.name, it, { k -> cols[k]?.jsonPrimitive?.contentOrNull }) { _, u ->
            val r = record(canonical(u))
            // A deleted target keeps its number for the history; a real reference needs a living one.
            if (r != null && (!r.deleted || t.name == "audit_log")) "${r.rowId}" else { if (isLoose(t, col.name) || t.parents.any { p -> p.column == col.name }) late(col.name, u); null }
        } }?.let { if (col.text) it else it.toLong() }
        if (v == null && col.required) v = if (col.text) "" else 0L
        col.name to v
    }

    private fun insert(t: Table, cols: JsonObject, id: Long?, fixups: (String, String, Long) -> Unit): Long {
        val missing = ArrayList<Pair<String, String>>()
        val values = local(t, cols) { c, target -> missing += c to target }.filter { (k, _) -> k in cols || t.columns.first { it.name == k }.let { it.required && !it.hasDefault } }
        val names = values.keys.toList() + if (id != null) listOf("id") else emptyList()
        val made = sql.compileStatement("INSERT OR ABORT INTO `${t.name}` (${names.joinToString { "`$it`" }}) VALUES (${names.joinToString { "?" }})").use { s ->
            (values.values.toList() + if (id != null) listOf(id) else emptyList()).forEachIndexed { i, v -> when (v) { null -> s.bindNull(i + 1); is Long -> s.bindLong(i + 1, v); else -> s.bindString(i + 1, v as String) } }
            s.executeInsert()
        }
        missing.forEach { (c, target) -> fixups(c, target, made) }
        return made
    }

    /** Another row with the same natural key, or null. */
    private fun collision(t: Table, cols: JsonObject, self: Long?): Long? {
        val values = local(t, cols) { _, _ -> }
        return t.unique.firstNotNullOfOrNull { index -> if (index.any { values[it] == null }) null else row("SELECT id FROM `${t.name}` WHERE ${index.joinToString(" AND ") { "`$it` = ?" }} AND id <> ?", *index.map { values[it] }.toTypedArray(), self ?: -1L) { it.getLong(0) } }
    }

    // ---- Decisions --------------------------------------------------------------------------------------------------------------------------------

    private class Conflict(val id: Long, val table: String, val uuid: String, val kind: String, val parent: String, val vector: VersionVector, val remote: JsonObject?, val search: JsonObject?, val by: String, val at: Long)
    private fun conflicts(where: String, vararg args: Any?) = rows("SELECT id, tableName, uuid, kind, parentUuid, remoteVector, remoteJson, searchJson, remoteDeviceId, detectedAt FROM sync_conflicts WHERE resolvedAt IS NULL AND $where", *args) {
        Conflict(it.getLong(0), it.getString(1), canonical(it.getString(2)), it.getString(3), canonical(it.getString(4)), VersionVector.parse(it.getString(5)), it.getString(6).takeIf { s -> s.isNotEmpty() }?.let(::json), it.getString(7).takeIf { s -> s.isNotEmpty() }?.let(::json), it.getString(8), it.getLong(9)) }

    /**
     * Carries out the owner's decision and passes it on: the result contains both versions' history, so the other phone takes it without asking again.
     * Returns null when done, else why it isn't possible as things are; then nothing has changed.
     */
    suspend fun resolve(conflictId: Long, decision: Decision, report: ApplyReport = ApplyReport()): String? = try {
        transaction {
            val c = conflicts("id = ?", conflictId).firstOrNull() ?: return@transaction null
            val keepMine = decision == Decision.THIS_PHONE
            when (c.kind) {
                "DELETED_THERE" -> {
                    val group = listOf(c) + conflicts("kind = 'WAITING' AND parentUuid = ? AND remoteJson = ''", c.uuid)
                    group.forEach { settle(it) }
                    if (keepMine) group.forEach { g -> record(g.uuid)?.let { if (!it.deleted) touched(it) } }
                    // The app's own deletion: triggers leave a tombstone for everything that goes.
                    else record(c.uuid)?.let { r ->
                        if (r.table == "attachments") row("SELECT relativePath, thumbnailPath FROM attachments WHERE id = ?", r.rowId) { it.getString(0) to it.getString(1) }?.let(report.orphanFiles::add)
                        run("DELETE FROM `${r.table}` WHERE id = ?", r.rowId); writeSearch(r.table, r.rowId, null) }
                }
                "DELETED_HERE" -> { settle(c); if (keepMine) touched(record(c.uuid)!!) else { revive(c.uuid); takeOver(c) } }
                "PARENT_DELETED" -> if (keepMine) discard(c) else revive(c.parent)
                "DUPLICATE" -> when (decision) {
                    Decision.THIS_PHONE -> discard(c)
                    Decision.OTHER_PHONE -> {
                        val t = tables.getValue(c.table); val mine = applying { collision(t, c.remote!!, null) }
                        if (mine != null) { run("DELETE FROM `${c.table}` WHERE id = ?", mine); writeSearch(c.table, mine, null) }
                        settle(c, version = false); applying { incoming(c, report) }
                    }
                    Decision.BOTH -> {
                        val column = SyncRules.nameColumn(c.table); val name = marked(c.remote!!.getValue(column).jsonPrimitive.content, c.uuid)
                        settle(c, version = false); applying { incoming(c, report, JsonObject(c.remote + (column to JsonPrimitive(name)))) }; touched(record(c.uuid)!!)
                    }
                }
                else -> { // EDIT
                    settle(c); if (keepMine) touched(record(c.uuid)!!) else takeOver(c)
                }
            }
            applying { Applier(emptyList(), report).retry() }
            null
        }
    } catch (e: SQLiteConstraintException) { android.util.Log.w("BLSync", "decision not possible: ${e.message}"); "Other records on this phone still use it. Remove or change those first." } catch (e: IllegalStateException) { e.message ?: "That isn't possible" }

    /** Marks as decided; from now on this record contains the other version's history. */
    private fun settle(c: Conflict, version: Boolean = true) {
        if (version) setVersion(c.uuid, vector(c.uuid).max(c.vector), null)
        run("UPDATE sync_conflicts SET resolvedAt = ?, resolution = 'decided' WHERE id = ?", time.nowMillis(), c.id)
        if (version) closeConflicts(c.uuid, vector(c.uuid))
    }
    /** A record kept back until now. */
    private fun incoming(c: Conflict, report: ApplyReport, cols: JsonObject = c.remote!!) = Applier(listOf(In(c.table, c.uuid, c.vector, c.at, false, cols, c.search, c.by)), report).run()
    /** The other phone's version replaces the one here. */
    private fun takeOver(c: Conflict) {
        val t = tables.getValue(c.table); val r = record(c.uuid)!!; val cols = canonicalRefs(t, c.remote!!)
        check(collision(t, cols, r.rowId) == null) { "Another record here already has this name or number. Rename it first." }
        val late = ArrayList<Fixup>(); val values = local(t, cols) { k, u -> late += Fixup(t.name, r.rowId, k, u) }.filter { it.key in cols }
        applying { forgetLoose(t.name, r.rowId); run("UPDATE `${t.name}` SET ${values.keys.joinToString { "`$it` = ?" }} WHERE id = ?", *values.values.toTypedArray(), r.rowId); settleReferences(late) }
        setVersion(c.uuid, vector(c.uuid), cols); writeSearch(c.table, r.rowId, c.search); touched(r)
    }
    /** The other phone's new record isn't wanted: it is deleted there too, with what belongs to it. */
    private fun discard(c: Conflict) {
        val at = time.nowMillis(); run("UPDATE sync_conflicts SET resolvedAt = ?, resolution = 'decided' WHERE id = ?", at, c.id)
        val r = record(c.uuid); if (r == null) setDirty(c.table, tombstone(c.table, c.uuid, c.vector, at, me), true) else { setVersion(c.uuid, vector(c.uuid).max(c.vector), null); touched(r) }
        conflicts("kind = 'WAITING' AND parentUuid = ?", c.uuid).forEach(::discard)
    }

    /** Brings back a deleted record as last exchanged, with the parents it needs and everything that was deleted along with it. */
    private fun revive(uuid: String) {
        val r = record(uuid) ?: return; if (!r.deleted) return
        val old = checkNotNull(base(uuid)) { "The deleted record can't be brought back" }; val t = tables.getValue(r.table)
        t.parents.filter { it.cascade || it.blocks }.forEach { p -> old[p.column]?.jsonPrimitive?.contentOrNull?.let { revive(canonical(it)) } }
        if (record(uuid)?.deleted != true) return // came back together with its parent
        applying {
            check(collision(t, old, r.rowId) == null) { "Another record here already has this name or number. Rename it first." }
            val late = ArrayList<Fixup>(); insert(t, old, r.rowId) { k, u, id -> late += Fixup(t.name, id, k, u) }
            run("UPDATE sync_records SET deletedAt = NULL WHERE uuid = ?", uuid); settleReferences(late)
        }
        touched(r)
        // SQLite deletes a tree in one statement, so its tombstones carry the same second.
        rows("SELECT s.uuid, s.tableName, v.base FROM sync_records s JOIN sync_versions v ON v.uuid = s.uuid WHERE s.deletedAt BETWEEN ? AND ? AND v.base IS NOT NULL", r.deletedAt - 2_000, r.deletedAt + 2_000) { Triple(it.getString(0), it.getString(1), it.getString(2)) }
            .filter { (_, table, b) -> uuid in b && tables.getValue(table).parents.any { p -> p.cascade && json(b)[p.column]?.jsonPrimitive?.contentOrNull?.let(::canonical) == uuid } }.forEach { revive(it.first) }
    }

    /** Text of the reference [uuid] for the comparison screen: its name, or null. */
    suspend fun describe(uuid: String): String? = db.withTransaction {
        record(canonical(uuid))?.let { r -> tables.getValue(r.table).columns.map { it.name }.let { names -> listOf("name", "title", "code", "billNumber", "element", "originalName").firstOrNull { it in names } }?.let { col -> row("SELECT `$col` FROM `${r.table}` WHERE id = ?", r.rowId) { it.getString(0) } } }
    }
    /** Every record under its permanent id, without what may differ between phones: two phones in step have the same. */
    suspend fun contents(): Map<String, String> = db.withTransaction {
        rows("SELECT tableName, rowId, uuid FROM sync_records WHERE deletedAt IS NULL") { Triple(it.getString(0), it.getLong(1), it.getString(2)) }.associate { (t, id, u) ->
            val row = checkNotNull(read(t, id)) { "$t $id has an identity but no row" }; "$t $u" to JsonObject(row.filterKeys { it in SyncRules.differences(t, JsonObject(emptyMap()), row) }).toString() }
    }
    fun isReference(table: String, column: String) = tables[table]?.let { isReference(it, column) } == true

    private fun hash(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private companion object { const val FORMAT = 1; const val PART = 512 * 1024 }
}
