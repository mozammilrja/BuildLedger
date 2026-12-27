package com.buildledger.core.model

/**
 * What somebody does on the site: a kind the app knows ([role]), or whatever the user calls it ([own]), such as "Putty mistri" or "Bar bender". With a typed name
 * [role] only says where the wages belong: [WorkerRole.LABOUR] to labour, [WorkerRole.OTHER] to the mistris and other trades.
 *
 * Two of them are the same whether they are written in capitals or not.
 */
class WorkerKind(val role: WorkerRole, own: String = "") {
    val own: String = tidy(own)

    /** What people read everywhere. */
    val label: String get() = own.ifEmpty { role.label }

    /** The same for the same kind, for a filter that is kept when the app is closed. */
    val key: String = if (this.own.isEmpty()) role.name else "${role.name}:${this.own.lowercase()}"

    override fun equals(other: Any?): Boolean = other is WorkerKind && other.key == key
    override fun hashCode(): Int = key.hashCode()
    override fun toString(): String = label

    companion object {
        /** The longest name that still fits next to a wage. */
        const val LONGEST = 30

        /** The known kinds in their usual order, behind them the typed ones by name. */
        val ORDER: Comparator<WorkerKind> = compareBy({ if (it.own.isEmpty()) it.role.ordinal else Int.MAX_VALUE }, { it.own.lowercase() }, { it.role.ordinal })

        private val SPACES = Regex("\\s+")
        private fun tidy(s: String) = if (s.isEmpty()) s else s.trim().replace(SPACES, " ")

        /** There are as many attendance lines as days, but only a few kinds. */
        private val known = WorkerRole.entries.map { WorkerKind(it) }
        fun of(role: WorkerRole, own: String): WorkerKind = if (own.isBlank()) known[role.ordinal] else WorkerKind(role, own)

        /** What people also write for a kind the app knows. */
        private val ALSO = mapOf("mistry" to WorkerRole.MISTRI, "mason" to WorkerRole.MISTRI, "labor" to WorkerRole.LABOUR, "labourer" to WorkerRole.LABOUR)
        /** Whoever has one of these in the name of their work is labour, unless the user says something else. */
        private val LABOUR = setOf("labour", "labor", "labourer", "helper", "beldar", "coolie", "majdoor", "mazdoor", "loader", "cleaner", "sweeper", "watchman", "guard", "chowkidar")

        /**
         * What a typed [name] means. A kind the app knows is that kind, a name somebody has already ([used]) keeps its spelling, and only everything else is new.
         * [labour] is what the user says it counts as, null as long as they haven't: then it is what this name usually is.
         */
        fun typed(name: String, labour: Boolean?, used: Collection<WorkerKind> = emptyList()): WorkerKind {
            val n = tidy(name).take(LONGEST).trim(); if (n.isEmpty()) return of(if (labour == true) WorkerRole.LABOUR else WorkerRole.OTHER, "")
            val same = known.firstOrNull { it.label.equals(n, ignoreCase = true) } ?: ALSO[n.lowercase()]?.let { of(it, "") } ?: used.firstOrNull { it.own.equals(n, ignoreCase = true) }
            return if (same != null && (labour == null || same.role.isLabour == labour)) same else WorkerKind(if (labour ?: n.lowercase().split(' ').any { it in LABOUR }) WorkerRole.LABOUR else WorkerRole.OTHER, n)
        }
    }
}
