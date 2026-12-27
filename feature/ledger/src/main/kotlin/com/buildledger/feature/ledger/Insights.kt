package com.buildledger.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.entity.AdjustmentEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBarChart
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDonut
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlLegend
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.ChartBar
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.finance.BudgetLine
import com.buildledger.core.model.AdjustmentKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S082AccountLedgerDetail
import com.buildledger.core.reporting.ReportRepository
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.format.DateTimeFormatter
import javax.inject.Inject

private val MONTH_LONG: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", com.buildledger.core.model.AppLocale.NAMES)
private val MONTH_SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", com.buildledger.core.model.AppLocale.NAMES)

/** Whole-number percentage of [part] in [total] (display only; integer arithmetic on paise). */
fun percentOf(part: Money, total: Money): Int = if (total.paise <= 0) 0 else ((part.paise.coerceAtLeast(0) * 100 + total.paise / 2) / total.paise).toInt()

/** One-decimal percentage ("80.5%") of [part] in [total], exact decimal arithmetic. */
fun percent1(part: Money, total: Money): String =
    if (total.paise <= 0) "0%" else BigDecimal.valueOf(part.paise * 100).divide(BigDecimal.valueOf(total.paise), 1, RoundingMode.HALF_UP).toPlainString() + "%"

fun PaymentMode.longLabel(): String = when (this) {
    PaymentMode.UPI -> "UPI Transfers"; PaymentMode.BANK_TRANSFER -> "Bank Transfer (NEFT/IMPS)"; PaymentMode.CASH -> "Cash on Site"
    PaymentMode.CHEQUE -> "Cheque"; PaymentMode.OTHER -> "Other"
}

// ------------------------------------------------------------------ 080

/** 080 — Payment method breakdown: money paid out per method (engine-effective payments and paid site expenses), donut + bars. */
@Composable
fun PaymentMethodsScreen(nav: NavController, vm: LedgerViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val shares = remember(s.payments, s.finance.ledger.expenses) { methodBreakdown(s.payments, s.finance.ledger.expenses) }
    val total = s.finance.summary.totalPaid
    val palette = listOf(c.primary, c.onSurface, c.warning, c.onSurfaceSecondary, c.onSurfaceMuted)
    BlScreen("Payment methods", loading = !s.loaded, onBack = { nav.popBackStack() }) {
        HeroCard("Total disbursed", total.inr())
        if (s.loaded && shares.isEmpty()) {
            BlEmptyState("pie_chart", "No payments yet", "Once payments are recorded you'll see how much went by UPI, bank, cash or cheque.")
            return@BlScreen
        }
        if (shares.size > 1) BlCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.lg)) {
                BlDonut(shares.map { it.amount.paise.coerceAtLeast(0).toFloat() }, centerLabel = "Methods", centerValue = shares.size.toString())
                Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                    shares.forEachIndexed { i, m -> BlLegend(palette[i % palette.size], "${m.mode.label} ${percentOf(m.amount, total)}%") }
                }
            }
        }
        shares.forEachIndexed { i, m ->
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(m.mode.longLabel(), BlTheme.type.titleSm)
                        BlText("${m.count} entr${if (m.count == 1) "y" else "ies"} · ${percentOf(m.amount, total)}%", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    }
                    BlText(m.amount.inr(), BlTheme.type.monoSm)
                }
                BlProgressBar(if (total.isPositive) percentOf(m.amount, total) / 100f else 0f, color = palette[i % palette.size], height = 6.dp)
            }
        }
        BlInfoNote("Counts payments and advances minus refunds; deleted and reversed payments are excluded. Paid site expenses are included under their method.", icon = "info")
    }
}

// ------------------------------------------------------------------ 081

/** 081 — Cash flow timeline: effective payments by month (bar chart and month cards); tap a month to list its payments. */
@Composable
fun CashFlowScreen(nav: NavController, vm: LedgerViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val months = remember(s.payments, s.finance.ledger.accounts) { cashFlow(s.payments) { p -> s.account(p.workAccountId)?.name ?: s.supplier(p.supplierId)?.name ?: "Other" } }
    var expanded by rememberSaveable { mutableStateOf("") }
    BlListScreen("Cash flow timeline", loading = !s.loaded, onBack = { nav.popBackStack() }) {
        if (s.loaded && months.isEmpty()) item { BlEmptyState("bar_chart", "No payments yet", "Money paid out appears here month by month.") }
        if (months.size > 1) item {
            BlCard(Modifier.fillMaxWidth()) {
                BlOverline("Last ${minOf(6, months.size)} months")
                BlBarChart(months.take(6).reversed().mapIndexed { i, m ->
                    ChartBar(m.month.format(MONTH_SHORT), m.net.paise.coerceAtLeast(0), IndianFormat.rupeesCompact(m.net), highlight = i == minOf(6, months.size) - 1)
                }, description = "Money paid per month")
            }
        }
        items(months, key = { it.month.toString() }) { m ->
            val open = expanded == m.month.toString()
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), onClick = { expanded = if (open) "" else m.month.toString() }) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(m.month.format(MONTH_LONG), BlTheme.type.titleMd)
                        BlText("${m.count} payment${if (m.count == 1) "" else "s"} • ${m.topAccounts.joinToString(" & ")}", BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1)
                    }
                    BlText(m.net.inr(), BlTheme.type.monoSm)
                }
                if (open) m.payments.forEach { p ->
                    Row(Modifier.fillMaxWidth().padding(top = BlSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                            BlText("${s.accountShort(p)} — ${s.payee(p).ifBlank { s.accountLabel(p) }}", BlTheme.type.bodyMd, maxLines = 1)
                            BlText("${IndianFormat.date(p.epochDay)} • ${p.mode.label} • ${p.type.label}", BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
                        }
                        BlText((if (paidEffect(p).isNegative) "−" else "") + Money(p.amountPaise).inr(), BlTheme.type.monoSm)
                        BlIconButton("chevron_right", "Open payment") { nav.navigate(S075PaymentDetail(p.id)) }
                    }
                }
            }
        }
        if (months.isNotEmpty()) item { BlInfoNote("Payments and advances minus refunds, by payment date. Deleted and reversed payments are left out. Site expenses are listed under Site expenses.", icon = "info") }
    }
}

// ------------------------------------------------------------------ 087

data class BudgetState(val snapshot: LedgerSnapshot = LedgerSnapshot(), val lines: List<BudgetLine> = emptyList())

@HiltViewModel
class BudgetViewModel @Inject constructor(data: LedgerData, projects: ProjectRepository, reports: ReportRepository) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val state = data.snapshot().flatMapLatest { s ->
        if (s.projectId <= 0) flowOf(BudgetState(s))
        else combine(flowOf(s), projects.observeBudgets(s.projectId)) { snap, _ -> BudgetState(snap, reports.budgetLines(snap.finance, snap.projectId)) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudgetState())
}

/** 087 — Budget vs actual: project budget used (engine total cost) and category budgets against work-account cost; set budgets per category. */
@Composable
fun BudgetVsActualScreen(nav: NavController, vm: BudgetViewModel = hiltViewModel(), actions: LedgerViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val s = st.snapshot
    val c = BlTheme.colors
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { actions.messages.collect { snack.showSnackbar(it) } }
    val sum = s.finance.summary
    // The category whose budget is being set; 0 = still to be chosen.
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val editing = editingId?.let { id -> s.categories.firstOrNull { it.id == id }.let { cat -> if (s.categories.isEmpty()) null else cat to (st.lines.firstOrNull { it.categoryId == id }?.budget ?: Money.ZERO) } }
    BlScreen("Budget vs actual", loading = !s.loaded, onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { BlIconButton("add", "Set a category budget", primary = true) { editingId = 0 } }) {
        if (sum.budget.isPositive) {
            HeroCard("Budget utilized", percent1(sum.totalCost, sum.budget)) {
                BlProgressBar(sum.budgetUsedPercent / 100f, color = if (sum.totalCost > sum.budget) c.warning else c.primary)
                BlText("${sum.totalCost.inr()} spent of ${sum.budget.inr()} budget", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
            }
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
                val over = sum.budgetRemaining.isNegative
                BlKeyValue(if (over) "Over budget by" else "Remaining Headroom", sum.budgetRemaining.abs().inr(), emphasis = true, valueColor = if (over) c.error else c.success)
            }
        } else {
            HeroCard("Recorded cost", sum.totalCost.inr(), "No project budget is set. Add one when editing the project, or set category budgets below.")
        }
        BlSectionHeader("By category")
        if (st.lines.isEmpty()) BlText("No work accounts or category budgets yet.", BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
        st.lines.sortedByDescending { it.actual }.forEach { l ->
            val cat = s.categories.firstOrNull { it.id == l.categoryId }
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm, onClick = { editingId = l.categoryId }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(l.label, BlTheme.type.titleSm)
                        BlText(if (l.budget.isPositive) "${l.actual.inr()} of ${l.budget.inr()}" else "${l.actual.inr()} · no budget set", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                    }
                    if (l.isOverBudget) BlBadge("Over ${(-l.variance).inr()}", tone = BadgeTone.ERROR)
                    else if (l.budget.isPositive) BlText("${l.usedPercent}%", BlTheme.type.monoSm)
                }
                if (l.budget.isPositive) BlProgressBar(l.usedPercent / 100f, color = if (l.isOverBudget) c.error else c.primary, height = 6.dp)
            }
        }
        val suppliers = s.finance.supplierAccounts.sumOfMoney { it.second.totalCost }
        val expenses = s.finance.expenseAccount?.totalCost ?: Money.ZERO
        if (suppliers.isPositive || expenses.isPositive) BlInfoNote("Categories cover work accounts. Supplier bills (${suppliers.inr()}) and site expenses (${expenses.inr()}) count in the project total above.", icon = "info")
    }
    editing?.let { (cat, current) ->
        var chosen by rememberSaveable(cat?.id) { mutableStateOf(cat?.id) }; val category = s.categories.firstOrNull { it.id == chosen }
        var amount by rememberSaveable(cat?.id) { mutableStateOf(if (current.isPositive) IndianFormat.rupees(current, symbol = false) else "") }
        var error by remember { mutableStateOf<String?>(null) }
        BlBottomSheet(if (cat != null) "Budget — ${cat.name}" else "Set category budget", { editingId = null }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                if (cat == null) BlDropdown(s.categories, category, { it.name }, { chosen = it.id; error = null }, fieldLabel = "Category", required = true, placeholder = "Choose category")
                BlTextField(amount, { amount = it; error = null }, label = "Budget (₹)", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = error, placeholder = "0")
                BlButton("Save budget", Modifier.fillMaxWidth()) {
                    val m = if (amount.isBlank()) Money.ZERO else Money.parse(amount)
                    when {
                        category == null -> error = "Choose a category"
                        m == null || m.isNegative -> error = "Enter a valid amount"
                        else -> actions.setBudget(category.id, m) { editingId = null }
                    }
                }
                if (cat != null && current.isPositive) BlButton("Clear budget", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { actions.setBudget(cat.id, Money.ZERO) { editingId = null } }
            }
        }
    }
}

