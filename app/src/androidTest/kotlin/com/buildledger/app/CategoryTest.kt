package com.buildledger.app

import com.buildledger.core.navigation.S082AccountLedgerDetail
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.data.repo.LedgerRepository
import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.MeasurementEntity
import com.buildledger.core.database.entity.MeasurementSectionEntity
import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.navigation.S026AllConstructionWork
import com.buildledger.core.navigation.S029CreateWorkAccount
import com.buildledger.core.navigation.S041AllWorkersContractors
import com.buildledger.core.navigation.S042AddWorker
import com.buildledger.core.navigation.S043EditWorker
import com.buildledger.core.navigation.S062MistriVsLabourBreakdown
import com.buildledger.core.navigation.S067DailySiteHeadcountReport
import com.buildledger.core.navigation.S295WagesToPay
import com.buildledger.core.navigation.S297WorkByCategory
import com.buildledger.core.navigation.S298WorkCategory
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject
import kotlin.reflect.KClass

/** Work by category, through the real screens: tiles from the first day and the first box to the final cost for each sq ft. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class CategoryTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var sample: SampleHouse
    @Inject lateinit var finance: FinanceRepository
    @Inject lateinit var site: SiteRepository
    @Inject lateinit var db: BuildLedgerDatabase
    @Inject lateinit var projects: ProjectRepository
    @Inject lateinit var workforce: WorkforceRepository
    @Inject lateinit var ledger: LedgerRepository
    private var project = 0L; private var newest = 0L

    @Before fun setUp(): Unit = runBlocking { hilt.inject(); sample.settings(); project = sample.build(); newest = number("SELECT MAX(id) FROM work_categories") }
    private fun number(sql: String) = db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getLong(0) }
    @After fun tearDown(): Unit = runBlocking { sample.remove(); db.openHelper.writableDatabase.run { execSQL("DELETE FROM suppliers WHERE name = 'Sample: Tile shop'"); execSQL("DELETE FROM tile_catalog WHERE name = 'Sample: Kitchen wall'")
        execSQL("DELETE FROM workers WHERE name LIKE 'Sample:%'"); execSQL("DELETE FROM search_index WHERE title LIKE 'Sample:%'"); execSQL("DELETE FROM work_categories WHERE isCustom = 1 AND id > $newest") } }

    private fun now() = runBlocking { finance.observeFinance(project).first() }
    private fun open(r: KClass<*>, args: String = "{}") = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java).putExtra("bl_route", r.simpleName).putExtra("bl_args", args))
    private fun there(text: String) = ui.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun see(text: String) = ui.waitUntil("shown: $text", 8_000) { there(text) }
    private fun find(text: String) { val m = hasText(text, substring = true); ui.waitUntil("in the list: $text", 8_000) { runCatching { ui.onNode(hasScrollToNodeAction()).performScrollToNode(m) }.isSuccess } }
    private fun press(name: String) { val m = (hasText(name) or hasContentDescription(name)) and hasClickAction(); fun shown() = ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        ui.waitUntil("to press: $name", 8_000) { shown() || runCatching { ui.onNode(hasScrollToNodeAction()).performScrollToNode(m) }.isSuccess && shown() }
        val all = ui.onAllNodes(m); val last = all[all.fetchSemanticsNodes().lastIndex]; runCatching { last.performScrollTo() }; last.performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle() }
    private fun type(field: String, v: String) { val m = hasSetTextAction() and hasContentDescription(field); ui.waitUntil("field: $field", 8_000) { ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }; ui.onNode(m).performTextReplacement(v) }
    /** Opens the selection right below the label [field] and takes [option]. */
    private fun choose(field: String, option: String) { val label = hasText(field) or hasText("$field *"); val list = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList)
        ui.waitUntil("selection: $field", 8_000) { ui.onAllNodes(label, useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        val top = ui.onAllNodes(label, useUnmergedTree = true).fetchSemanticsNodes().maxOf { it.positionInRoot.y }; val at = ui.onAllNodes(list).fetchSemanticsNodes().withIndex().filter { it.value.positionInRoot.y >= top }.minBy { it.value.positionInRoot.y }.index
        ui.onAllNodes(list)[at].performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle(); press(option) }

    /** Somebody does the whole work for one price, as a tender. They are added where the work is begun, without a phone number, and stand on its page with the price and what is left to pay. */
    @Test fun aWorkForOnePrice_andSomebodyNewForIt() {
        val category = number("SELECT id FROM work_categories WHERE name = 'Plumbing'"); val page = "{\"categoryId\":$category}"
        open(S298WorkCategory::class, page).use {
            press("Start this work"); press("Agreed price or rate"); see("Create work account"); type("Work name", "Sample pipes"); type("Contract amount (₹)", "18500")
            choose("Contractor (optional)", "Add a contractor…"); see("Contractor / Firm name"); type("Contractor / Firm name", "Sample: Noor Plumber"); press("Save Contractor"); see("Choose a trade"); choose("Trade / Specialty", "Plumbing"); press("Save Contractor")
            see("Create work account"); see("Sample: Noor Plumber"); see("Sample pipes"); press("Create Work Account"); see("Fixed contract"); press("Sample: Noor Plumber"); see("OUTSTANDING BALANCE"); see("₹18,500") }
        val work = number("SELECT id FROM work_accounts WHERE projectId = $project AND name = 'Sample pipes'"); assertEquals(1, number("SELECT COUNT(*) FROM contractors k JOIN work_accounts a ON a.contractorId = k.id WHERE a.id = $work AND k.name = 'Sample: Noor Plumber' AND k.phone = ''"))
        val today = LocalDate.now().toEpochDay(); fun pay(rupees: Long, ago: Long) = runBlocking { ledger.savePayment(PaymentEntity(projectId = project, workAccountId = work, type = PaymentType.PAYMENT, amountPaise = rupees * 100, epochDay = today - ago, mode = PaymentMode.UPI, createdAt = 0, updatedAt = 0)) }
        pay(8_500, 150); open(S298WorkCategory::class, page).use { find("Sample: Noor Plumber"); see("Agreed price ₹18,500"); see("₹10,000 to pay"); assertTrue("nobody has to be added by the day", !there("Nobody yet")); press("Sample: Noor Plumber"); see("OUTSTANDING BALANCE") }
        pay(10_000, 100); open(S082AccountLedgerDetail::class, "{\"accountId\":$work}").use { find("Agreed amount"); see(IndianFormat.date(today - 150)); assertTrue("paid step by step, never ahead", !there("Balance −₹")) }
        // Nobody named: the page asks, and leads to where it is said.
        runBlocking { projects.saveAccount(projects.account(work)!!.copy(contractorId = null)) }; open(S298WorkCategory::class, page).use { find("Who does this for the agreed price?"); press("Who does this for the agreed price?"); see("Edit work account"); see("No contractor") }
    }

    @Test fun tiles_fromTheFirstBox_toTheFinalCost() {
        val before = now().summary
        open(S026AllConstructionWork::class).use {
            press("By category"); see("Work by category"); see("NOT STARTED YET"); press("Tiles & flooring"); see("Start Tiles & flooring"); press("Labour and mistri by the day")
            // One labourer and one mistri today. Nobody is ticked who usually works elsewhere.
            see("0% done, 100% still to do"); press("Attendance"); see("Tick everybody who worked on"); see("Apply to 0 Workers")
            for (n in listOf("Suresh Labour", "Ganesh Mistri")) { val box = isToggleable() and hasContentDescription(n); ui.waitUntil(8_000) { ui.onAllNodes(box).fetchSemanticsNodes().isNotEmpty() }; ui.onNode(box).performSemanticsAction(SemanticsActions.OnClick) }
            press("Apply to 2 Workers (₹1,200)"); see("Labour, 1 day"); see("Mistri, 1 day"); see("₹500"); see("₹700")
            // Tiles bought for this work: one step, and the cost is there.
            press("Material"); press("Bought for this work"); see("Used for Account"); choose("Material", "New material…"); type("Material name", "Vitrified tile"); type("Unit", "box"); type("Quantity", "10"); type("Rate (₹)", "900"); choose("Supplier", "New supplier…"); type("New supplier name", "Sample: Tile shop"); type("Bill number", "T-101")
            press("Save Purchase (₹9,000)"); see("Cost so far"); see("₹10,200"); find("10 box at ₹900")
            // Transport is a cost of this work too; the form knows for which.
            press("Add other cost"); type("Expense title", "Transport of tiles"); choose("Category", "Transport"); type("Amount (₹)", "600"); see("Tiles & flooring"); press("Save Expense"); see("Transport of tiles"); press("Back"); find("₹10,800")
            // 40 % done: what is probably still to come, and the final cost.
            press("How far is it?"); type("Progress (%)", "40"); press("Save"); find("40% done, 60% still to do"); find("Final cost, about"); see("₹1,800"); see("₹12,600")
        }
        val f = now(); val tiles = f.ledger.accounts.single { it.name == "Tiles & flooring" }; assertEquals("each rupee once: wages, bill, transport", before.totalCost + Money.rupees(1_200 + 9_000 + 600), f.summary.totalCost); assertEquals("nothing is left in the store", 0L, stock("Vitrified tile"))
        // Measured and finished: the final cost, and what one sq ft cost with everything.
        runBlocking { site.saveMeasurement(MeasurementEntity(projectId = project, workAccountId = tiles.id, title = "Hall", unit = "sq ft", epochDay = LocalDate.now().toEpochDay(), verified = true, createdAt = 0, updatedAt = 0), listOf(MeasurementSectionEntity(measurementId = 0, label = "Floor", length = BigDecimal(12), breadth = BigDecimal(10), count = BigDecimal.ONE))) }
        open(S298WorkCategory::class, "{\"categoryId\":${tiles.categoryId}}").use { see("Probably ₹105 per sq ft when it is finished, for 120 sq ft"); press("How far is it?"); press("100%"); press("Save"); see("Finished"); see("₹90 per sq ft, for 120 sq ft"); see("Final cost"); assertTrue("nothing is estimated any more", !there("Probably still to come")) }
        open(S297WorkByCategory::class).use { find("Tiles & flooring"); see("100%"); find("Final cost ₹10,800, still to pay ₹1,200"); find("Electrical"); find("Plastering") }
    }

    /** Every floor and every wall: what is laid, what isn't in the list yet, and the walls with their own area, not the floor's. */
    @Test fun allTheTilesInTheHouse_floorsAndWalls() {
        val category = db.openHelper.readableDatabase.query("SELECT id FROM work_categories WHERE name LIKE 'Tiles%'").use { it.moveToFirst(); it.getLong(0) }; fun entries() = db.openHelper.readableDatabase.query("SELECT roomName || ' ' || surface || ' ' || CAST(areaSqFt AS INT) || ' ' || status FROM tile_room_entries WHERE projectId = $project ORDER BY id").use { buildList { while (it.moveToNext()) add(it.getString(0)) } }
        open(S298WorkCategory::class, "{\"categoryId\":$category}").use {
            press("Start this work"); press("Labour and mistri by the day"); find("All the tiles in the house"); find("0 of 120 sq ft laid, 0%"); find("Hall, Floor"); find("Not in the list yet"); find("Kitchen, Floor")
            // The kitchen is 10 × 8 ft and 10 ft high: its walls are 360 sq ft, not 80. The tile is added right there.
            press("Kitchen, Wall"); see("All walls (ft)"); see("360"); press("Add a new tile"); type("Tile name", "Sample: Kitchen wall"); press("Save tile"); see("Sample: Kitchen wall (600×600 mm)"); choose("Status", "Laid"); press("Save Room")
            find("360 of 480 sq ft laid, 75%"); find("360 of 360 sq ft"); press("Set the work to 75%"); find("75% done, 25% still to do")
        }
        assertEquals(listOf("Hall FLOOR 120 In progress", "Kitchen WALL 360 Laid"), entries())
    }

    /** The same page for every other kind of work: an agreed rate, with its own measure and material. */
    @Test fun plaster_atARate_andLabourByTheDay_showTheirOwnParts() {
        val plaster = now().ledger.accounts.first { it.code == "D" }; val labour = now().ledger.accounts.first { it.code == "A" }
        open(S298WorkCategory::class, "{\"categoryId\":${plaster.categoryId}}").use { see("Agreed price"); see("₹1,82,585"); see("Extra work and deductions"); see("₹30,000"); find("Cement"); find("₹17,100"); see("45 bags at ₹380") }
        // Two works in one category: together, and for each action it asks for which one.
        open(S298WorkCategory::class, "{\"categoryId\":${labour.categoryId}}").use { see("₹19,250"); see("Labour, 4.5 days"); see("Mistri, 22.5 days"); see("₹2,250"); see("₹17,000"); find("Paid ahead, kept apart"); see("₹7,050"); see("₹2,500"); find("Account B — Mistri work"); press("Attendance"); see("For which work?"); press("Account A — Labour + Mistri"); see("Tick everybody who worked on Account A") }
        // A work that is new to everybody: nobody is ticked, and "all" means all.
        open(com.buildledger.core.navigation.S058BulkAttendanceEntry::class, "{\"accountId\":${now().ledger.accounts.first { it.code == "C" }.id}}").use { see("Apply to 0 Workers"); press("Half Day"); see("Half (0.5)"); ui.waitUntil("somebody is ticked", 8_000) { !there("Apply to 0 Workers") } }
    }

    /** Neither the kinds of work nor the kinds of people are a fixed list: "Putty", done by a putty mistri and a beldar. */
    @Test fun anyWork_andAnybodyWhoDoesIt_byTheNameTheUserGives() {
        val before = now().summary.totalCost; fun add(name: String, kind: String, wage: String) { press("Add labour, mistri or other"); see("Add worker"); type("Full name", name); choose("Role", "Other name…"); type("What are they called?", kind); type("Daily wage (₹)", wage); press("Save Worker") }
        open(S297WorkByCategory::class).use {
            press("Your own category"); see("What kind of work is it?"); press("Putty"); press("Labour and mistri by the day"); see("0% done, 100% still to do"); find("Nobody yet.")
            // A name is asked for, and "Beldar" is known to be labour.
            press("Add labour, mistri or other"); see("Add worker"); type("Full name", "Sample: Raju"); type("Daily wage (₹)", "700"); choose("Role", "Other name…"); press("Save Worker"); see("Enter what they are called"); type("What are they called?", "Putty mistri"); press("Save Worker"); find("Putty mistri, no day marked yet"); add("Sample: Kalu", "Beldar", "450"); find("Beldar, no day marked yet")
            press("Attendance"); see("Tick everybody who worked on"); press("Apply to 2 Workers (₹1,150)"); see("₹1,150"); see("Beldar, 1 day"); see("Putty mistri, 1 day"); find("Sample: Raju"); see("₹700 to pay"); see("₹450 to pay")
            // One tap on the person: days, payments and what remains.
            press("Sample: Raju"); see("Putty mistri · ₹700 per day"); see("+₹700"); press("Back"); press("Back"); find("Putty"); see("BELDAR"); see("PUTTY MISTRI")
        }
        val f = now(); val raju = runBlocking { workforce.observeWorkers().first() }.single { it.name == "Sample: Raju" }; assertEquals(before + Money.rupees(1_150), f.summary.totalCost); assertEquals("Putty mistri" to WorkerRole.OTHER, raju.trade to raju.role); assertEquals(WorkerRole.LABOUR, runBlocking { workforce.observeWorkers().first() }.single { it.name == "Sample: Kalu" }.role)
        // It is a kind like any other from now on: in the list for the next worker, in the filters, in the reports.
        open(S041AllWorkersContractors::class).use { press("Putty mistri (1)"); see("Sample: Raju"); ui.waitUntil("only the putty mistri", 8_000) { !there("Sample: Kalu") } }; open(S295WagesToPay::class).use { press("Beldar (1)"); see("Sample: Kalu"); see("1 of 1 people") }
        open(S062MistriVsLabourBreakdown::class).use { see("Beldar"); see("Putty mistri") }; open(S067DailySiteHeadcountReport::class).use { find("Putty mistri"); find("Beldar") }
        // A second one, chosen from the list; then the name is corrected for both.
        open(S042AddWorker::class).use { type("Full name", "Sample: Sonu"); type("Daily wage (₹)", "650"); choose("Role", "Putty mistri"); press("Save Worker"); see("CURRENT DAILY WAGE") }
        open(S043EditWorker::class, "{\"workerId\":${raju.id}}").use { choose("Role", "Other name…"); type("What are they called?", "Wall putty mistri"); see("1 other worker has this name too."); press("Change “Putty mistri” for everybody"); press("Update") }
        ui.waitUntil("both are called that", 8_000) { runBlocking { workforce.observeWorkers().first() }.count { it.trade == "Wall putty mistri" } == 2 }; assertEquals("nobody's days or wages changed", before + Money.rupees(1_150), now().summary.totalCost); assertEquals(1L, number("SELECT COUNT(*) FROM search_index WHERE search_index MATCH 'wall putty raju'"))
    }

    /** The name of an own category can be corrected, it goes away while nothing is in it, and it can be made right where a work is created. */
    @Test fun ownCategories_canBeChanged_andMadeWhereTheyAreNeeded() {
        val putty = runBlocking { projects.addCategory("Sample: Puty", "format_paint", PricingMethod.AREA, "sq ft", "Finishing work") as Outcome.Success }.value
        open(S297WorkByCategory::class).use {
            press("Sample: Puty"); press("Change the name or remove it"); type("What kind of work is it?", "Plastering"); press("Save Name"); see("This category already exists"); type("What kind of work is it?", "Sample: Putty"); press("Save Name"); find("Sample: Putty")
            press("Sample: Putty"); press("Labour and mistri by the day"); see("0% done"); press("Change the name or remove it"); press("Remove This Category"); see("There is a work or a budget in this category, so it stays")
        }
        assertEquals("Sample: Putty", runBlocking { projects.category(putty) }?.name); assertEquals("the built-in ones stay as they are", true, runBlocking { projects.renameCategory(1, "x") is Outcome.Invalid && projects.removeCategory(1) is Outcome.Invalid })
        val empty = runBlocking { projects.addCategory("Sample: Nothing", "handyman", PricingMethod.FIXED, "lump sum") as Outcome.Success }.value
        open(S297WorkByCategory::class).use { press("Sample: Nothing"); press("Change the name or remove it"); press("Remove This Category"); ui.waitUntil("gone", 8_000) { runBlocking { projects.category(empty) } == null } }
        // While a work is created: "Add your own category…" in the list, and it is taken at once.
        open(S029CreateWorkAccount::class).use { type("Work name", "Solar panels"); choose("Category", "Add your own category…"); see("Custom work category"); type("Category name", "Sample: Solar"); press("Save Category"); see("Sample: Solar (Other)"); assertEquals("what was typed is still there", 1, ui.onAllNodes(hasSetTextAction() and hasText("Solar panels")).fetchSemanticsNodes().size) }
    }

    private fun stock(name: String): Long = db.openHelper.readableDatabase.query("SELECT SUM(CASE WHEN s.type LIKE 'IN%' THEN CAST(s.quantity AS REAL) ELSE -CAST(s.quantity AS REAL) END) FROM stock_movements s JOIN materials m ON m.id = s.materialId WHERE m.name = '$name' AND m.projectId = $project").use { it.moveToFirst(); it.getLong(0) }
}
