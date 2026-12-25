package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.DemoDataSeeder
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.navigation.ADDED_ROUTE_CLASSES
import com.buildledger.core.navigation.ALL_ROUTE_CLASSES
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.serializer
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/**
 * Opens every screen with the sample project and looks at it the way TalkBack and a person with weak sight would: each thing that can be tapped says what
 * it is and is large enough, no icon character is read out, and with the largest text nothing is cut off sideways.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class AccessibilityTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var db: BuildLedgerDatabase
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject lateinit var projects: ProjectRepository
    @Inject lateinit var seeder: DemoDataSeeder
    @Inject lateinit var house: com.buildledger.core.data.repo.HouseRepository
    @Inject lateinit var plan: com.buildledger.core.data.repo.PlanRepository
    private var project = 0L; private var before = 0L

    @Before fun setUp(): Unit = runBlocking { hilt.inject(); before = prefs.current().activeProjectId; prefs.setOnboardingComplete(); project = seeder.seed()
        val source = (plan.saveSource(com.buildledger.core.database.entity.FundingSourceEntity(projectId = project, kind = com.buildledger.core.model.FundingKind.LOAN, name = "State Bank", plannedPaise = 100_000_000, createdAt = 0, updatedAt = 0),
            com.buildledger.core.database.entity.LoanEntity(sourceId = 0, sanctionedPaise = 100_000_000, annualRateBp = 900, months = 24, firstEmiEpochDay = 20_900, createdAt = 0, updatedAt = 0)) as com.buildledger.core.common.Outcome.Success).value
        plan.addReceipt(com.buildledger.core.database.entity.FundingReceiptEntity(sourceId = source, amountPaise = 50_000_000, epochDay = 20_000, createdAt = 0), "a11y-$source"); plan.planDates(project)
        val floor = one("INSERT INTO buildings (projectId, name, buildingType, floorsPlanned, notes, sortOrder, createdAt) VALUES ($project, 'Annex', '', 1, '', 0, 0)").let { b -> one("INSERT INTO floors (buildingId, name, level, notes, createdAt) VALUES ($b, 'Ground', 0, '', 0)") }; one("INSERT INTO rooms (floorId, name, roomType, lengthFt, widthFt, heightFt, notes, createdAt) VALUES ($floor, 'Hall', 'Hall', '12', '10', '10', '', 0)")
        val q = com.buildledger.core.database.entity.QuotationEntity(projectId = project, subject = "Painting", partyName = "Anil", epochDay = 20_000, createdAt = 0, updatedAt = 0); val item = com.buildledger.core.database.entity.QuotationItemEntity(quotationId = 0, description = "Wall paint", quantity = java.math.BigDecimal(100), unit = "sq ft", ratePaise = 1200)
        house.saveQuotation(q, listOf(item)); house.saveQuotation(q.copy(partyName = "Babu"), listOf(item.copy(ratePaise = 1300)))
        house.startInspection(com.buildledger.core.database.entity.InspectionEntity(projectId = project, title = "Plaster", epochDay = 20_000, createdAt = 0, updatedAt = 0), listOf("Even thickness", "No cracks"))
        house.saveWarranty(com.buildledger.core.database.entity.WarrantyEntity(projectId = project, item = "Pump", provider = "Crompton", startEpochDay = 20_000, endEpochDay = 21_000, createdAt = 0, updatedAt = 0)); house.saveTask(com.buildledger.core.database.entity.MaintenanceTaskEntity(projectId = project, title = "Clean the tank", everyMonths = 6, nextEpochDay = 20_000, createdAt = 0, updatedAt = 0)) }
    @After fun tearDown(): Unit = runBlocking { projects.deleteProject(project); prefs.setActiveProject(before); prefs.setEase(simple = false, textScale = 100, highContrast = false, reduceMotion = false) }

    private fun one(insert: String) = db.openHelper.writableDatabase.compileStatement(insert).use { it.executeInsert() }
    private fun id(sql: String) = db.openHelper.readableDatabase.query(sql).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L }
    private val ids by lazy { mapOf("projectId" to project, "accountId" to id("SELECT MAX(id) FROM work_accounts WHERE projectId = $project"), "workerId" to id("SELECT MIN(workerId) FROM payments WHERE projectId = $project"),
        "contractorId" to id("SELECT MIN(id) FROM contractors"), "paymentId" to id("SELECT MAX(id) FROM payments WHERE projectId = $project"), "categoryId" to id("SELECT MIN(id) FROM work_categories"), "epochDay" to -1L,
        "stageId" to id("SELECT MIN(id) FROM work_progress WHERE projectId = $project"), "quotationId" to id("SELECT MIN(id) FROM quotations WHERE projectId = $project"), "inspectionId" to id("SELECT MIN(id) FROM inspections WHERE projectId = $project"), "roomId" to id("SELECT MAX(id) FROM rooms"),
        "sourceId" to id("SELECT MIN(id) FROM funding_sources WHERE projectId = $project")) }

    @OptIn(InternalSerializationApi::class)
    private fun args(c: kotlin.reflect.KClass<*>): String { val d = c.serializer().descriptor
        return (0 until d.elementsCount).filter { !d.isElementOptional(it) || d.getElementName(it) in ids }.joinToString(",", "{", "}") { i -> val n = d.getElementName(i); "\"$n\":" + if (d.getElementDescriptor(i).kind == PrimitiveKind.STRING) (if (n == "subject") "\"Painting\"" else "\"x\"") else "${ids[n] ?: 1L}" } }

    private fun spoken(n: SemanticsNode): String {
        val own = n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text } + (n.config.getOrNull(SemanticsProperties.EditableText)?.text ?: "")
        return own
    }
    private fun visit(n: SemanticsNode, f: (SemanticsNode) -> Unit) { f(n); n.children.forEach { visit(it, f) } }

    private fun audit(part: Int, large: Boolean) {
        val all = ALL_ROUTE_CLASSES + ADDED_ROUTE_CLASSES; val routes = all.chunked((all.size + PARTS - 1) / PARTS)[part]; val problems = sortedMapOf<String, MutableSet<String>>(); var looked = 0
        runBlocking { prefs.setEase(textScale = if (large) 150 else 100) }
        val ctx = ApplicationProvider.getApplicationContext<Context>(); fun intent(r: kotlin.reflect.KClass<*>) = Intent(ctx, MainActivity::class.java).putExtra("bl_route", r.simpleName!!.take(4)).putExtra("bl_args", args(r))
        val density = ctx.resources.displayMetrics.density
        ActivityScenario.launch<MainActivity>(intent(routes.first())).use { scenario ->
            for (r in routes) {
                val name = r.simpleName!!.take(4)
                if (name in SKIPPED) continue
                scenario.onActivity { it.startActivity(intent(r)) }
                Thread.sleep(150); runCatching { ui.waitForIdle() }
                fun problem(kind: String, what: String) { problems.getOrPut(kind) { sortedSetOf() } += "$name $what" }
                val roots = ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false); if (roots.isEmpty()) { problem("empty", ""); continue }
                looked++
                roots.forEach { root -> visit(root) { n ->
                    val words = spoken(n); val clickable = n.config.getOrNull(SemanticsActions.OnClick) != null && !n.config.contains(SemanticsProperties.Disabled)
                    if (words.any { it in '\uE000'..'\uF8FF' }) problem("icon read out", words.take(20))
                    if (clickable && words.isBlank()) problem("no name", "${n.config.getOrNull(SemanticsProperties.Role)} ${n.boundsInRoot}")
                    if (clickable && n.boundsInRoot.width > 0) { val t = n.touchBoundsInRoot; val w = t.width / density; val h = t.height / density
                        // Only what is shown whole: something scrolled half away is measured too small.
                        if (n.boundsInRoot.width >= n.size.width - 1 && n.boundsInRoot.height >= n.size.height - 1 && (w < 47.5f || h < 47.5f)) problem("too small", "'${words.take(24)}' ${w.toInt()}x${h.toInt()}") }
                    if (large) n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.let { get -> val l = ArrayList<TextLayoutResult>(); get(l); l.firstOrNull()?.let { t -> if (t.lineCount == 1 && t.isLineEllipsized(0) && t.layoutInput.maxLines == 1 && words.length < 24) problem("cut off", words) } }
                } }
            }
        }
        assertTrue("looked at $looked of ${routes.size} screens\n" + problems.entries.joinToString("\n") { (k, v) -> "$k (${v.size}): ${v.joinToString("; ")}" }, problems.isEmpty() && looked >= routes.size - SKIPPED.size)
    }
    @Test fun normalText_1() = audit(0, false)
    @Test fun normalText_2() = audit(1, false)
    @Test fun normalText_3() = audit(2, false)
    @Test fun normalText_4() = audit(3, false)
    @Test fun largestText_1() = audit(0, true)
    @Test fun largestText_2() = audit(1, true)
    @Test fun largestText_3() = audit(2, true)
    @Test fun largestText_4() = audit(3, true)

    private companion object { const val PARTS = 4
        /** The splash screen leaves by itself. */
        val SKIPPED = setOf("S001") }
}
