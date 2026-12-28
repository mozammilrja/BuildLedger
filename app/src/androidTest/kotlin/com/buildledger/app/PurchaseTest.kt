package com.buildledger.app

import com.buildledger.core.ui.inr
import com.buildledger.core.navigation.S176MaterialsInventoryHub
import com.buildledger.core.navigation.S026AllConstructionWork
import com.buildledger.core.navigation.S006HomeDashboardDark
import com.buildledger.core.data.repo.materialByWork
import com.buildledger.core.data.repo.CostParts
import com.buildledger.core.data.repo.Bought
import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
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
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.tileMaterialName
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.model.Money
import com.buildledger.core.navigation.S178MaterialDetail
import com.buildledger.core.navigation.S179RecordMaterialPurchase
import com.buildledger.core.navigation.S182StockMovementLog
import com.buildledger.core.navigation.S184SupplierDetail
import com.buildledger.core.navigation.S187PurchaseOrders
import com.buildledger.core.navigation.S189VerifyDeliveryChallan
import com.buildledger.core.navigation.S298WorkCategory
import com.buildledger.core.navigation.S299Purchase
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
import javax.inject.Inject
import kotlin.reflect.KClass

/** A purchase is found from the work it was for, from its supplier and from the stock, corrected and taken back, through the real screens. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class PurchaseTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var sample: SampleHouse
    @Inject lateinit var finance: FinanceRepository
    @Inject lateinit var db: BuildLedgerDatabase
    @Inject lateinit var materials: MaterialRepository
    private var project = 0L

    @Before fun setUp(): Unit = runBlocking { hilt.inject(); sample.settings(); project = sample.build(); sample.addCosts() }
    @After fun tearDown(): Unit = runBlocking { sample.remove() }

    private fun id(sql: String) = db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getLong(0) }
    private fun cost() = runBlocking { finance.observeFinance(project).first().summary.totalCost }
    private fun open(r: KClass<*>, args: String = sample.args(r)) = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java).putExtra("bl_route", r.simpleName).putExtra("bl_args", args))
    private fun there(text: String) = ui.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun see(text: String) = ui.waitUntil("shown: $text", 8_000) { there(text) }
    private fun gone(text: String) = ui.waitUntil("not shown any more: $text", 8_000) { !there(text) }
    private fun find(text: String) { val m = hasText(text, substring = true); var why = ""; try { ui.waitUntil(8_000) { /* a short list has nothing to scroll */ there(text) || runCatching { ui.onNode(hasScrollToNodeAction()).performScrollToNode(m) }.onFailure { why = "$it" }.isSuccess } } catch (e: Throwable) { throw AssertionError("in the list: $text. ${why.take(700)}", e) } }
    private fun press(name: String, part: Boolean = false) { val m = (hasText(name, substring = part) or hasContentDescription(name)) and hasClickAction(); fun shown() = ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        ui.waitUntil("to press: $name", 8_000) { shown() || runCatching { ui.onNode(hasScrollToNodeAction()).performScrollToNode(m) }.isSuccess && shown() }
        val all = ui.onAllNodes(m); val last = all[all.fetchSemanticsNodes().lastIndex]; runCatching { last.performScrollTo() }; last.performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle() }
    private fun type(field: String, v: String) { val m = hasSetTextAction() and hasContentDescription(field); ui.waitUntil("field: $field", 8_000) { ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }; ui.onNode(m).performTextReplacement(v) }

    /** Opens the selection right below the label [field] and takes [option]. */
    private fun choose(field: String, option: String) { val label = hasText(field) or hasText("$field *"); val list = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList)
        ui.waitUntil("selection: $field", 8_000) { ui.onAllNodes(label, useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        val top = ui.onAllNodes(label, useUnmergedTree = true).fetchSemanticsNodes().maxOf { it.positionInRoot.y }; val at = ui.onAllNodes(list).fetchSemanticsNodes().withIndex().filter { it.value.positionInRoot.y >= top }.minBy { it.value.positionInRoot.y }.index
        ui.onAllNodes(list)[at].performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle(); press(option) }

    @Test fun fromTheWork_corrected_someBackInTheStore_andOneTakenBack() {
        val before = cost()
        open(S298WorkCategory::class).use {
            see("Cost so far"); see("₹51,720"); press("Floor tiles 600×600"); see("Bought for this work"); press("Bought for this work")
            see("₹20,400"); see("24 box at ₹850"); see("Tiles in the whole house"); press("Correct"); type("Quantity", "0"); press("Save correction"); see("Enter a quantity greater than 0")
            type("Quantity", "20"); type("Rate (₹)", "800"); type("Bill number", "KJ-55"); press("Save correction"); see("20 box at ₹800"); see("₹16,000"); see("KJ-55"); press("Back")
            find("₹47,320"); find("20 box at ₹800")
            // Two boxes were left over. More than was used can't go back.
            press("Floor tiles 600×600"); press("Put some back into the store"); type("Quantity that goes back", "30"); press("Put back"); see("Only 20 box are recorded as used here"); type("Quantity that goes back", "2"); press("Put back"); find("18 box at ₹800"); find("₹45,720")
            // Taken back: this one was never bought.
            press("Wall tiles 300×450"); press("Bought for this work"); see("₹18,600"); press("Take back"); see("Take this purchase back?"); press("Take back"); see("It is no cost, no debt and no stock"); gone("Correct"); press("Back"); find("₹27,120"); find("Tile adhesive 20 kg"); gone("Wall tiles 300×450")
        }
        assertEquals("each change once, and what went back into the store is still paid for", before - Money.rupees(4_400 + 18_600), cost())
    }

    /** Bought for a work and paid at the counter, with transport on the bill: it counts for the work, and nothing more is owed. */
    @Test fun paidAtTheCounter_withTransport() {
        fun owed() = runBlocking { finance.observeFinance(project).first().summary.grossDues }
        val before = cost(); val due = owed()
        open(S179RecordMaterialPurchase::class).use {
            see("Used for Account D"); type("Quantity", "10"); type("Rate (₹)", "400"); type("Transport, tax and other (₹)", "250"); see("It is added to what you owe the supplier"); press("Paid already"); see("₹4,250 is recorded as paid to the supplier too"); choose("Paid by", "UPI"); press("Save Purchase (₹4,250)"); gone("Record purchase") }
        assertEquals(before + Money.rupees(4_250) to due, cost() to owed())
        open(S298WorkCategory::class, "{\"categoryId\":${db.openHelper.readableDatabase.query("SELECT categoryId FROM work_accounts WHERE projectId = $project AND code = 'D'").use { it.moveToFirst(); it.getLong(0) }}}").use { find("Transport and tax on the bills"); see("₹250") }
    }

    /** One paper bill with two materials, and an order with two that comes in part. */
    @Test fun severalMaterials_onOneBill_andInOneOrder() {
        val before = cost()
        open(S299Purchase::class).use {
            see("24 box at ₹850"); press("Another material on this bill"); see("On the bill of Sample: Gupta Building Materials"); choose("Material", "Cement (bags)"); type("Quantity", "4"); type("Rate (₹)", "150"); see("Used for Account E"); press("Add to this bill (₹600)")
            see("₹21,000"); see("4 bags at ₹150"); press("Correct"); type("Rate of Cement (₹)", "160"); type("Quantity of Floor tiles 600×600", "0"); type("Quantity of Cement", "0"); press("Save correction"); see("Nothing would be left"); type("Quantity of Floor tiles 600×600", "20"); type("Quantity of Cement", "4"); press("Save correction"); see("₹17,640"); see("20 box at ₹850"); see("4 bags at ₹160")
        }
        assertEquals(before - Money.rupees(20_400 - 17_640), cost()); val order = sample.orderTwo()
        open(S189VerifyDeliveryChallan::class, "{\"purchaseId\":$order}").use {
            see("Enter what came"); type("Cement: received (bags)", "10"); type("Cement: damaged on arrival", "1"); press("Verify & Add to Stock"); see("Sharma Residence") }
        assertEquals("only what came is on the bill", before - Money.rupees(20_400 - 17_640) + Money.rupees(4_000), cost())
        open(S299Purchase::class, "{\"purchaseId\":$order}").use { see("10 bags at ₹400"); see("1 bags of it arrived damaged"); see("Not delivered: 30 cu ft River sand") }
    }

    /** The owner sent the right name after the bill was in (28/12/2026), and nothing could change it. The purchases, the stock and the costs stay with the material. */
    @Test fun aMaterialGetsAnotherName_andKeepsEverything() {
        val before = cost(); val cement = id("SELECT id FROM materials WHERE projectId = $project AND name = 'Cement'"); fun name(m: Long) = db.openHelper.readableDatabase.query("SELECT name || '/' || unit || '/' || category FROM materials WHERE id = $m").use { it.moveToFirst(); it.getString(0) }
        val lines = id("SELECT COUNT(*) FROM purchase_items WHERE materialId = $cement"); val moved = id("SELECT COUNT(*) FROM stock_movements WHERE materialId = $cement")
        open(S178MaterialDetail::class, "{\"materialId\":$cement}").use {
            press("Edit material"); see("The new name shows everywhere"); type("Material name", " "); press("Save"); see("Enter the material name")
            type("Material name", "river SAND"); press("Save"); see("This material already exists in the project")
            type("Material name", "Cement OPC 53 (50 kg)"); type("Unit", "bag"); press("Save"); gone("The new name shows everywhere"); see("Cement OPC 53 (50 kg)"); see("bag") }
        assertEquals("Cement OPC 53 (50 kg)/bag/Cement", name(cement)); assertEquals(before, cost()); assertEquals(lines to moved, id("SELECT COUNT(*) FROM purchase_items WHERE materialId = $cement") to id("SELECT COUNT(*) FROM stock_movements WHERE materialId = $cement"))
        assertEquals("what it was called before is in the history", 1, id("SELECT COUNT(*) FROM audit_log WHERE projectId = $project AND summary = 'Material Cement OPC 53 (50 kg)' AND detail LIKE 'Before: Cement%'"))
        open(S184SupplierDetail::class).use { press("INV-408"); see("Cement OPC 53 (50 kg)"); see("50 bag at ₹385") }
        // Without a project it isn't "already there".
        assertEquals(mapOf("name" to "Create a project first"), (runBlocking { materials.saveMaterial(MaterialEntity(projectId = 0, name = "Lime", category = "", unit = "bag", createdAt = 0, updatedAt = 0)) } as Outcome.Invalid).errors)
    }

    /** Home showed only labour, and the list of materials only "0 left" (the owner, 28/12/2026). Now what was bought stands on Home, at each work and in the list, with its cost, and everything adds up. */
    @Test fun whatWasBought_isSeenEverywhere_withItsCost() {
        val f = runBlocking { finance.observeFinance(project).first() }; val parts = CostParts.of(f); assertEquals("the parts are the whole", f.summary.totalCost, parts.total); assertTrue(parts.material.isPositive && parts.people.isPositive && parts.agreed.isPositive && parts.other.isPositive)
        val all = runBlocking { Bought.of(materials.observeMaterials(project).first(), f.ledger.purchaseItems, f.ledger.purchases, materials.observeProjectMovements(project).first()) }; val top = all.first(); val tiles = all.first { it.material.name == "Floor tiles 600×600" }
        open(S006HomeDashboardDark::class, "{}").use {
            see(parts.material.inr()); see("Labour & mistri"); see(parts.people.inr()); see("Contractor"); see(parts.agreed.inr()); see(parts.other.inr())
            press("View all (${all.size})"); see("All materials"); see("MATERIAL COST"); see(parts.material.inr()); see("Materials: ${all.size}"); see(top.material.name); see(top.amount.inr())
            find("Floor tiles 600×600"); see("24 box at ₹850"); see("₹20,400"); see("All used"); type("Search materials", "floor tiles"); see("COST OF THESE MATERIALS"); assertEquals("in the list and as the sum", 2, ui.onAllNodes(hasText("₹20,400"), useUnmergedTree = true).fetchSemanticsNodes().size)
            press("Floor tiles 600×600", part = true); see("Purchased cost"); press("Back"); press("Back"); press(top.material.name, part = true); see("Purchased cost") }
        val work = f.workAccounts.first { it.first.id == tiles.works.single() }.first; val cost = runBlocking { materialByWork(f, materials.observeMaterials(project).first(), materials.observeProjectMovements(project).first()) }.getValue(work.id)
        open(S026AllConstructionWork::class, "{}").use { find("Account ${work.code} — ${work.name}"); see("Material ${cost.inr()}") }; open(S176MaterialsInventoryHub::class, "{}").use { see("MATERIAL COST"); see(parts.material.inr()); find(top.material.name); find("All Materials & Stock Ledger") }
    }

    /** A tile of the catalogue finds its boxes by the material's name. So the name is changed at the tile, and the material follows. */
    @Test fun aTileAndItsMaterial_areOnlyRenamedTogether() {
        val tile = runBlocking { db.materialDao().observeTiles().first().first { it.name == "Sample: Vitrified ivory" } }; val named = tileMaterialName(tile.name, tile.lengthMm, tile.widthMm)
        val m = runBlocking { db.materialDao().materialByName(project, named)?.id ?: (materials.saveMaterial(MaterialEntity(projectId = project, name = named, category = "Tiles", unit = "box", createdAt = 0, updatedAt = 0)) as Outcome.Success).value }; fun now() = runBlocking { db.materialDao().material(m)!!.name }
        open(S178MaterialDetail::class, "{\"materialId\":$m}").use { press("Edit material"); type("Material name", "Ivory tile"); press("Save"); see("This name comes from your tile list"); type("Material name", named); type("Category", "Floor tiles"); press("Save"); gone("The new name shows everywhere"); see("Floor tiles") }
        assertEquals(named, now()); runBlocking { assertTrue(materials.saveTile(tile.copy(name = "Sample: Vitrified pearl", lengthMm = 800, widthMm = 800)) is Outcome.Success) }; assertEquals("Tiles — Sample: Vitrified pearl 800×800", now())
    }

    @Test fun fromTheSupplier_theOrders_andTheStock() {
        open(S184SupplierDetail::class).use { see("INV-408"); press("INV-408"); see("₹20,050"); see("50 bags at ₹385"); see("2 bags of it arrived damaged"); see("₹800"); see("In the store"); press("Back"); press("Payment • UPI"); see("Payment detail") }
        // The sample took 45 bags for the plaster before this bill came: only its own 48 are gone when it is taken back.
        open(S187PurchaseOrders::class).use { find("PO-7"); press("PO-7", part = true); see("Verify challan"); press("Correct this order or take it back"); see("An order costs nothing until it is delivered"); press("Take back"); see("Take this order back?"); press("Take back"); see("Cancelled") }
        open(S182StockMovementLog::class).use { find("Issued to Account D"); press("Issued to Account D", part = true); see("45 bags used"); type("Quantity that goes back", "5"); press("Put back"); find("Returned to store"); find("+5 bags") }
    }
}
