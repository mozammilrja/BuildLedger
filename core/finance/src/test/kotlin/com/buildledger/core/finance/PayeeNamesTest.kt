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

    @Test fun nobody_whenItCouldBeSeveral_orSomebodyElse() {
        for (t in listOf("", "   ", "Mistri", "Labour", "labour payment", "Ram", "Rameshwar", "Ramesh Kumar", "Ramesh and Suresh", "Gupta Traders", "3 days", "-")) assertNull(t, meant(t, *crew))
        assertNull(meant("Ramesh", "Ramesh Mistri", "Ramesh Labour")); assertNull("two with exactly this name", meant("Ramesh", "Ramesh", "Ramesh", "Suresh")); assertNull(meant("Ramesh"))
        assertEquals("the exact name wins over a longer one", "Ramesh", meant("Ramesh", "Ramesh", "Ramesh Mistri"))
    }
}
