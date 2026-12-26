package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.model.Money
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/**
 * A synthetic project entered through the real forms, from an empty project to a ledger with dues and an overpayment, checked
 * against figures worked out by hand. The records stay in BuildLedger Verify, so detail screens can be opened and captured.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class ConstructionWorkflowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var db: BuildLedgerDatabase
    @Inject lateinit var finance: FinanceRepository
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject lateinit var projects: ProjectRepository
    @Before fun setUp() { hilt.inject(); clean() }
    @After fun tearDown() = clean()

    /** Removes everything this test enters, also after a run that was stopped half way: the names are taken otherwise, and its worker stays in everybody's list. */
    private fun clean(): Unit = runBlocking {
        db.openHelper.readableDatabase.query("SELECT id FROM projects WHERE name = 'E2E Villa'").use { c -> while (c.moveToNext()) projects.deleteProject(c.getLong(0)) }
        listOf("workers" to "LIKE 'E2E %'", "contractors" to "LIKE 'E2E %'", "suppliers" to "= 'Gupta Building Materials'").forEach { (table, name) -> db.openHelper.writableDatabase.execSQL("DELETE FROM $table WHERE name $name") }
    }

    private fun shown(m: SemanticsMatcher) = ui.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun await(what: String, check: () -> Boolean) {
        try { ui.waitUntil(8_000) { check() } } catch (e: Throwable) { throw AssertionError("not shown: $what", e) }
    }
    private fun tap(m: SemanticsMatcher, what: String) {
        await(what) { ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        val n = ui.onAllNodes(m).onLast(); runCatching { n.performScrollTo() }
        n.performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle()
    }
    private fun button(text: String) = tap(hasText(text, substring = true) and hasClickAction(), "button $text")
    private fun type(label: String, value: String) {
        val m = hasSetTextAction() and hasContentDescription(label)
        await("field $label") { shown(m) }
        ui.onNode(m).performTextReplacement(value)
    }
    /** Opens the picker right below [label] and takes the option starting with [option]. */
    private fun pick(label: String, option: String) {
        val labels = hasText(label) or hasText("$label *")
        await("picker $label") { shown(labels) }
        val l = ui.onAllNodes(labels, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
        val dropdown = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList)
        val nodes = ui.onAllNodes(dropdown).fetchSemanticsNodes()
        val i = nodes.withIndex().filter { (_, n) -> n.boundsInRoot.top >= l.top && n.boundsInRoot.left <= l.right && n.boundsInRoot.right >= l.left }.minBy { it.value.boundsInRoot.top }.index
        ui.onAllNodes(dropdown)[i].performSemanticsAction(SemanticsActions.OnClick)
        tap(SemanticsMatcher("option $option") { n -> n.config.getOrElseNull(SemanticsProperties.Text)?.any { it.text.startsWith(option) } == true } and
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton), "option $option")
    }
    private fun <T> androidx.compose.ui.semantics.SemanticsConfiguration.getOrElseNull(k: androidx.compose.ui.semantics.SemanticsPropertyKey<T>): T? = if (contains(k)) this[k] else null

    private fun scalar(sql: String): Long = db.openHelper.readableDatabase.query(sql).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L }
    private fun lastId(table: String) = scalar("SELECT MAX(id) FROM $table")

    /** Opens a form, fills it in, and waits until a row was added to [table]. Returns its id. */
    private fun form(route: String, args: String, table: String, fill: () -> Unit): Long {
        val before = lastId(table)
        ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java)
            .putExtra("bl_route", route).putExtra("bl_args", args)).use {
            try { fill(); await("$route saved") { lastId(table) > before } }
            catch (e: Throwable) {
                val texts = ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false)
                    .map { n -> n.config[SemanticsProperties.Text].joinToString { it.text } }
                throw AssertionError("$route: ${e.message}; on screen: $texts", e)
            }
        }
        return lastId(table)
    }
    private val m = { rupees: Long -> Money(rupees * 100) }

    @Test fun completeProject_enteredThroughTheForms_reconciles() {
        val project = form("S012", "{}", "projects") { type("Project name", "E2E Villa"); type("Estimated budget (₹)", "10,00,000"); type("Built-up area", "1500"); button("Save Project") }
        await("active project") { runBlocking { prefs.current().activeProjectId == project } }
        val building = form("S018", "{\"projectId\":$project}", "buildings") { type("Building / Structure name", "Main House"); type("Width (ft)", "26.5"); type("Length (ft)", "53"); button("Save Building") }
        val floor = form("S020", "{\"buildingId\":$building}", "floors") { type("Floor name", "Ground Floor"); type("Area (sq ft)", "1404.5"); button("Save Floor") }
        form("S023", "{\"floorId\":$floor}", "rooms") { type("Room / Area name", "Hall"); type("Length (ft)", "22"); type("Width (ft)", "16"); type("Height (ft)", "10"); button("Save Room") }
        form("S048", "{}", "contractors") { type("Contractor / Firm name", "E2E Electricals"); pick("Trade / Specialty", "Electrical"); type("Phone number", "9811022334"); button("Save Contractor") }

        // A fixed contract of ₹50,000 and a daily-wage account.
        fun account(name: String, category: String, pricing: String, amount: String?) = form("S029", "{}", "work_accounts") {
            type("Work name", name); pick("Category", category)
            tap(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList) and SemanticsMatcher("pricing") { n ->
                n.config.getOrElseNull(SemanticsProperties.Text)?.any { t -> listOf("Per square foot", "Daily wages", "Hourly", "Fixed-price", "Milestone", "Running feet", "Per cu ft").any { t.text.startsWith(it) } } == true }, "pricing method")
            button(pricing)
            if (shown(hasText("Select pricing method"))) runCatching { button("Continue") }
            if (amount != null) { await("contract amount") { shown(hasSetTextAction() and SemanticsMatcher("amount") { n -> n.config.getOrElseNull(SemanticsProperties.ContentDescription)?.any { it.contains("(₹)") } == true }) }
                ui.onNode(hasSetTextAction() and SemanticsMatcher("amount") { n -> n.config.getOrElseNull(SemanticsProperties.ContentDescription)?.any { it.contains("(₹)") } == true }).performTextReplacement(amount) }
            button("Create Work Account")
        }
        val fixed = account("House wiring", "Electrical", "Fixed-price contract", "50,000")
        val daily = account("Site labour", "Labour & Mistri", "Daily wages", null)
        val worker = form("S042", "{}", "workers") { type("Full name", "E2E Mistri"); type("Daily wage (₹)", "800"); button("Save Worker") }
        form("S057", "{\"workerId\":$worker,\"accountId\":$daily}", "attendance") { button("Save Attendance") }

        // ₹500 of the ₹800 wage is paid; the contract is overpaid by ₹10,000 and flagged.
        form("S073", "{\"accountId\":$daily}", "payments") { type("Amount (₹)", "500"); button("Save Payment") }
        form("S073", "{\"accountId\":$fixed}", "payments") {
            type("Amount (₹)", "60,000"); button("Save Payment")
            await("overpayment warning") { shown(hasText("Record and flag for verification")) }; button("Record and flag for verification")
        }
        form("S092", "{}", "expenses") { type("Expense title", "Tractor sand delivery"); pick("Category", "Transport"); type("Amount (₹)", "1,200"); button("Save Expense") }
        form("S179", "{}", "purchases") {
            type("Material name", "UltraTech Cement"); type("Unit", "bag"); type("Category", "Cement"); type("Quantity", "50"); type("Rate (₹)", "390"); if (!shown(hasSetTextAction() and hasContentDescription("New supplier name"))) pick("Supplier", "New supplier")   // when there are suppliers already
            type("New supplier name", "Gupta Building Materials"); button("Save Purchase")
        }
        val material = lastId("materials")
        form("S180", "{\"materialId\":$material}", "stock_movements") { type("Issued Quantity", "20"); button("Deduct from Stock") }
        form("S199", "{}", "site_logs") { type("Work Summary", "Conduit laid in the hall"); button("Save Diary Entry") }
        form("S204", "{}", "site_issues") { type("Issue Title", "Hairline crack near beam"); button("Save Snag") }

        // By hand: 50,000 + 800 + 1,200 + 50 × 390 = 71,500.
        val pf = runBlocking { finance.observeFinance(project).first { it.expenseAccount != null && it.supplierAccounts.isNotEmpty() && it.workAccounts.size == 2 } }
        val s = pf.summary
        assertEquals(m(71_500), s.totalCost)
        assertEquals("the expense was paid in full, the purchase is on credit", m(61_700), s.totalPaid)
        // Dues are 300 (wage) + 19,500 (supplier). The ₹10,000 overpaid to the contractor is not taken off them.
        assertEquals(m(19_800), s.grossDues)
        assertEquals(m(10_000), s.unverifiedOverpayment)
        assertEquals(m(9_800), s.netDifference)
        assertEquals(m(300), pf.account(daily)!!.balance)
        assertEquals("30 of 50 bags left", 30L, scalar("SELECT CAST(SUM(CAST(quantity AS REAL)) AS INTEGER) FROM (SELECT quantity FROM purchase_items WHERE materialId=$material UNION ALL SELECT '-20')"))
        assertNull("no broken links", db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { if (it.moveToFirst()) it.getString(0) else null })

        // The home screen shows the same figures.
        ActivityScenario.launch(MainActivity::class.java).use {
            listOf("₹71,500", "₹61,700", "₹19,800").forEach { t -> await("home $t") { shown(hasText(t)) } }
        }
    }
}
