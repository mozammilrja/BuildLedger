package com.buildledger.feature.work

import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.CoroutineDispatcher
import com.buildledger.core.data.repo.materialByWork
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.common.DefaultDispatcher
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlChipRow
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.BlWindow
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.AccountInputs
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.navigation.NEW_CATEGORY
import com.buildledger.core.navigation.S012CreateProject
import com.buildledger.core.navigation.S027WorkCategoryGrid
import com.buildledger.core.navigation.S028CustomWorkCategory
import com.buildledger.core.navigation.S029CreateWorkAccount
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S297WorkByCategory
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

// ---------------------------------------------------------------- 026 All construction work

data class WorkRow(val account: WorkAccountEntity, val summary: AccountSummary?, val inputs: AccountInputs?, val category: WorkCategoryEntity?, /** What was bought or used for it. */ val material: Money? = null)
data class WorkListState(val project: ProjectEntity?, val rows: List<WorkRow>, val archived: List<WorkRow>)

@HiltViewModel
class WorkListViewModel @Inject constructor(private val projects: ProjectRepository, finance: FinanceRepository, materials: MaterialRepository, @DefaultDispatcher compute: CoroutineDispatcher) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<WorkListState?> = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(WorkListState(null, emptyList(), emptyList()))
        else combine(finance.observeFinance(p.id), projects.observeCategories(), materials.observeMaterials(p.id), materials.observeProjectMovements(p.id)) { f, cats, m, moves -> val bought = materialByWork(f, m, moves)
            // Archived accounts keep their summaries: they still count in project totals and may still have dues.
            fun row(pair: Pair<WorkAccountEntity, AccountSummary>) = WorkRow(pair.first, pair.second, finance.inputsFor(pair.first, f.ledger), cats.firstOrNull { it.id == pair.first.categoryId }, bought[pair.first.id])
            WorkListState(p, f.activeWorkAccounts.map(::row), f.archivedWorkAccounts.map(::row))
        }.flowOn(compute)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun restore(a: WorkAccountEntity) = viewModelScope.launch { projects.setAccountStatus(a.id, com.buildledger.core.model.WorkAccountStatus.ACTIVE) }
}

/** One-line description of how an account is priced, with live quantities ("2,809 sq ft @ ₹65/sq ft"). */
internal fun pricingLine(a: WorkAccountEntity, s: AccountSummary?, inputs: AccountInputs?): String {
    val unit = a.unit.ifBlank { a.pricing.unitHint }
    return when (a.pricing) {
        PricingMethod.AREA, PricingMethod.VOLUME, PricingMethod.QUANTITY ->
            "${IndianFormat.quantity(inputs?.measuredQuantity ?: java.math.BigDecimal.ZERO)} $unit @ ${Money(a.unitRatePaise).inr()}/$unit"
        PricingMethod.FIXED -> "Agreed ${(inputs?.contractAmount ?: Money(a.contractAmountPaise)).inr()}"
        PricingMethod.MILESTONE -> if (inputs?.milestones?.isNotEmpty() == true) "${inputs.milestones.size} milestones" else "Milestones ${Money(a.contractAmountPaise).inr()}"
        PricingMethod.DAILY_WAGE, PricingMethod.HOURLY -> {
            val days = s?.wages?.totalDays ?: java.math.BigDecimal.ZERO
            val rates = inputs?.attendance?.filterNot { it.includedInContract }?.map { it.dailyRate }?.distinct().orEmpty()
            "${IndianFormat.quantity(days)} days" + (rates.singleOrNull()?.let { " @ ${it.inr()}/day" } ?: if (rates.isEmpty()) "" else " · mixed rates")
        }
    }
}

/** 026 — All construction work: every active work account with live cost, paid and dues. */
@Composable
fun AllConstructionWorkScreen(nav: NavController, vm: WorkListViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val s = st
    val groups = s?.rows?.map { groupShort(it.category?.groupName ?: "Other work") }?.distinct()?.sortedBy { g ->
        BuildLedgerDatabase.CATEGORY_GROUPS.map(::groupShort).indexOf(g).let { if (it < 0) 99 else it }
    }.orEmpty()
    val chips = listOf("All (${s?.rows?.size ?: 0})") + groups + if (s?.archived?.isNotEmpty() == true) listOf("Archived (${s.archived.size})") else emptyList()
    val sel = filter.coerceIn(0, chips.lastIndex)
    val showArchived = s?.archived?.isNotEmpty() == true && sel == chips.lastIndex
    val rows = when {
        s == null -> emptyList()
        showArchived -> s.archived
        sel == 0 -> s.rows
        else -> s.rows.filter { groupShort(it.category?.groupName ?: "Other work") == groups[sel - 1] }
    }
    BlListScreen(
        "Construction work", loading = s == null,
        subtitle = s?.project?.let { "${it.name} · ${s.rows.size} Account${if (s.rows.size == 1) "" else "s"}" },
        actions = {
            BlIconButton("grid_view", "Work categories") { nav.navigate(S027WorkCategoryGrid) }
            PillAction("New") { if (s?.project == null) nav.navigate(S012CreateProject) else nav.navigate(S029CreateWorkAccount()) }
        },
        header = if (s?.rows?.isNotEmpty() == true || s?.archived?.isNotEmpty() == true) ({ BlChipRow(chips, sel, { filter = it }) }) else null,
    ) {
        if (s != null && s.project == null) item {
            BlEmptyState("architecture", "No project yet", "Create a project first, then add a work account for each contractor, crew or job.",
                primaryAction = "Create Project", onPrimary = { nav.navigate(S012CreateProject) })
        } else if (s != null && s.rows.isEmpty() && !showArchived) item {
            BlEmptyState("construction", "No work accounts yet", "Add a work account for each contractor, crew or job — plastering, Mistri labour, electrical — to track its cost and payments.",
                primaryAction = "Add Work Account", onPrimary = { nav.navigate(S027WorkCategoryGrid) })
        }
        if (s?.project != null && sel == 0) item(key = "categories") { BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.xs), verticalSpacing = 0.dp) { BlNavRow(stringResource(R.string.cat_entry), icon = "pie_chart", subtitle = stringResource(R.string.cat_entry_hint)) { nav.navigate(S297WorkByCategory) } } }
        items(rows, key = { it.account.id }) { r ->
            if (showArchived) ArchivedWorkCard(r) { vm.restore(r.account) } else WorkCard(r) { nav.navigate(S031WorkOverview(r.account.id)) }
        }
    }
}

@Composable
private fun WorkCard(r: WorkRow, onClick: () -> Unit) {
    val c = BlTheme.colors
    val a = r.account
    val s = r.summary
    val pending = s?.status == BalanceStatus.OVERPAID_PENDING
    BlCard(Modifier.fillMaxWidth(), onClick = onClick, borderColor = if (pending) c.warning else c.border, padding = PaddingValues(BlSpace.lg)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                BlText("Account ${a.code} — ${a.name}", BlTheme.type.headlineSm, maxLines = 1)
                if (pending && s != null) BlText("Pending verification · +${s.overpayment.inr()}", BlTheme.type.bodySm, color = c.warning, maxLines = 1)
                else BlText(listOfNotNull(r.category?.let { if (it.groupName.startsWith("Electrical,")) it.name else groupShort(it.groupName) }, pricingLine(a, s, r.inputs)).joinToString(" · "), BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1)
            }
            Spacer(Modifier.width(BlSpace.sm))
            when {
                pending -> BlIcon("warning", size = 20.dp, tint = c.warning)
                a.status != com.buildledger.core.model.WorkAccountStatus.ACTIVE -> BlBadge(a.status.label)
                a.progressPercent > 0 -> BlBadge("Work: ${a.progressPercent}%")
                s == null -> Unit
                s.status == BalanceStatus.SETTLED && s.totalCost.isPositive -> BlBadge("Settled", tone = BadgeTone.SUCCESS)
                s.totalPaid.isPositive && s.outstanding.isPositive -> BlBadge("Partially paid")
                s.totalPaid.isZero && s.totalCost.isPositive -> BlBadge("Unpaid")
                s.status == BalanceStatus.OVERPAID_VERIFIED -> BlBadge("Verified credit", tone = BadgeTone.SUCCESS)
            }
        }
        if (s != null) {
            BlDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (pending) {
                    BlText("Cost ${s.totalCost.inr()}", BlTheme.type.monoSm, Modifier.weight(1f).padding(end = BlSpace.sm))
                    BlText("Recorded ${s.totalPaid.inr()}", BlTheme.type.monoSm)
                } else {
                    BlText("Paid ${s.totalPaid.inr()} / ${s.totalCost.inr()}", BlTheme.type.monoSm, Modifier.weight(1f).padding(end = BlSpace.sm), maxLines = 1)
                    when (s.status) {
                        BalanceStatus.DUE -> BlText("Due ${s.outstanding.inr()}", BlTheme.type.monoSm)
                        BalanceStatus.SETTLED -> BlText("Settled", BlTheme.type.monoSm, color = c.success)
                        else -> BlText("Credit ${s.overpayment.inr()}", BlTheme.type.monoSm, color = c.success)
                    }
                }
            }
            r.material?.let { BlText(stringResource(R.string.work_row_material, it.inr()), BlTheme.type.monoSm, color = c.onSurfaceSecondary) }
        }
    }
}

@Composable
private fun ArchivedWorkCard(r: WorkRow, onRestore: () -> Unit) {
    val c = BlTheme.colors
    BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BlText("Account ${r.account.code} — ${r.account.name}", BlTheme.type.headlineSm, maxLines = 1)
                BlText("Archived · ${r.account.archivedAt?.let { IndianFormat.dateTime(it).substringBefore(" ·") } ?: ""}", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
            BlButton("Restore", style = com.buildledger.core.designsystem.component.BlButtonStyle.SECONDARY, height = 40.dp, onClick = onRestore)
        }
    }
}

// ---------------------------------------------------------------- 027 Work category grid / 028 Custom category

@HiltViewModel
class CategoryViewModel @Inject constructor(private val projects: ProjectRepository) : ViewModel() {
    private val storing = Storing()
    val categories: StateFlow<List<WorkCategoryEntity>?> = projects.observeCategories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val errors = MutableStateFlow<Map<String, String>>(emptyMap())

    init { viewModelScope.launch { projects.ensureDefaultCategories() } }

    fun add(name: String, group: String, unit: UnitChoice, onSaved: (Long) -> Unit) = viewModelScope.launch { storing.once("add") {
        val icon = when (group) { "Civil & structural" -> "foundation"; "Finishing work" -> "format_paint"; "Electrical, plumbing & interior" -> "bolt"; else -> "handyman" }
        when (val r = projects.addCategory(name, icon, unit.pricing, unit.unit, group)) {
            is Outcome.Success -> onSaved(r.value)
            is Outcome.Invalid -> errors.value = r.errors
            is Outcome.Failure -> errors.value = mapOf("name" to r.message)
        }
    } }
}

/** Default pricing offered on 028 ("Default unit"). */
enum class UnitChoice(val label: String, val pricing: PricingMethod, val unit: String) {
    FIXED("Fixed contract", PricingMethod.FIXED, "lump sum"),
    SQFT("Per sq ft", PricingMethod.AREA, "sq ft"),
    DAILY("Daily wages", PricingMethod.DAILY_WAGE, "day"),
    PIECE("Per piece", PricingMethod.QUANTITY, "piece"),
}

/** 027 — Work category grid: pick a category to start a work account (029). */
@Composable
fun WorkCategoryGridScreen(nav: NavController, vm: CategoryViewModel = hiltViewModel()) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    BlScreen("Work categories", loading = cats == null, onBack = { nav.popBackStack() }, actions = { PillAction("+Custom", icon = null, primary = false) { nav.navigate(S028CustomWorkCategory) } }) {
        val list = cats ?: return@BlScreen
        val order = BuildLedgerDatabase.CATEGORY_GROUPS
        list.groupBy { it.groupName }.toList().sortedBy { (g, _) -> order.indexOf(g).let { if (it < 0) order.size else it } }.forEach { (group, items) ->
            Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlText(group, BlTheme.type.titleSm, color = c.onSurfaceSecondary)
                val across = BlWindow.columns(3, 88.dp)
                items.chunked(across).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                        row.forEach { cat -> CategoryCell(cat, Modifier.weight(1f)) { nav.navigate(S029CreateWorkAccount(cat.id)) } }
                        repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryCell(cat: WorkCategoryEntity, modifier: Modifier, onClick: () -> Unit) {
    val c = BlTheme.colors
    val shape = RoundedCornerShape(BlRadius.default)
    Box(modifier.heightIn(min = 40.dp).clip(shape).background(c.surface, shape).border(1.dp, if (cat.isCustom) c.onSurfaceSecondary else c.border, shape)
        .blClickable(onClick = onClick).padding(horizontal = BlSpace.xs, vertical = BlSpace.sm), contentAlignment = Alignment.Center) {
        BlText(cat.name, BlTheme.type.labelMd, maxLines = 2, textAlign = TextAlign.Center)
    }
}

/** 028 — Custom work category. */
@Composable
fun CustomWorkCategoryScreen(nav: NavController, vm: CategoryViewModel = hiltViewModel()) {
    val errors by vm.errors.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("Other work") }
    var unit by rememberSaveable { mutableStateOf(UnitChoice.FIXED) }
    LaunchedEffect(name) { if (errors.isNotEmpty()) vm.errors.value = emptyMap() }
    BlScreen("Custom work category", onBack = { nav.popBackStack() },
        bottomBar = { BlButton("Save Category", Modifier.fillMaxWidth()) { vm.add(name, group, unit) { id -> nav.previousBackStackEntry?.savedStateHandle?.set(NEW_CATEGORY, id); nav.popBackStack() } } }) {
        BlTextField(name, { name = it }, label = "Category name", required = true, placeholder = "e.g. Solar Water Heater Mounting", error = errors["name"])
        BlDropdown(BuildLedgerDatabase.CATEGORY_GROUPS, group, { it }, { group = it }, fieldLabel = "Parent group")
        BlDropdown(UnitChoice.entries, unit, { it.label }, { unit = it }, fieldLabel = "Default unit")
    }
}
