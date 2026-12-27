package com.buildledger.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.backup.BackupManager
import com.buildledger.core.backup.RestoreCheck
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTwoPane
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One project's five totals, as the home screen and the ledger show them. */
data class ProjectTotals(val name: String, val cost: Money, val paid: Money, val dues: Money, val overpaid: Money, val net: Money)

@HiltViewModel
class RestoreCheckViewModel @Inject constructor(private val backup: BackupManager, projects: ProjectRepository, finance: FinanceRepository) : ViewModel() {
    val check: RestoreCheck? = backup.restoreCheck()
    private val _totals = MutableStateFlow<List<ProjectTotals>>(emptyList()); val totals = _totals.asStateFlow()
    /** Null until the files have been read back: the names of those missing or changed. */
    private val _files = MutableStateFlow<List<String>?>(null); val files = _files.asStateFlow()

    init {
        backup.restoreCheckSeen()
        viewModelScope.launch {
            _totals.value = combine(projects.observeProjects(), projects.observeArchived()) { a, b -> a + b }.first()
                .map { p -> finance.observeFinance(p.id).first().summary.let { ProjectTotals(p.name, it.totalCost, it.totalPaid, it.grossDues, it.unverifiedOverpayment, it.netDifference) } }
        }
        if (check != null) viewModelScope.launch { _files.value = runCatching { backup.checkFiles() }.getOrElse { listOf(it.message.orEmpty()) } }
    }
}

/** The records people know by name, and where they are kept; every other table is counted under "Everything else". */
private val KINDS = listOf(R.string.rc_projects to listOf("projects"), R.string.rc_work to listOf("work_accounts"), R.string.rc_workers to listOf("workers"), R.string.rc_contractors to listOf("contractors"),
    R.string.rc_attendance to listOf("attendance"), R.string.rc_payments to listOf("payments"), R.string.rc_expenses to listOf("expenses"), R.string.rc_contracts to listOf("contracts", "contract_milestones"),
    R.string.rc_materials to listOf("materials", "purchases", "purchase_items", "stock_movements", "suppliers"), R.string.rc_measurements to listOf("measurements", "measurement_sections"),
    R.string.rc_documents to listOf("documents", "attachments"), R.string.rc_site to listOf("site_logs", "work_progress", "site_issues", "checklist_items", "curing_schedules"))

/** 292 — After a restore: what was in the backup and what is in the app now, side by side. */
@Composable
fun RestoreCheckScreen(nav: NavController, vm: RestoreCheckViewModel = hiltViewModel()) {
    val totals by vm.totals.collectAsStateWithLifecycle(); val files by vm.files.collectAsStateWithLifecycle(); val c = BlTheme.colors
    BlScreen(stringResource(R.string.rc_title), subtitle = vm.check?.let { stringResource(R.string.rc_subtitle, IndianFormat.dateTime(it.backupAt), it.appVersion) }, onBack = { nav.popBackStack() }, wide = true) {
        val k = vm.check
        if (k == null) { BlEmptyState("restore", stringResource(R.string.rc_none), stringResource(R.string.rc_none_hint)); return@BlScreen }
        val bad = files
        val good = k.same && bad?.isEmpty() != false
        BlAlertBanner(stringResource(if (good) R.string.rc_same else R.string.rc_different), if (good) stringResource(R.string.rc_same_hint, IndianFormat.groupDigits("${k.records}")) else stringResource(R.string.rc_different_hint),
            tone = if (good) BadgeTone.SUCCESS else BadgeTone.ERROR, icon = if (good) "verified" else "error")
        BlTwoPane({
            BlCard(Modifier.fillMaxWidth()) {
                Row { BlOverline(stringResource(R.string.rc_records), Modifier.weight(1f).padding(end = BlSpace.sm)); BlOverline(stringResource(R.string.rc_columns)) }
                val known = KINDS.flatMap { it.second }.toSet()
                (KINDS + (R.string.rc_other to k.before.keys.filter { it !in known })).forEach { (label, tables) -> CountRow(stringResource(label), tables, k) }
                CountRow(stringResource(R.string.rc_files), k.filesBefore.toLong(), k.filesAfter.toLong(), true)
            }
            BlCard(Modifier.fillMaxWidth()) {
                BlOverline(stringResource(R.string.rc_file_check))
                BlText(when { bad == null -> stringResource(R.string.rc_file_running); bad.isEmpty() -> stringResource(R.string.rc_file_good); else -> stringResource(R.string.rc_file_bad, bad.take(5).joinToString()) },
                    BlTheme.type.bodySm, color = if (bad.isNullOrEmpty()) c.onSurfaceSecondary else c.error)
            }
        }, {
            BlCard(Modifier.fillMaxWidth()) {
                BlOverline(stringResource(R.string.rc_amounts)); BlText(stringResource(R.string.rc_amounts_hint), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                listOf(R.string.rc_payments to ("payments" to "amountPaise"), R.string.rc_expenses to ("expenses" to "amountPaise"), R.string.rc_expenses_paid to ("expenses" to "paidPaise"), R.string.rc_contracts to ("contracts" to "amountPaise")).forEach { (label, at) ->
                    val x = k.before[at.first]?.paise?.get(at.second); val y = k.after[at.first]?.paise?.get(at.second)
                    if (x != null) BlKeyValue(stringResource(label), if (x == y) Money(x).inr() else "${Money(x).inr()} → ${y?.let { Money(it).inr() } ?: "—"}", valueColor = if (x == y) c.onSurface else c.error)
                }
            }
            totals.forEach { t -> BlCard(Modifier.fillMaxWidth()) {
                BlText(t.name, BlTheme.type.titleSm)
                BlKeyValue(stringResource(R.string.rc_cost), t.cost.inr()); BlKeyValue(stringResource(R.string.rc_paid), t.paid.inr()); BlKeyValue(stringResource(R.string.rc_dues), t.dues.inr())
                BlKeyValue(stringResource(R.string.rc_overpaid), t.overpaid.inr()); BlKeyValue(stringResource(R.string.rc_net), t.net.inr())
            } }
        })
        BlInfoNote(stringResource(R.string.rc_note))
        BlButton(stringResource(R.string.rc_done), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
    }
}

@Composable
private fun CountRow(label: String, tables: List<String>, k: RestoreCheck) {
    val before = tables.sumOf { k.before[it]?.rows ?: 0 }
    if (tables.any { it in k.before }) CountRow(label, before, tables.filter { it in k.before }.sumOf { k.after[it]?.rows ?: 0 }, tables.none { it in k.different })
}

@Composable
private fun CountRow(label: String, before: Long, after: Long, amountsSame: Boolean) {
    val same = before == after && amountsSame; val words = stringResource(if (same) R.string.rc_ok else R.string.rc_not_ok)
    Row(Modifier.fillMaxWidth().heightIn(min = 28.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlText(label, BlTheme.type.bodySm, Modifier.weight(1f)); BlText("${IndianFormat.groupDigits("${before}")} / ${IndianFormat.groupDigits("${after}")}", BlTheme.type.monoSm)
        BlBadge(words, tone = if (same) BadgeTone.SUCCESS else BadgeTone.ERROR)
    }
}
