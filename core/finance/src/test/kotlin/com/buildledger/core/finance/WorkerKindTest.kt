package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.Trades
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.model.WorkerRole.HELPER
import com.buildledger.core.model.WorkerRole.LABOUR
import com.buildledger.core.model.WorkerRole.MISTRI
import com.buildledger.core.model.WorkerRole.OTHER
import com.buildledger.core.model.WorkerRole.PAINTER
import com.buildledger.core.model.sumOfMoney
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import kotlin.random.Random

/** Kinds of worker the user names: the name is shown, and what it counts as decides where the wages stand. No amount ever depends on it. */
class WorkerKindTest {
    private fun r(v: Long) = Money.rupees(v)
    private fun day(worker: Long, role: WorkerRole, own: String, rate: Long, fraction: String = "1") = AttendanceLine(worker, role, BigDecimal(fraction), dailyRate = r(rate), trade = own)
    private fun work(vararg l: AttendanceLine, pricing: PricingMethod = PricingMethod.DAILY_WAGE) = AccountInputs(1, "Painting", pricing, contractAmount = r(20_000), attendance = l.toList())
    private fun share(i: AccountInputs, percent: Int = 0) = CategoryMath.work(i, FinancialEngine.summarize(i), percent, false, null, Money.ZERO, Money.ZERO)

    @Test fun aTypedName_isShown_andAKnownOneIsRecognised() {
        fun typed(n: String, labour: Boolean? = null, vararg used: WorkerKind) = WorkerKind.typed(n, labour, used.toList())
        assertEquals("Putty mistri", typed("  Putty   mistri ").label); assertEquals(OTHER, typed("Putty mistri").role); assertEquals("a kind the app knows is that kind", WorkerKind(PAINTER), typed("painter")); assertEquals("", typed("PAINTER").own)
        assertEquals(WorkerKind(MISTRI), typed("Mason")); assertEquals(WorkerKind(LABOUR), typed("labour")); assertEquals(WorkerKind(HELPER), typed("Helper"))
        // What a name usually is, as long as nobody says something else.
        assertEquals(LABOUR, typed("Site cleaner").role); assertEquals(LABOUR, typed("Night watchman").role); assertEquals(OTHER, typed("Bar bender").role); assertEquals(LABOUR, typed("Bar bender", true).role); assertEquals(OTHER, typed("Night watchman", false).role)
        val asLabour = typed("Painter", true); assertEquals("the user says so", LABOUR to "Painter", asLabour.role to asLabour.label); assertNotEquals(WorkerKind(PAINTER), asLabour)
        // Somebody has it already: one spelling, and what it counts as.
        val bender = WorkerKind(LABOUR, "Bar Bender"); val again = typed("bar bender", null, bender); assertEquals("Bar Bender" to LABOUR, again.label to again.role); assertEquals(OTHER, typed("bar bender", false, bender).role)
        assertEquals("nothing typed", WorkerKind(OTHER), typed("  ")); assertEquals(WorkerKind(LABOUR), typed("", true, bender, WorkerKind(MISTRI))); assertEquals("Other", typed("other").label); assertEquals(WorkerKind.LONGEST, typed("x".repeat(80)).own.length)
    }

    @Test fun theSameName_isOneKind_inAKnownOrder() {
        assertEquals(WorkerKind(OTHER, "Bar bender"), WorkerKind(OTHER, "BAR  bender ")); assertEquals(1, setOf(WorkerKind(OTHER, "a b"), WorkerKind(OTHER, "A B")).size); assertNotEquals(WorkerKind(OTHER, "Guard"), WorkerKind(LABOUR, "Guard")); assertNotEquals(WorkerKind(OTHER), WorkerKind(OTHER, "Guard"))
        assertEquals(listOf("Mistri", "Labour", "Painter", "Other", "Bar bender", "putty mistri"), listOf(WorkerKind(OTHER, "putty mistri"), WorkerKind(PAINTER), WorkerKind(OTHER), WorkerKind(LABOUR), WorkerKind(LABOUR, "Bar bender"), WorkerKind(MISTRI)).sortedWith(WorkerKind.ORDER).map { it.label })
        assertEquals("a kept filter finds it again", WorkerKind(OTHER, "Bar bender").key, WorkerKind.of(OTHER, "bar BENDER").key); assertEquals("MISTRI", WorkerKind(MISTRI).key); assertEquals("not again and again", true, WorkerKind.of(MISTRI, "") === WorkerKind.of(MISTRI, " "))
    }

    @Test fun everyKind_hasItsOwnLine_andTheSumsStay() {
        val s = share(work(day(1, PAINTER, "", 900), day(2, OTHER, "Putty mistri", 700), day(3, OTHER, "putty MISTRI", 800, "0.5"), day(4, LABOUR, "Beldar", 450), day(5, LABOUR, "", 500), day(5, LABOUR, "", 500)), percent = 50)
        assertEquals(listOf("Labour" to r(1_000), "Beldar" to r(450)), s.kinds(true).map { (k, c) -> k.label to c.wages }); assertEquals(listOf("Painter" to r(900), "Putty mistri" to r(1_100)), s.kinds(false).map { (k, c) -> k.label to c.wages })
        assertEquals(BigDecimal("1.5"), s.kinds(false)[1].second.days); assertEquals(r(1_450) to r(2_000), s.labour.wages to s.mistri.wages); assertEquals(r(3_450), s.total); assertEquals("the same rate for all of a kind, else none", listOf(r(500), r(450), r(900), null), (s.kinds(true) + s.kinds(false)).map { it.second.rate }); assertEquals(null, s.labour.rate); assertEquals("half done: as much again", r(1_450) to r(2_000), s.toCome.labour to s.toCome.mistri)
        // An agreed price: their days are there, their wages cost nothing extra.
        val agreed = share(work(day(2, OTHER, "Putty mistri", 700), pricing = PricingMethod.FIXED)); assertEquals(Money.ZERO, agreed.mistri.wages); assertEquals(BigDecimal.ONE, agreed.kinds(false).single().second.days); assertEquals(r(20_000), agreed.total)
        // Two works of one category: one line for each kind.
        val both = CategoryMath.together(listOf(s, share(work(day(6, OTHER, "Putty Mistri", 700))))); assertEquals(listOf("Painter" to r(900), "Putty mistri" to r(1_800)), both.kinds(false).map { (k, c) -> k.label to c.wages }); assertEquals(r(4_150), both.total)
    }

    @Test fun howManyOfEachWereThere() {
        fun fact(id: Long, worker: Long, role: WorkerRole, own: String, fraction: String) = AttendanceFact(id, 1, 100, day(worker, role, own, 700, fraction))
        val there = listOf(fact(1, 1, OTHER, "Putty mistri", "1"), fact(2, 2, OTHER, "Putty mistri", "0"), fact(3, 3, LABOUR, "Beldar", "1")); val roster = mapOf(1L to WorkerKind(OTHER, "Putty mistri"), 2L to WorkerKind(OTHER, "Putty mistri"), 4L to WorkerKind(MISTRI))
        assertEquals(listOf(RoleHeadcount(WorkerKind(MISTRI), 0, 1), RoleHeadcount(WorkerKind(LABOUR, "Beldar"), 1, 1), RoleHeadcount(WorkerKind(OTHER, "Putty mistri"), 1, 2)), WorkforceMath.headcount(there, roster))
        val split = WorkforceMath.skillSplit(there); assertEquals(BigDecimal.ONE to BigDecimal.ONE, split.skilledDays to split.generalDays); assertEquals(r(700) to r(700), split.skilledWage to split.generalWage)
    }

    /** For every kind of work the right people are proposed first, labour and helpers always, and each of them is in the whole list. */
    @Test fun whoDoesWhichWork() {
        fun first(work: String) = Trades.of(work).first().label
        assertEquals(listOf("Tile mistri", "Plumber", "Electrician", "Painter", "Plaster mistri", "Mistri", "Mistri", "Bar bender", "Carpenter", "Waterproofing mistri", "Welder", "Driver", "Machine operator", "Machine operator", "Mistri"),
            listOf("Tiles & flooring", "Plumbing", "Electrical", "Painting & putty", "Plastering", "Brickwork", "Foundation & RCC", "Steel & shuttering", "Carpentry", "Waterproofing", "Fabrication", "Transport", "Equipment rental", "Excavation", "Labour & Mistri").map(::first))
        assertEquals(listOf("Tile mistri", "Tile helper", "Marble mistri", "Granite mistri", "Labour", "Helper"), Trades.of("Tiles & flooring", "Kitchen").map { it.label }); assertEquals("its own name, where the category says nothing", "Plumber", Trades.of("Labour & Mistri", "Plumbing ground floor").first().label); assertEquals(listOf("Plumber", "Plumber helper", "Pipe fitter", "Labour", "Helper"), Trades.of("PLUMBING").map { it.label }); assertEquals(listOf("Painter", "Putty mistri", "Painter helper", "Labour", "Helper"), Trades.of("Putty").map { it.label }); assertEquals("nothing known about it", listOf("Mistri", "Labour", "Helper"), Trades.of("Something else").map { it.label })
        assertEquals("no name twice", Trades.ALL.size, Trades.ALL.map { it.label.lowercase() }.toSet().size); assertTrue(Trades.ALL.all { it.label.length <= WorkerKind.LONGEST }); assertTrue(Trades.ALL.size > 40); assertTrue("helpers are labour, mistris aren't", Trades.ALL.all { it.role.isLabour == (it.label.endsWith("elper") || it.label in listOf("Labour", "Concrete labour", "Loader", "Watchman", "Cleaner")) })
        assertTrue("every known kind but \"Other\"", WorkerRole.entries.filter { it != OTHER }.all { WorkerKind(it) in Trades.ALL }); assertTrue(Trades.ALL.all { WorkerKind.typed(it.label.uppercase(), null, Trades.ALL) == it })
    }

    /** Whatever people are called, what the work costs and what is due is the same to the paisa. */
    @Test fun namesNeverChangeAnAmount() = repeat(300) { seed ->
        val x = Random(seed); val names = listOf("", "Putty mistri", "putty mistri", "Bar bender", "Guard"); val pricing = PricingMethod.entries.random(x)
        val named = List(x.nextInt(0, 12)) { val own = names.random(x); AttendanceLine(it.toLong(), if (own.isEmpty()) WorkerRole.entries.random(x) else listOf(LABOUR, OTHER).random(x), listOf("0", "0.5", "1", "1.25").random(x).toBigDecimal(), overtimeHours = BigDecimal(x.nextInt(0, 4)), dailyRate = r(x.nextLong(300, 1_200)), overtimeRatePerHour = r(x.nextLong(0, 150)), includedInContract = x.nextInt(5) == 0, trade = own) }
        val a = AccountInputs(1, "W", pricing, unitRate = r(65), measuredQuantity = BigDecimal(100), contractAmount = r(40_000), attendance = named); val b = a.copy(attendance = named.map { it.copy(trade = "") }); val one = FinancialEngine.summarize(a); val two = FinancialEngine.summarize(b)
        assertEquals(two.copy(wages = null), one.copy(wages = null)); assertEquals(two.wages?.total, one.wages?.total); assertEquals(two.wages?.byRole, one.wages?.byRole); assertEquals(one.wages?.total ?: Money.ZERO, one.wages?.byKind.orEmpty().values.sumOfMoney { it.amount })
        val s = share(a, 40); val t = share(b, 40); assertEquals(t.labour.wages to t.mistri.wages, s.labour.wages to s.mistri.wages); assertEquals(t.total to t.toCome, s.total to s.toCome); assertEquals(one.totalCost, s.account)
        assertTrue("everybody is in exactly one line", (s.kinds(true) + s.kinds(false)).sumOf { it.second.days }.compareTo(named.sumOf { it.fraction }) == 0)
    }
}
