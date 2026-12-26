package com.buildledger.core.finance

/** Who is meant by a name typed on a payment ("Paid to: ramesh"). Only ever a suggestion for a person to confirm: money is never given to anybody because of a name. */
object PayeeNames {
    /** Words that say what somebody does, not who it is. */
    private val WORK = setOf("labour", "labor", "labourer", "labourers", "mistri", "mistry", "mistris", "mason", "helper", "helpers", "worker", "workers", "contractor", "thekedar", "team", "group", "wage", "wages", "payment", "advance", "mr", "mrs", "ji", "for", "and", "to", "the", "of")

    /**
     * The one of [people] that [typed] can only mean, or null when it is nobody or could be several: somebody with exactly this name, else the only one whose name has
     * all the typed words ("Ramesh" for Ramesh Mistri), or whose whole name is among them ("Ramesh Mistri, 3 days").
     */
    fun <T> meant(typed: String, people: Collection<T>, name: (T) -> String): T? {
        val t = words(typed); if (t.isEmpty()) return null; val named = people.map { it to words(name(it)) }.filter { it.second.isNotEmpty() }
        val same = named.filter { it.second == t }; if (same.isNotEmpty()) return same.singleOrNull()?.first
        val who = t.filterNot { it in WORK }
        return named.filter { (_, n) -> who.isNotEmpty() && n.containsAll(who) || n.any { it !in WORK } && t.containsAll(n) }.singleOrNull()?.first
    }

    private fun words(s: String): List<String> = s.lowercase().split(Regex("[\\s.,;:/()+&–—-]+")).filter { it.isNotEmpty() }
}
