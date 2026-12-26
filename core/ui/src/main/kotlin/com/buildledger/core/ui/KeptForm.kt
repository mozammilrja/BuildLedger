package com.buildledger.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import kotlin.reflect.KProperty

/**
 * Keeps the entries of a form when Android closes the app in the background, so the form is as it was left when the person comes back.
 *
 * Only what was entered is kept, as plain text, in the state Android holds for this screen while the app is in the recents; it is gone with the screen. Records and
 * sums are never kept: they are loaded and calculated again. A form first loads what it shows, then puts [entries] over it, then calls [keep].
 */
class KeptForm(private val handle: SavedStateHandle) {
    /** What was entered before the app was closed; null when the form is opened afresh. */
    val entries: Entries? = handle.get<HashMap<String, String>>(ENTRIES)?.let(::Entries)

    private val returned = handle.contains(OPERATION)

    /** One number for this entry, the same after the app was closed: whatever was being saved at that moment is recorded once. */
    val operationId: String = handle.get<String>(OPERATION) ?: UUID.randomUUID().toString().also { handle[OPERATION] = it }

    /**
     * The record this form made just before Android closed the app, or null. The form is done then and goes on as after saving: shown again with its entries, it would
     * look unsaved, and a change made in it would be taken for the same entry. [find] looks for the number among the operations carried out.
     */
    suspend fun recorded(find: suspend (String) -> Long?): Long? = if (returned) find(operationId) else null

    fun <S> keep(scope: CoroutineScope, state: StateFlow<S>, entries: (S) -> Map<String, Any?>) {
        scope.launch { state.collect { s -> handle[ENTRIES] = HashMap(entries(s).entries.mapNotNull { (k, v) -> v?.let { k to "$it" } }.toMap()) } }
    }

    class Entries(private val map: Map<String, String>) {
        operator fun get(key: String): String? = map[key]
        /** An entry that was there but empty is not the same as none: it was cleared on purpose. */
        fun text(key: String, otherwise: String): String = map[key] ?: otherwise
        fun id(key: String): Long? = map[key]?.toLongOrNull()
        fun date(key: String): LocalDate? = map[key]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        fun yes(key: String, otherwise: Boolean): Boolean = map[key]?.toBooleanStrictOrNull() ?: otherwise
        inline fun <reified E : Enum<E>> choice(key: String, otherwise: E): E = this[key]?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: otherwise
        /** All entries whose name begins with [prefix], without it. */
        fun under(prefix: String): Map<String, String> = map.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }
    }

    private companion object { const val ENTRIES = "kept.entries"; const val OPERATION = "kept.operation" }
}

/**
 * Which of [rows] a dialog is open for, or which one was chosen in it, kept by its number: it is there again after Android closed the app. What is typed in such a
 * dialog is kept with `rememberSaveable`; both or neither, because entries that are kept while their dialog isn't turn up in the next one, for another record.
 *
 * [new] makes the empty record behind an "Add" button, which has the number 0.
 */
@Composable
fun <T : Any> rememberOpen(rows: List<T>, new: () -> T? = { null }, id: (T) -> Long): OpenRecord<T> = OpenRecord(rememberSaveable { mutableStateOf<Long?>(null) }, rows, new, id)

class OpenRecord<T : Any>(private val open: MutableState<Long?>, private val rows: List<T>, private val new: () -> T?, private val id: (T) -> Long) {
    operator fun getValue(owner: Any?, property: KProperty<*>): T? = open.value?.let { n -> if (n == 0L) new() else rows.firstOrNull { id(it) == n } }
    operator fun setValue(owner: Any?, property: KProperty<*>, record: T?) { open.value = record?.let(id) }
}
