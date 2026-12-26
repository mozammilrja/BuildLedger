package com.buildledger.feature.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.data.repo.PlanSnapshot
import com.buildledger.core.database.entity.StageMaterialEntity
import com.buildledger.core.database.entity.StageMilestoneEntity
import com.buildledger.core.database.entity.WorkProgressEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlCards
import com.buildledger.core.designsystem.component.BlTwoPane
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.finance.plan.StageInput
import com.buildledger.core.finance.plan.StagePlanner
import com.buildledger.core.finance.plan.StageState
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.navigation.S200SiteDiaryDetail
import com.buildledger.core.navigation.S272PlanHub
import com.buildledger.core.navigation.S273Journey
import com.buildledger.core.navigation.S274Stage
import com.buildledger.core.navigation.S275BudgetForecast
import com.buildledger.core.navigation.S276Funding
import com.buildledger.core.navigation.S277FundingSource
import com.buildledger.core.navigation.S278CashFlow
import com.buildledger.core.navigation.S279EmiCalculator
import com.buildledger.core.navigation.S280Quotations
import com.buildledger.core.navigation.S281Quotation
import com.buildledger.core.navigation.S282CompareQuotations
import com.buildledger.core.navigation.S283Estimate
import com.buildledger.core.navigation.S284RoomPlans
import com.buildledger.core.navigation.S285RoomPlan
import com.buildledger.core.navigation.S286Quality
import com.buildledger.core.navigation.S287Inspection
import com.buildledger.core.navigation.S288WarrantyMaintenance
import com.buildledger.core.navigation.S289Handover
import com.buildledger.core.navigation.S290Formulas
import com.buildledger.core.navigation.S291HouseEstimate
import com.buildledger.core.ui.inr
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** Planning: construction journey, budget, funding and loans (272 to 279). */
fun NavGraphBuilder.planGraph(nav: NavController) {
    composable<S272PlanHub> { PlanHubScreen(nav) }
    composable<S273Journey> { JourneyScreen(nav) }
    composable<S274Stage> { StageScreen(nav, it.toRoute<S274Stage>().stageId) }
    composable<S275BudgetForecast> { BudgetForecastScreen(nav) }
    composable<S276Funding> { FundingScreen(nav) }
    composable<S277FundingSource> { FundingSourceScreen(nav, it.toRoute<S277FundingSource>().sourceId) }
    composable<S278CashFlow> { CashFlowScreen(nav) }
    composable<S279EmiCalculator> { EmiScreen(nav) }
    composable<S280Quotations> { QuotationsScreen(nav) }
    composable<S281Quotation> { val r = it.toRoute<S281Quotation>(); QuotationScreen(nav, r.quotationId, r.subject) }
    composable<S282CompareQuotations> { CompareScreen(nav, it.toRoute<S282CompareQuotations>().subject) }
    composable<S283Estimate> { EstimateScreen(nav) }
    composable<S284RoomPlans> { RoomPlansScreen(nav) }
    composable<S285RoomPlan> { RoomPlanScreen(nav, it.toRoute<S285RoomPlan>().roomId) }
    composable<S286Quality> { QualityScreen(nav) }
    composable<S287Inspection> { InspectionScreen(nav, it.toRoute<S287Inspection>().inspectionId) }
    composable<S288WarrantyMaintenance> { WarrantyScreen(nav) }
    composable<S289Handover> { HandoverScreen(nav) }
    composable<S290Formulas> { FormulasScreen(nav) }
    composable<S291HouseEstimate> { HouseEstimateScreen(nav) }
}

/** 272 — Overview of the plan. */
@Composable
fun PlanHubScreen(nav: NavController, vm: PlanViewModel = hiltViewModel()) = PlanScreen(stringResource(R.string.plan_title), nav, vm, wide = true) { p ->
    val c = BlTheme.colors; val open = p.stages.filter { it.state != StageState.SKIPPED }; val overall = StagePlanner.overall(p.stages)
    BlTwoPane({
    BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S273Journey) }) {
        BlOverline(stringResource(R.string.plan_overall))
        BlText("$overall%", BlTheme.type.displayLgMobile); BlProgressBar(overall / 100f)
        BlText(stringResource(R.string.plan_journey_line, open.count { it.state == StageState.DONE }, open.size, p.stages.filter { it.state == StageState.RUNNING }.joinToString { it.name }.ifEmpty { stringResource(R.string.plan_nothing_running) }), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
    BudgetNotice(p, vm, nav)
    BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
        BlNavRow(stringResource(R.string.plan_journey), icon = "timeline") { nav.navigate(S273Journey) }
        BlNavRow(stringResource(R.string.plan_budget), icon = "pie_chart", subtitle = if (p.budget.stageBudgets.isPositive) stringResource(R.string.plan_budget_line, p.budget.forecast.inr()) else if (p.budget.overall.isPositive) stringResource(R.string.budget_line, p.budget.recorded.inr(), p.budget.overall.inr()) else stringResource(R.string.plan_no_budget)) { nav.navigate(S275BudgetForecast) }
        BlNavRow(stringResource(R.string.plan_funding), icon = "account_balance", subtitle = if (p.funding.isEmpty()) stringResource(R.string.plan_no_funding) else stringResource(R.string.plan_funding_line, p.received.inr(), p.available.inr())) { nav.navigate(S276Funding) }
        BlNavRow(stringResource(R.string.plan_cash), icon = "trending_up", subtitle = stringResource(R.string.plan_cash_line)) { nav.navigate(S278CashFlow) }
        BlNavRow(stringResource(R.string.plan_emi), icon = "calculate", subtitle = stringResource(R.string.plan_emi_line)) { nav.navigate(S279EmiCalculator) }
    }
    }, {
    BlOverline(stringResource(R.string.plan_before))
    BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
        BlNavRow(stringResource(R.string.quotes), icon = "description") { nav.navigate(S280Quotations) }; BlNavRow(stringResource(R.string.estimate), icon = "calculate") { nav.navigate(S283Estimate) }; BlNavRow(stringResource(R.string.rooms), icon = "meeting_room") { nav.navigate(S284RoomPlans) }
        BlNavRow(stringResource(R.string.rough), icon = "home") { nav.navigate(S291HouseEstimate) }; BlNavRow(stringResource(R.string.formulas), icon = "functions") { nav.navigate(S290Formulas) }
    }
    BlOverline(stringResource(R.string.plan_after))
    BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
        BlNavRow(stringResource(R.string.quality), icon = "fact_check") { nav.navigate(S286Quality) }; BlNavRow(stringResource(R.string.handover), icon = "handshake") { nav.navigate(S289Handover) }; BlNavRow(stringResource(R.string.warranty), icon = "shield") { nav.navigate(S288WarrantyMaintenance) }
    }
    })
}

@Composable
private fun StateBadge(s: StageInput) = when (s.state) {
    StageState.PLANNED -> BlBadge(stringResource(R.string.state_planned)); StageState.RUNNING -> BlBadge(stringResource(R.string.state_running), tone = BadgeTone.WARNING)
    StageState.DONE -> BlBadge(stringResource(R.string.state_done), tone = BadgeTone.SUCCESS); StageState.SKIPPED -> BlBadge(stringResource(R.string.state_skipped))
}

@Composable
private fun dates(a: Long?, b: Long?): String? = if (a == null && b == null) null else stringResource(R.string.stage_dates, a?.let(IndianFormat::date) ?: "…", b?.let(IndianFormat::date) ?: "…")

/** 273 — All stages from planning to handover. */
@Composable
fun JourneyScreen(nav: NavController, vm: PlanViewModel = hiltViewModel()) = PlanScreen(stringResource(R.string.plan_journey), nav, vm, wide = true) { p ->
    var adding by rememberSaveable { mutableStateOf(false) }; var name by rememberSaveable { mutableStateOf("") }; var error by remember { mutableStateOf<String?>(null) }; var ordering by remember { mutableStateOf(false) }; var planning by remember { mutableStateOf(false) }
    val c = BlTheme.colors; val today = vm.today.toEpochDay()
    if (p.stages.isEmpty()) BlEmptyState("timeline", stringResource(R.string.journey_empty), stringResource(R.string.journey_empty_body))
    BlCards(p.rows.indices.toList()) { i -> val row = p.rows[i]
        val s = p.stages[i]; val cost = p.budget.stages[i].cost
        BlCard(Modifier.fillMaxWidth(), onClick = if (ordering) null else ({ nav.navigate(S274Stage(row.id)) })) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                Column(Modifier.weight(1f)) { BlText("${i + 1}. ${s.name}", BlTheme.type.titleMd, color = if (s.state == StageState.SKIPPED) c.onSurfaceSecondary else c.onSurface) }
                if (ordering) { BlIconButton("arrow_upward", stringResource(R.string.journey_up, s.name), enabled = i > 0) { vm.run { vm.repo.move(p.projectId, row.id, true) } }; BlIconButton("arrow_downward", stringResource(R.string.journey_down, s.name), enabled = i < p.rows.lastIndex) { vm.run { vm.repo.move(p.projectId, row.id, false) } } }
                else StateBadge(s)
            }
            if (!ordering && s.state != StageState.SKIPPED) {
                if (s.state == StageState.RUNNING) BlProgressBar(s.percent / 100f)
                (if (s.state == StageState.DONE) dates(s.started, s.completed) else dates(s.plannedStart, s.plannedEnd))?.let { BlText(it, BlTheme.type.monoSm, color = c.onSurfaceSecondary) }
                val late = StagePlanner.lateDays(s, today); if (late > 0 && s.state != StageState.DONE) BlText(stringResource(R.string.stage_late, late), BlTheme.type.bodySm, color = c.error)
                if (s.state == StageState.PLANNED) StagePlanner.waitingFor(p.stages, s).takeIf { it.isNotEmpty() }?.let { w -> BlText(stringResource(R.string.stage_waits, w.joinToString { it.name }), BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
                if (cost.isPositive || s.budget.isPositive) BlText(if (s.budget.isPositive) stringResource(R.string.stage_cost_of, cost.inr(), s.budget.inr()) else stringResource(R.string.stage_cost, cost.inr()), BlTheme.type.bodySm, color = if (s.budget.isPositive && cost > s.budget) c.error else c.onSurfaceSecondary)
            }
        }
    }
    if (p.rows.size > 1) BlButton(stringResource(if (ordering) R.string.journey_order_done else R.string.journey_order), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { ordering = !ordering }
    if (!ordering) {
        if (adding) BlCard(Modifier.fillMaxWidth()) {
            BlTextField(name, { name = it; error = null }, label = stringResource(R.string.journey_name), error = error)
            BlButton(stringResource(R.string.add), Modifier.fillMaxWidth()) { vm.save({ error = it["name"] }, { adding = false; name = "" }) { vm.repo.addStage(p.projectId, name) } }
        } else BlButton(stringResource(R.string.journey_add), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "add") { adding = true }
        if (p.rows.isNotEmpty()) BlButton(stringResource(R.string.journey_dates), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "schedule") { planning = true }
        BlCard(Modifier.fillMaxWidth()) {
            BlText(stringResource(R.string.journey_full_hint), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            BlButton(stringResource(R.string.journey_full), Modifier.fillMaxWidth(), style = if (p.rows.isEmpty()) BlButtonStyle.PRIMARY else BlButtonStyle.OUTLINED) { vm.run { vm.messages.tryEmit(vm.text(R.string.journey_added, vm.repo.addHouseStages(p.projectId))) } }
        }
    }
    if (planning) BlConfirmDialog(stringResource(R.string.journey_dates_title), stringResource(R.string.journey_dates_body), stringResource(R.string.journey_dates), onConfirm = { planning = false; vm.run { vm.messages.tryEmit(vm.text(R.string.journey_dated, vm.repo.planDates(p.projectId))) } },
        onDismiss = { planning = false }, icon = "schedule", destructive = false)
}

/** 274 — One stage: progress, dates, budget, what it waits for, its costs, milestones, material and diary. */
@Composable
fun StageScreen(nav: NavController, stageId: Long, vm: PlanViewModel = hiltViewModel()) = PlanScreen(stringResource(R.string.plan_journey), nav, vm, wide = true) { p ->
    val row = p.row(stageId) ?: run { Gone(); return@PlanScreen }; val stage = p.stage(stageId)!!; val c = BlTheme.colors
    var deleting by remember { mutableStateOf(false) }
    BlTwoPane({
    BlCard(Modifier.fillMaxWidth()) { Row(verticalAlignment = Alignment.CenterVertically) { BlText(stage.name, BlTheme.type.headlineMd, Modifier.weight(1f)); StateBadge(stage) }; if (stage.state != StageState.SKIPPED) { BlProgressBar(stage.percent / 100f); BlText("${stage.percent}%", BlTheme.type.monoMd) } }
    StageForm(row, vm)
    }, {
    Waits(p, stage, vm); Costs(p, stage, vm); Milestones(p, stageId, vm); Materials(p, stageId, vm)
    val diary = p.diary.filter { it.stage == stage.name }
    if (diary.isNotEmpty()) { BlOverline(stringResource(R.string.stage_diary)); diary.take(10).forEach { d -> BlListCard(IndianFormat.date(d.epochDay), subtitle = d.workDone.take(80), leadingIcon = "event_note", onClick = { nav.navigate(S200SiteDiaryDetail(d.id)) }) } }
    BlButton(stringResource(R.string.stage_delete), Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED, icon = "delete") { deleting = true }
    })
    if (deleting) BlConfirmDialog(stringResource(R.string.stage_delete_title), stringResource(R.string.stage_delete_body), stringResource(R.string.stage_delete), onConfirm = { deleting = false; vm.run { vm.repo.deleteStage(stageId); nav.popBackStack() } }, onDismiss = { deleting = false })
}

@Composable
private fun StageForm(row: WorkProgressEntity, vm: PlanViewModel) {
    var name by rememberSaveable(row.updatedAt) { mutableStateOf(row.stage) }; var percent by rememberSaveable(row.updatedAt) { mutableStateOf(row.percent) }; var skipped by rememberSaveable(row.updatedAt) { mutableStateOf(row.skipped) }
    var ps by rememberSaveable(row.updatedAt) { mutableStateOf(row.plannedStartEpochDay) }; var pe by rememberSaveable(row.updatedAt) { mutableStateOf(row.plannedEndEpochDay) }; var started by rememberSaveable(row.updatedAt) { mutableStateOf(row.startedEpochDay) }; var completed by rememberSaveable(row.updatedAt) { mutableStateOf(row.completedEpochDay) }
    var budget by rememberSaveable(row.updatedAt) { mutableStateOf(if (row.budgetPaise > 0) IndianFormat.rupees(Money(row.budgetPaise), symbol = false) else "") }; var days by rememberSaveable(row.updatedAt) { mutableStateOf(if (row.days > 0) "${row.days}" else "") }; var notes by rememberSaveable(row.updatedAt) { mutableStateOf(row.notes) }
    var e by remember { mutableStateOf(emptyMap<String, String>()) }; val today = vm.today
    @Composable fun day(label: Int, v: Long?, error: String?, past: Boolean, set: (Long) -> Unit) = BlDateField(v?.let(LocalDate::ofEpochDay), { set(it.toEpochDay()) }, label = stringResource(label), error = error, maxDate = if (past) today else null)
    BlCard(Modifier.fillMaxWidth()) {
        BlTextField(name, { name = it }, label = stringResource(R.string.journey_name), error = e["name"])
        BlSwitchRow(stringResource(R.string.stage_skip), skipped, { skipped = it }, subtitle = stringResource(R.string.stage_skip_hint))
        if (!skipped) {
            BlOverline(stringResource(R.string.stage_progress)); BlSegmented((listOf(0, 25, 50, 75, 100) + percent).distinct().sorted().map { it to "$it%" }, percent, { percent = it })
            day(R.string.stage_planned_start, ps, e["plannedStart"], false) { ps = it }; day(R.string.stage_planned_end, pe, e["plannedEnd"], false) { pe = it }
            if (percent > 0) day(R.string.stage_started, started, e["started"], true) { started = it }
            if (percent == 100) day(R.string.stage_completed, completed, e["completed"], true) { completed = it }
            BlTextField(days, { days = it.filter(Char::isDigit) }, label = stringResource(R.string.stage_days), keyboardType = KeyboardType.Number, error = e["days"])
            BlTextField(budget, { budget = it }, label = stringResource(R.string.stage_budget), keyboardType = KeyboardType.Decimal, error = e["budget"])
        }
        BlTextField(notes, { notes = it }, label = stringResource(R.string.stage_notes), singleLine = false, minLines = 2)
        BlButton(stringResource(R.string.save), Modifier.fillMaxWidth()) {
            val b = money(budget); if (b == null) e = mapOf("budget" to vm.text(R.string.emi_error)) else vm.save({ e = it }, { vm.messages.tryEmit(vm.text(R.string.saved)) }) {
                vm.repo.saveStage(row.copy(stage = name, percent = percent, skipped = skipped, plannedStartEpochDay = ps, plannedEndEpochDay = pe, startedEpochDay = if (percent > 0) started else null, completedEpochDay = if (percent == 100) completed else null, budgetPaise = b.paise, days = days.toIntOrNull() ?: 0, notes = notes.trim())) }
        }
    }
}

@Composable
private fun Waits(p: PlanSnapshot, stage: StageInput, vm: PlanViewModel) {
    var picking by remember { mutableStateOf(false) }
    BlCard(Modifier.fillMaxWidth()) {
        BlOverline(stringResource(R.string.stage_order))
        BlText(p.stages.filter { it.id in stage.dependsOn }.joinToString { it.name }.ifEmpty { stringResource(R.string.stage_order_none) }, BlTheme.type.bodyMd)
        BlButton(stringResource(R.string.stage_order_pick), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { picking = true }
    }
    if (picking) BlBottomSheet(stringResource(R.string.stage_order_pick), { picking = false }) {
        LazyColumn(Modifier.heightIn(max = 480.dp)) { items(p.stages.filter { it.id != stage.id }) { o ->
            BlSwitchRow(o.name, o.id in stage.dependsOn, { on -> vm.save({ m -> m.values.firstOrNull()?.let { picking = false; vm.messages.tryEmit(it) } }, {}, "waits for ${o.id}") { vm.repo.setWaits(p.projectId, stage.id, o.id, on) } }) } }
    }
}

@Composable
private fun Costs(p: PlanSnapshot, stage: StageInput, vm: PlanViewModel) {
    var picking by remember { mutableStateOf(false) }; val c = BlTheme.colors
    BlOverline(stringResource(R.string.stage_costs))
    val mine = p.itemsOf(stage.id)
    if (mine.isEmpty()) BlText(stringResource(R.string.stage_costs_none), BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
    mine.forEach { i -> BlCard(Modifier.fillMaxWidth()) { Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { BlText(i.name, BlTheme.type.titleMd); BlText(i.cost.inr(), BlTheme.type.monoMd, color = c.onSurfaceSecondary) }
        BlIconButton("close", stringResource(R.string.remove_item, i.name)) { vm.run { vm.repo.assign(p.projectId, i, null) } } } } }
    BlButton(stringResource(R.string.stage_costs_pick), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "add") { picking = true }
    BlInfoNote(stringResource(R.string.stage_costs_hint))
    if (picking) BlBottomSheet(stringResource(R.string.stage_costs_pick), { picking = false }) {
        val rest = p.items.filter { p.stageOf[it.type to it.id] != stage.id }
        if (rest.isEmpty()) BlText(stringResource(R.string.stage_costs_free), BlTheme.type.bodyMd)
        LazyColumn(Modifier.heightIn(max = 480.dp)) { items(rest) { i -> val now = p.stageOf[i.type to i.id]?.let { p.stage(it)?.name }
            BlNavRow(i.name, subtitle = listOfNotNull(i.cost.inr(), now?.let { stringResource(R.string.stage_now_in, it) }).joinToString(" · ")) { vm.run { vm.repo.assign(p.projectId, i, stage.id) }; picking = false } } }
    }
}

@Composable
private fun Milestones(p: PlanSnapshot, stage: Long, vm: PlanViewModel) {
    var title by rememberSaveable { mutableStateOf("") }; var due by rememberSaveable { mutableStateOf<Long?>(null) }; var error by remember { mutableStateOf<String?>(null) }; var adding by rememberSaveable { mutableStateOf(false) }; val today = vm.today.toEpochDay()
    BlOverline(stringResource(R.string.stage_milestones))
    p.milestones.filter { it.stageId == stage }.forEach { m -> BlCard(Modifier.fillMaxWidth()) { Row(verticalAlignment = Alignment.CenterVertically) {
        BlSwitchRow(m.title, m.doneEpochDay != null, { on -> vm.run { vm.repo.saveMilestone(m.copy(doneEpochDay = if (on) today else null)) } }, Modifier.weight(1f), subtitle = m.dueEpochDay?.let { stringResource(R.string.stage_due) + " " + IndianFormat.date(it) + if (m.doneEpochDay == null && it < today) " · " + stringResource(R.string.stage_late, today - it) else "" })
        BlIconButton("close", stringResource(R.string.remove_item, m.title)) { vm.run { vm.repo.deleteMilestone(m) } } } } }
    if (adding) BlCard(Modifier.fillMaxWidth()) {
        BlTextField(title, { title = it; error = null }, label = stringResource(R.string.stage_milestone_name), error = error); BlDateField(due?.let(LocalDate::ofEpochDay), { due = it.toEpochDay() }, label = stringResource(R.string.stage_due))
        BlButton(stringResource(R.string.add), Modifier.fillMaxWidth()) { vm.save({ error = it["title"] }, { title = ""; due = null; adding = false }) { vm.repo.saveMilestone(StageMilestoneEntity(stageId = stage, title = title, dueEpochDay = due, createdAt = 0)) } }
    } else BlButton(stringResource(R.string.add), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "flag") { adding = true }
}

@Composable
private fun Materials(p: PlanSnapshot, stage: Long, vm: PlanViewModel) {
    var name by rememberSaveable { mutableStateOf("") }; var quantity by rememberSaveable { mutableStateOf("") }; var unit by rememberSaveable { mutableStateOf("") }; var by by rememberSaveable { mutableStateOf<Long?>(null) }; var e by remember { mutableStateOf(emptyMap<String, String>()) }; var adding by rememberSaveable { mutableStateOf(false) }
    BlOverline(stringResource(R.string.stage_materials))
    p.materials.filter { it.stageId == stage }.forEach { m -> BlCard(Modifier.fillMaxWidth()) { Row(verticalAlignment = Alignment.CenterVertically) {
        val q = IndianFormat.quantity(m.quantity); Column(Modifier.weight(1f)) { BlText(m.name, BlTheme.type.titleMd); BlText(m.neededByEpochDay?.let { stringResource(R.string.stage_material_by, q, m.unit, IndianFormat.date(it)) } ?: stringResource(R.string.stage_material_line, q, m.unit), BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary) }
        BlIconButton("close", stringResource(R.string.remove_item, m.name)) { vm.run { vm.repo.deleteMaterial(m) } } } } }
    if (adding) BlCard(Modifier.fillMaxWidth()) {
        BlTextField(name, { name = it }, label = stringResource(R.string.stage_material_name), error = e["name"]); BlTextField(quantity, { quantity = it }, label = stringResource(R.string.stage_quantity), keyboardType = KeyboardType.Decimal, error = e["quantity"]); BlTextField(unit, { unit = it }, label = stringResource(R.string.stage_unit), error = e["unit"])
        BlDateField(by?.let(LocalDate::ofEpochDay), { by = it.toEpochDay() }, label = stringResource(R.string.stage_needed_by))
        BlButton(stringResource(R.string.add), Modifier.fillMaxWidth()) { vm.save({ e = it }, { name = ""; quantity = ""; unit = ""; by = null; adding = false }) { vm.repo.saveMaterial(StageMaterialEntity(stageId = stage, name = name, quantity = quantity.replace(",", "").toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO, unit = unit, neededByEpochDay = by, createdAt = 0)) } }
    } else BlButton(stringResource(R.string.add), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "inventory_2") { adding = true }
}
