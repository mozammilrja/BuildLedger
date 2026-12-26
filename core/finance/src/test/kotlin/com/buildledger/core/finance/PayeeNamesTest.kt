package com.buildledger.core.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Whom a name typed on a payment means. In doubt nobody: a person is asked in any case, and a wrong suggestion is worse than none. */
class PayeeNamesTest {
    private fun meant(typed: String, vararg people: String) = PayeeNames.meant(typed, people.toList()) { it }
    private val crew = arrayOf("Ramesh Mistri", "Suresh Labour", "Ganesh Mistri")

    @Test fun theSameName_howeverItIsWritten() {
        for (t in listOf("Ramesh Mistri", "ramesh mistri", "  RAMESH   Mistri ", "Ramesh-Mistri", "Ramesh Mistri.")) assertEquals(t, "Ramesh Mistri", meant(t, *crew))
        assertEquals("Mistri", meant("mistri", "Mistri", "Ramesh")); assertEquals("रमेश", meant("रमेश", "रमेश", "Ramesh"))
    }

    @Test fun aShortName_orMoreWords_whenOnlyOneFits() {
        assertEquals("Ramesh Mistri", meant("Ramesh", *crew)); assertEquals("Suresh Labour", meant("suresh ji", *crew)); assertEquals("Ramesh Mistri", meant("Ramesh Mistri, 3 days", *crew)); assertEquals("Ganesh Mistri", meant("advance to Ganesh", *crew))
        assertEquals("Anil", meant("Anil Kumar", "Anil", "Sunil"))
    }

    /** Without "Paid to", the note may say it, or it is clear because only one person worked there. */
    @Test fun aPaymentWithoutAName() {
        fun likely(payee: String, note: String, vararg people: String) = PayeeNames.likely(payee, note, people.toList()) { it }
        assertEquals("Ganesh Mistri", likely("", "cash voucher, Ganesh Mistri", *crew)); assertEquals("Ganesh Mistri", likely(" ", "ganesh", *crew)); assertEquals("the name counts, not the note", "Ramesh Mistri", likely("Ramesh", "Ganesh Mistri", *crew))
        for (n in listOf("", "UPI 5520", "cash", "NEFT ref no. 0091", "advance", "3 days")) { assertEquals(n, "Ganesh Mistri", likely("", n, "Ganesh Mistri")); assertNull(n, likely("", n, *crew)) }
        for (n in listOf("Raju", "for Raju 3 days", "diesel")) assertNull(n, likely("", n, "Ganesh Mistri")); assertNull(likely("Raju", "", "Ganesh Mistri")); assertNull(likely("", ""))
    }

    @Test fun nobody_whenItCouldBeSeveral_orSomebodyElse() {
        for (t in listOf("", "   ", "Mistri", "Labour", "labour payment", "Ram", "Rameshwar", "Ramesh Kumar", "Ramesh and Suresh", "Gupta Traders", "3 days", "-")) assertNull(t, meant(t, *crew))
        assertNull(meant("Ramesh", "Ramesh Mistri", "Ramesh Labour")); assertNull("two with exactly this name", meant("Ramesh", "Ramesh", "Ramesh", "Suresh")); assertNull(meant("Ramesh"))
        assertEquals("the exact name wins over a longer one", "Ramesh", meant("Ramesh", "Ramesh", "Ramesh Mistri"))
    }
}
