package com.buildledger.core.finance

/** Who is meant by a name typed on a payment ("Paid to: ramesh"). Only ever a suggestion for a person to confirm: money is never given to anybody because of a name. */
object PayeeNames {
    /** What a reference is made of when it says how something was paid and not to whom: "UPI 4417", "cash", "NEFT ref 0091". */
    private val HOW = setOf("upi", "neft", "imps", "rtgs", "cash", "cheque", "check", "bank", "transfer", "gpay", "google", "pay", "phonepe", "paytm", "bhim", "ref", "reference", "no", "nr", "txn", "id", "utr", "voucher", "receipt", "paid", "rs", "inr")

    /**
     * Who probably got a payment that was recorded without the worker: whom the name says ([payee], "Paid to"), else a name in the [note]. When nothing of all that says
     * anything about a person, the only one of [people] who can have got it.
     */
    fun <T> likely(payee: String, note: String, people: Collection<T>, name: (T) -> String): T? =
        if (payee.isNotBlank()) meant(payee, people, name) else meant(note, people, name) ?: people.singleOrNull()?.takeIf { words(note).all { w -> w in HOW || w in WORK || w.any(Char::isDigit) } }

    /** Words that say what somebody does, not who it is. */
    private val WORK = setOf("labour", "labor", "labourer", "labourers", "mistri", "mistry", "mistris", "mason", "helper", "helpers", "worker", "workers", "contractor", "thekedar", "team", "group", "wage", "wages", "salary", "payment", "advance", "balance", "settlement", "day", "days", "daily", "week", "weekly", "month", "half", "full", "work", "majdoori", "mazdoori", "dihadi", "dihari", "mr", "mrs", "ji", "for", "and", "to", "the", "of")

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
