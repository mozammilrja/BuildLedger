package com.buildledger.feature.plan

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildledger.core.calculations.Formula
import com.buildledger.core.data.repo.HandoverCheck
import com.buildledger.core.data.repo.INSPECTION_TEMPLATES
import com.buildledger.core.database.entity.FormulaEntity
import com.buildledger.core.database.entity.IncidentEntity
import com.buildledger.core.database.entity.InspectionEntity
import com.buildledger.core.database.entity.MaintenanceTaskEntity
import com.buildledger.core.database.entity.SiteIssueEntity
import com.buildledger.core.database.entity.WarrantyEntity
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlCards
import com.buildledger.core.designsystem.component.BlTwoPane
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.InspectionResult
import com.buildledger.core.model.IssueStatus
import com.buildledger.core.navigation.S203OpenSnagList
import com.buildledger.core.navigation.S204ReportSnagIssue
import com.buildledger.core.navigation.S242PdfReportPreview
import com.buildledger.core.navigation.S287Inspection
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.rememberOpen
import java.math.BigDecimal
import java.time.LocalDate

@Composable
private fun ResultBadge(r: InspectionResult) = BlBadge(r.label, tone = when (r) { InspectionResult.PASSED -> BadgeTone.SUCCESS; InspectionResult.FAILED -> BadgeTone.ERROR; else -> BadgeTone.NEUTRAL })

/** 286 — Inspections, snags waiting to be put right, incidents. */
@Composable
fun QualityScreen(nav: NavController, vm: HouseViewModel = hiltViewModel()) = HouseScreen(stringResource(R.string.quality), nav, vm) { h ->
    var starting by rememberSaveable { mutableStateOf(false) }; var settling by rememberOpen(h.issues) { it.id }; var incident by rememberSaveable { mutableStateOf(false) }
    settling?.let { Settle(it, vm) { settling = null }; return@HouseScreen }
    BlOverline(stringResource(R.string.inspections)); h.inspections.forEach { d -> BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S287Inspection(d.inspection.id)) }) { BlText(d.inspection.title, BlTheme.type.titleMd); BlText(listOf(IndianFormat.date(d.inspection.epochDay), d.inspection.inspector).filter { it.isNotBlank() }.joinToString(" · "), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary); ResultBadge(d.inspection.result) } }
    if (starting) StartInspection(h.projectId, vm) { starting = false; if (it > 0) nav.navigate(S287Inspection(it)) } else Primary(R.string.inspection_start, "fact_check") { starting = true }
    val open = h.issues.filter { it.status != IssueStatus.RESOLVED }; BlOverline(stringResource(R.string.snags, open.size)); open.forEach { i -> Item(i.title, listOf(i.location, i.assignee, i.dueEpochDay?.let { stringResource(R.string.stage_due) + " " + IndianFormat.date(it) }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "), open = { settling = i }) }
    Second(R.string.snag_add, "add") { nav.navigate(S204ReportSnagIssue()) }; Second(R.string.snag_all) { nav.navigate(S203OpenSnagList) }
    BlOverline(stringResource(R.string.incidents)); h.incidents.forEach { i -> Item(i.title, listOf(IndianFormat.date(i.epochDay), if (i.injured) stringResource(R.string.incident_injured) else "", i.actionTaken).filter { it.isNotBlank() }.joinToString(" · ")) { vm.run { vm.repo.deleteIncident(i) } } }
    if (incident) IncidentForm(h.projectId, vm) { incident = false } else Second(R.string.incident_add, "report") { incident = true }
}

@Composable
private fun StartInspection(project: Long, vm: HouseViewModel, done: (Long) -> Unit) {
    val stages by vm.stages.collectAsStateWithLifecycle(); val keys = INSPECTION_TEMPLATES.keys.toList(); var template by rememberSaveable { mutableStateOf(keys.first()) }; var title by rememberSaveable { mutableStateOf(keys.first()) }; var who by rememberSaveable { mutableStateOf("") }; var stage by rememberSaveable { mutableStateOf<Long?>(null) }; var day by rememberSaveable { mutableStateOf(vm.today.toEpochDay()) }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlCard(Modifier.fillMaxWidth()) { BlDropdown(keys, template, { it }, { template = it; title = it }, fieldLabel = stringResource(R.string.inspection_list)); Field(R.string.inspection_title, title, e["title"]) { title = it }; Field(R.string.inspection_who, who) { who = it }
        if (stages.isNotEmpty()) BlDropdown(listOf(null) + stages, stages.firstOrNull { it.id == stage }, { it?.stage ?: vm.text(R.string.none) }, { stage = it?.id }, fieldLabel = stringResource(R.string.estimate_stage)); BlDateField(LocalDate.ofEpochDay(day), { day = it.toEpochDay() }, label = stringResource(R.string.funding_day), maxDate = vm.today, error = e["date"])
        Primary(R.string.inspection_start) { vm.save({ e = it }, done) { vm.repo.startInspection(InspectionEntity(projectId = project, stageId = stage, title = title, inspector = who.trim(), epochDay = day, createdAt = 0, updatedAt = 0), INSPECTION_TEMPLATES.getValue(template)) } }; Quiet(R.string.cancel) { done(0) } }
}

/** 287 — One inspection, point by point. What isn't good becomes a snag. */
@Composable
fun InspectionScreen(nav: NavController, id: Long, vm: HouseViewModel = hiltViewModel()) = HouseScreen(stringResource(R.string.inspection), nav, vm, wide = true) { h ->
    val d = h.inspections.firstOrNull { it.inspection.id == id } ?: run { Gone(); return@HouseScreen }; var extra by rememberSaveable { mutableStateOf("") }; var approved by rememberSaveable { mutableStateOf(d.inspection.approvedBy) }; var notes by rememberSaveable { mutableStateOf(d.inspection.notes) }; var e by remember { mutableStateOf(emptyMap<String, String>()) }; var gone by remember { mutableStateOf(false) }
    BlText(d.inspection.title, BlTheme.type.headlineMd); ResultBadge(d.inspection.result); val results = listOf(InspectionResult.PASSED, InspectionResult.FAILED, InspectionResult.NOT_APPLICABLE).map { it to it.label }
    BlCards(d.points) { p -> var remark by rememberSaveable(p.id) { mutableStateOf(p.remark) }
        BlCard(Modifier.fillMaxWidth()) { BlText(p.text, BlTheme.type.titleMd); BlSegmented(results, p.result, { r -> vm.run { vm.repo.setPoint(p, r, remark) } }); if (p.result == InspectionResult.FAILED) { Field(R.string.inspection_remark, remark) { remark = it }; if (remark.trim() != p.remark) Second(R.string.save) { vm.run { vm.repo.setPoint(p, p.result, remark) } } } } }
    BlCard(Modifier.fillMaxWidth()) { Field(R.string.inspection_extra, extra) { extra = it }; Second(R.string.add, "add", enabled = extra.isNotBlank()) { val t = extra; extra = ""; vm.run { vm.repo.addPoint(d, t) } } }
    BlCard(Modifier.fillMaxWidth()) { Field(R.string.inspection_approved, approved) { approved = it }; Field(R.string.stage_notes, notes) { notes = it }; e["points"]?.let { BlText(it, BlTheme.type.bodyMd, color = BlTheme.colors.error) }
        Primary(R.string.inspection_finish, "check_circle") { vm.save({ e = it }, { n: Int -> vm.messages.tryEmit(if (n > 0) vm.text(R.string.inspection_snags, n) else vm.text(R.string.saved)) }) { vm.repo.finishInspection(d, approved, notes) } }; BlText(stringResource(R.string.inspection_hint), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary) }
    Quiet(R.string.delete) { gone = true }; if (gone) BlConfirmDialog(stringResource(R.string.inspection_delete), stringResource(R.string.inspection_delete_body), stringResource(R.string.delete), onConfirm = { gone = false; vm.run { vm.repo.deleteInspection(d.inspection); nav.popBackStack() } }, onDismiss = { gone = false })
}

@Composable
private fun Settle(i: SiteIssueEntity, vm: HouseViewModel, done: () -> Unit) {
    var action by rememberSaveable { mutableStateOf(i.correctiveAction) }; var who by rememberSaveable { mutableStateOf(i.checkedBy) }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlCard(Modifier.fillMaxWidth()) { BlText(i.title, BlTheme.type.headlineSm); if (i.description.isNotBlank()) BlText(i.description, BlTheme.type.bodyMd); Field(R.string.snag_action, action, e["action"]) { action = it }; Field(R.string.snag_checked, who, e["checkedBy"]) { who = it }; Primary(R.string.snag_settle, "check_circle") { vm.save({ e = it }, { _: Long -> done() }) { vm.repo.settleIssue(i, action, who) } }; Quiet(R.string.cancel) { done() } }
}

@Composable
private fun IncidentForm(project: Long, vm: HouseViewModel, done: () -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }; var text by rememberSaveable { mutableStateOf("") }; var action by rememberSaveable { mutableStateOf("") }; var hurt by rememberSaveable { mutableStateOf(false) }; var day by rememberSaveable { mutableStateOf(vm.today.toEpochDay()) }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlCard(Modifier.fillMaxWidth()) { Field(R.string.incident_title, title, e["title"]) { title = it }; Field(R.string.incident_text, text) { text = it }; BlSwitchRow(stringResource(R.string.incident_injured), hurt, { hurt = it }); Field(R.string.incident_action, action) { action = it }; BlDateField(LocalDate.ofEpochDay(day), { day = it.toEpochDay() }, label = stringResource(R.string.funding_day), maxDate = vm.today, error = e["date"])
        Primary(R.string.save) { vm.save({ e = it }, { _: Unit -> done() }) { vm.repo.saveIncident(IncidentEntity(projectId = project, epochDay = day, title = title, description = text.trim(), injured = hurt, actionTaken = action.trim(), createdAt = 0, updatedAt = 0)) } }; Quiet(R.string.cancel) { done() } }
}

/** 288 — Warranties and work that comes back. */
@Composable
fun WarrantyScreen(nav: NavController, vm: HouseViewModel = hiltViewModel()) = HouseScreen(stringResource(R.string.warranty), nav, vm, wide = true) { h ->
    val today = vm.today.toEpochDay(); var doing by rememberOpen(h.tasks) { it.id }
    var w by rememberOpen(h.warranties, { WarrantyEntity(projectId = h.projectId, item = "", provider = "", startEpochDay = today, endEpochDay = vm.today.plusYears(1).toEpochDay(), createdAt = 0, updatedAt = 0) }) { it.id }
    var t by rememberOpen(h.tasks, { MaintenanceTaskEntity(projectId = h.projectId, title = "", everyMonths = 6, nextEpochDay = vm.today.plusMonths(6).toEpochDay(), createdAt = 0, updatedAt = 0) }) { it.id }
    w?.let { WarrantyForm(it, vm) { w = null }; return@HouseScreen }; t?.let { TaskForm(it, vm) { t = null }; return@HouseScreen }; doing?.let { TaskDone(it, vm) { doing = null }; return@HouseScreen }
    BlTwoPane({
    BlOverline(stringResource(R.string.warranties)); if (h.warranties.isEmpty()) BlText(stringResource(R.string.warranties_empty), BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary)
    h.warranties.sortedBy { it.endEpochDay < today }.forEach { x -> val left = x.endEpochDay - today; BlCard(Modifier.fillMaxWidth(), onClick = { w = x }) { BlText(x.item, BlTheme.type.titleMd); BlText(listOf(x.provider, x.phone, x.serialNumber).filter { it.isNotBlank() }.joinToString(" · "), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        BlBadge(if (left < 0) stringResource(R.string.warranty_over, IndianFormat.date(x.endEpochDay)) else stringResource(R.string.warranty_until, IndianFormat.date(x.endEpochDay), left), tone = if (left < 0) BadgeTone.NEUTRAL else if (left <= 30) BadgeTone.WARNING else BadgeTone.SUCCESS) } }
    Primary(R.string.warranty_add, "shield") { w = WarrantyEntity(projectId = h.projectId, item = "", provider = "", startEpochDay = today, endEpochDay = vm.today.plusYears(1).toEpochDay(), createdAt = 0, updatedAt = 0) }
    }, {
    BlOverline(stringResource(R.string.maintenance)); h.tasks.forEach { x -> val late = x.nextEpochDay != null && x.nextEpochDay!! <= today; BlCard(Modifier.fillMaxWidth()) { BlText(x.title, BlTheme.type.titleMd); BlText(x.nextEpochDay?.let { stringResource(R.string.maintenance_next, IndianFormat.date(it)) } ?: stringResource(R.string.maintenance_finished), BlTheme.type.bodyMd, color = if (late) BlTheme.colors.error else BlTheme.colors.onSurfaceSecondary)
        h.log.firstOrNull { it.taskId == x.id }?.let { BlText(stringResource(R.string.maintenance_last, IndianFormat.date(it.epochDay), it.note), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary) }; if (x.nextEpochDay != null) Second(R.string.maintenance_done, "check_circle") { doing = x }; Quiet(R.string.maintenance_change) { t = x } } }
    Primary(R.string.maintenance_add, "handyman") { t = MaintenanceTaskEntity(projectId = h.projectId, title = "", everyMonths = 6, nextEpochDay = vm.today.plusMonths(6).toEpochDay(), createdAt = 0, updatedAt = 0) }; BlInfoNote(stringResource(R.string.maintenance_hint))
    })
}

@Composable
private fun WarrantyForm(w0: WarrantyEntity, vm: HouseViewModel, done: () -> Unit) {
    var w by rememberSaveable(stateSaver = listSaver<WarrantyEntity, Any>(save = { listOf(it.item, it.provider, it.phone, it.serialNumber, it.startEpochDay, it.endEpochDay, it.covers, it.notes) }, restore = { w0.copy(item = it[0] as String, provider = it[1] as String, phone = it[2] as String, serialNumber = it[3] as String, startEpochDay = it[4] as Long, endEpochDay = it[5] as Long, covers = it[6] as String, notes = it[7] as String) })) { mutableStateOf(w0) }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlCard(Modifier.fillMaxWidth()) { Field(R.string.warranty_item, w.item, e["item"]) { w = w.copy(item = it) }; Field(R.string.warranty_provider, w.provider, e["provider"]) { w = w.copy(provider = it) }; Field(R.string.warranty_phone, w.phone) { w = w.copy(phone = it) }; Field(R.string.warranty_serial, w.serialNumber) { w = w.copy(serialNumber = it) }
        BlDateField(LocalDate.ofEpochDay(w.startEpochDay), { w = w.copy(startEpochDay = it.toEpochDay()) }, label = stringResource(R.string.warranty_from)); BlDateField(LocalDate.ofEpochDay(w.endEpochDay), { w = w.copy(endEpochDay = it.toEpochDay()) }, label = stringResource(R.string.warranty_to), error = e["end"]); Field(R.string.warranty_covers, w.covers) { w = w.copy(covers = it) }; Field(R.string.stage_notes, w.notes) { w = w.copy(notes = it) }
        Primary(R.string.save) { vm.save({ e = it }, { _: Unit -> done() }) { vm.repo.saveWarranty(w) } }; if (w.id > 0) Quiet(R.string.delete) { vm.run { vm.repo.deleteWarranty(w); done() } }; Quiet(R.string.cancel) { done() } }
}

@Composable
private fun TaskForm(t0: MaintenanceTaskEntity, vm: HouseViewModel, done: () -> Unit) {
    var t by rememberSaveable(stateSaver = listSaver<MaintenanceTaskEntity, Any?>(save = { listOf(it.title, it.nextEpochDay, it.notes) }, restore = { t0.copy(title = it[0] as String, nextEpochDay = it[1] as Long?, notes = it[2] as String) })) { mutableStateOf(t0) }; var months by rememberSaveable { mutableStateOf("${t0.everyMonths}") }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlCard(Modifier.fillMaxWidth()) { Field(R.string.maintenance_title, t.title, e["title"]) { t = t.copy(title = it) }; Field(R.string.maintenance_every, months, e["months"], true) { months = it.filter(Char::isDigit) }; BlDateField(t.nextEpochDay?.let(LocalDate::ofEpochDay), { t = t.copy(nextEpochDay = it.toEpochDay()) }, label = stringResource(R.string.maintenance_first), error = e["next"]); Field(R.string.stage_notes, t.notes) { t = t.copy(notes = it) }
        Primary(R.string.save) { vm.save({ e = it }, { _: Unit -> done() }) { vm.repo.saveTask(t.copy(everyMonths = months.toIntOrNull() ?: 0)) } }; if (t.id > 0) Quiet(R.string.delete) { vm.run { vm.repo.deleteTask(t); done() } }; Quiet(R.string.cancel) { done() } }
}

@Composable
private fun TaskDone(t: MaintenanceTaskEntity, vm: HouseViewModel, done: () -> Unit) {
    var day by rememberSaveable { mutableStateOf(vm.today.toEpochDay()) }; var note by rememberSaveable { mutableStateOf("") }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlCard(Modifier.fillMaxWidth()) { BlText(t.title, BlTheme.type.headlineSm); BlDateField(LocalDate.ofEpochDay(day), { day = it.toEpochDay() }, label = stringResource(R.string.maintenance_when), maxDate = vm.today, error = e["date"]); Field(R.string.funding_note, note) { note = it }; Primary(R.string.maintenance_done, "check_circle") { vm.save({ e = it }, { _: Unit -> done() }) { vm.repo.taskDone(t, day, note) } }; Quiet(R.string.cancel) { done() } }
}

/** 289 — Handing over: work by work, with what is still open. */
@Composable
fun HandoverScreen(nav: NavController, vm: HouseViewModel = hiltViewModel()) = HouseScreen(stringResource(R.string.handover), nav, vm, wide = true) { h ->
    var doing by rememberOpen(h.handovers) { it.account.id }; doing?.let { HandoverForm(it, vm) { doing = null }; return@HouseScreen }
    val left = h.handovers.count { it.handover == null }; if (h.handovers.isEmpty()) BlEmptyState("handshake", stringResource(R.string.handover_empty), "") else BlAlertBanner(stringResource(R.string.handover), if (left == 0) stringResource(R.string.handover_all) else stringResource(R.string.handover_left, left), tone = if (left == 0) BadgeTone.SUCCESS else BadgeTone.WARNING, icon = "handshake")
    BlCards(h.handovers) { x -> BlCard(Modifier.fillMaxWidth(), onClick = { doing = x }) { BlText("${x.account.code} · ${x.account.name}", BlTheme.type.titleMd); x.handover?.let { BlBadge(stringResource(R.string.handover_on, IndianFormat.date(it.epochDay)), tone = BadgeTone.SUCCESS) }
        if (x.due.isPositive) BlText(stringResource(R.string.handover_due, x.due.inr()), BlTheme.type.bodyMd, color = BlTheme.colors.warning); if (x.overpaid.isPositive) BlText(stringResource(R.string.handover_over, x.overpaid.inr()), BlTheme.type.bodyMd, color = BlTheme.colors.warning); if (x.openIssues > 0) BlText(stringResource(R.string.handover_snags, x.openIssues), BlTheme.type.bodyMd, color = BlTheme.colors.warning); if (x.ready && x.handover == null) BlText(stringResource(R.string.handover_ready), BlTheme.type.bodyMd, color = BlTheme.colors.success) } }
    Second(R.string.handover_report, "description") { nav.navigate(S242PdfReportPreview("completion")) }
}

@Composable
private fun HandoverForm(x: HandoverCheck, vm: HouseViewModel, done: () -> Unit) {
    var day by rememberSaveable { mutableStateOf(x.handover?.epochDay ?: vm.today.toEpochDay()) }; var papers by rememberSaveable { mutableStateOf(x.handover?.documentsReceived ?: false) }; var notes by rememberSaveable { mutableStateOf(x.handover?.notes.orEmpty()) }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlCard(Modifier.fillMaxWidth()) { BlText(x.account.name, BlTheme.type.headlineSm); if (!x.ready) BlText(stringResource(R.string.handover_not_ready), BlTheme.type.bodyMd, color = BlTheme.colors.warning); BlDateField(LocalDate.ofEpochDay(day), { day = it.toEpochDay() }, label = stringResource(R.string.handover_day), maxDate = vm.today, error = e["date"]); BlSwitchRow(stringResource(R.string.handover_papers), papers, { papers = it }); Field(R.string.stage_notes, notes) { notes = it }
        Primary(R.string.handover_accept, "handshake") { vm.save({ e = it }, { _: Unit -> done() }) { vm.repo.handOver(x, day, papers, notes) } }; x.handover?.let { Quiet(R.string.handover_undo) { vm.run { vm.repo.undoHandover(it); done() } } }; Quiet(R.string.cancel) { done() } }
}

/** 290 — Calculations of the owner's own. */
@Composable
fun FormulasScreen(nav: NavController, vm: HouseViewModel = hiltViewModel()) = com.buildledger.core.designsystem.component.BlScreen(stringResource(R.string.formulas), onBack = { nav.popBackStack() }, loading = vm.formulas.collectAsStateWithLifecycle().value == null) {
    val list by vm.formulas.collectAsStateWithLifecycle(); var editing by rememberOpen(list.orEmpty(), { FormulaEntity(name = "", expression = "", createdAt = 0, updatedAt = 0) }) { it.id }; val f = list
    if (f == null) return@BlScreen; editing?.let { FormulaForm(it, vm) { editing = null }; return@BlScreen }
    if (f.isEmpty()) BlEmptyState("functions", stringResource(R.string.formulas_empty), stringResource(R.string.formulas_empty_body)); f.forEach { x -> FormulaCard(x) { editing = x } }
    Primary(R.string.formula_add, "add") { editing = FormulaEntity(name = "", expression = "", createdAt = 0, updatedAt = 0) }
}

@Composable
private fun FormulaCard(f: FormulaEntity, change: () -> Unit) {
    val parsed = remember(f.expression) { runCatching { Formula.parse(f.expression) }.getOrNull() }; val values = rememberSaveable(f.id, f.expression, saver = mapSaver(save = { it.toMap() }, restore = { m -> mutableStateMapOf<String, String>().apply { m.forEach { (k, v) -> put(k, v as String) } } })) { mutableStateMapOf<String, String>() }
    BlCard(Modifier.fillMaxWidth()) { BlText(f.name, BlTheme.type.titleMd); BlText(f.expression, BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
        parsed?.variables?.forEach { v -> com.buildledger.core.designsystem.component.BlTextField(values[v].orEmpty(), { values[v] = it }, label = v, keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal) }
        val given = parsed?.variables.orEmpty().mapNotNull { v -> values[v]?.replace(",", "")?.trim()?.toBigDecimalOrNull()?.let { v to it } }.toMap()
        if (parsed != null && given.size == parsed.variables.size) { val r = runCatching { parsed.calculate(given) }; r.onSuccess { BlKeyValue(stringResource(R.string.formula_result), "${format(it)} ${f.unit}".trim(), emphasis = true) }.onFailure { BlText(it.message.orEmpty(), BlTheme.type.bodyMd, color = BlTheme.colors.error) } }
        Quiet(R.string.maintenance_change) { change() } }
}
private fun format(v: BigDecimal): String = if (v.abs() < BigDecimal("0.01") && v.signum() != 0) v.toPlainString() else IndianFormat.quantity(v, 4)

@Composable
private fun FormulaForm(f0: FormulaEntity, vm: HouseViewModel, done: () -> Unit) {
    var f by rememberSaveable(stateSaver = listSaver<FormulaEntity, String>(save = { listOf(it.name, it.expression, it.unit) }, restore = { f0.copy(name = it[0], expression = it[1], unit = it[2]) })) { mutableStateOf(f0) }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlCard(Modifier.fillMaxWidth()) { Field(R.string.funding_name, f.name, e["name"]) { f = f.copy(name = it) }; Field(R.string.formula_text, f.expression, e["expression"]) { f = f.copy(expression = it) }; BlText(stringResource(R.string.formula_hint), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary); Field(R.string.formula_unit, f.unit) { f = f.copy(unit = it) }
        Primary(R.string.save) { vm.save({ e = it }, { _: Unit -> done() }) { vm.repo.saveFormula(f) } }; if (f.id > 0) Quiet(R.string.delete) { vm.run { vm.repo.deleteFormula(f); done() } }; Quiet(R.string.cancel) { done() } }
}
