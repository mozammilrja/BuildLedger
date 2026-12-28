package com.buildledger.feature.expenses

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlFieldLabel
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.OwnerType
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.navigation.S091ExpensesList
import com.buildledger.core.navigation.S092AddExpense
import com.buildledger.core.navigation.S093EditExpense
import com.buildledger.core.navigation.S094ExpenseDetail
import com.buildledger.core.navigation.S095ExpenseCategoriesBreakdown
import com.buildledger.core.navigation.S103ExpenseFilterSheet
import com.buildledger.core.navigation.S105ExpenseEmptyState
import com.buildledger.core.ui.BlSheetFrame
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

private fun ExpenseEntity.subtitle(s: ExpensesSnapshot): String =
    listOfNotNull(IndianFormat.date(epochDay), category.label, s.account(workAccountId)?.let { "Account ${it.code}" }).joinToString(" • ")

// ------------------------------------------------------------------ 091

/** 091 — Site expenses: standalone total from the engine, each expense; filters from 103 via saved state. Purchase-linked expenses are informational. */
@Composable
fun ExpensesListScreen(nav: NavController, entry: NavBackStackEntry, vm: ExpensesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val encoded by entry.savedStateHandle.getStateFlow(ExpenseFilter.KEY, "").collectAsStateWithLifecycle()
    val filter = remember(encoded) { ExpenseFilter.decode(encoded) }
    val c = BlTheme.colors
    val shown = s.expenses.filter(filter::matches)
    val total = s.finance.expenseAccount
    BlListScreen(
        title = "Site expenses", loading = !s.loaded, subtitle = s.project?.name, onBack = { nav.popBackStack() },
        actions = {
            BlIconButton("tune", "Filter expenses") { nav.navigate(S103ExpenseFilterSheet) }
            BlIconButton("add", "Add expense", primary = true) { nav.navigate(S092AddExpense) }
        },
        header = if (s.expenses.isEmpty()) null else ({
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S095ExpenseCategoriesBreakdown) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                            BlOverline("Total site expenses")
                            BlText((total?.totalCost ?: Money.ZERO).inr(), BlTheme.type.displayLgMobile, maxLines = 1)
                            if (total != null && total.outstanding.isPositive) BlText("${total.outstanding.inr()} still unpaid", BlTheme.type.bodySm, color = c.warning)
                        }
                        BlIcon("pie_chart", size = 22.dp)
                    }
                }
                if (filter.isActive) Row(verticalAlignment = Alignment.CenterVertically) {
                    BlBadge(listOfNotNull(filter.category?.label, if (filter.accountId != 0L) "Account" else null, if (filter.fromEpochDay != null || filter.toEpochDay != null) "Dates" else null)
                        .joinToString(" · ") + " · ${shown.size} shown", icon = "filter_list")
                    BlText("Clear", BlTheme.type.labelMd, Modifier.padding(start = BlSpace.md).blClickable { entry.savedStateHandle[ExpenseFilter.KEY] = "" }, color = c.onSurfaceSecondary)
                }
            }
        }),
    ) {
        if (s.loaded && shown.isEmpty()) item {
            ExpenseEmptyContent(filter.isActive, onAdd = { nav.navigate(S092AddExpense) }, onClear = { entry.savedStateHandle[ExpenseFilter.KEY] = "" })
        }
        items(shown, key = { it.id }) { e ->
            val linked = e.linkedPurchaseId != null
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), onClick = { nav.navigate(S094ExpenseDetail(e.id)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(e.title, BlTheme.type.titleSm, maxLines = 1, color = if (linked) c.onSurfaceSecondary else c.onSurface)
                        BlText(e.subtitle(s), BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
                        if (linked) BlText("Linked to a purchase · not added again", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                        else if (e.paidPaise < e.amountPaise) BlText("${Money(e.amountPaise - e.paidPaise).inr()} unpaid", BlTheme.type.bodySm, color = c.warning)
                    }
                    BlText(Money(e.amountPaise).inr(), BlTheme.type.monoSm, color = if (linked) c.onSurfaceMuted else c.onSurface)
                }
            }
        }
        if (shown.any { it.linkedPurchaseId != null }) item { BlInfoNote("Expenses linked to a purchase bill are shown for reference only; the bill already counts as cost.", icon = "info") }
    }
}

/** 105 layout: shared by the 105 screen and 091 when nothing matches. */
@Composable
fun ExpenseEmptyContent(filtered: Boolean, onAdd: () -> Unit, onClear: (() -> Unit)?) {
    BlEmptyState("receipt", if (filtered) "No expenses found" else "No site expenses yet",
        if (filtered) "No site expenses match the selected category or date filter." else "Record transport, rentals, permits, tea and other site costs. They are kept on this device.",
        primaryAction = "Add Expense", onPrimary = onAdd, secondaryAction = if (filtered && onClear != null) "Clear filters" else null, onSecondary = onClear)
}

/** 105 — Expense empty state: shown when 103's filter matches nothing (or the project has no expenses). Back → 091, Add → 092. */
@Composable
fun ExpenseEmptyScreen(nav: NavController, vm: ExpensesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val list = remember(nav.currentBackStackEntry) { runCatching { nav.getBackStackEntry<S091ExpensesList>() }.getOrNull() }
    val filtered = !list?.savedStateHandle?.get<String>(ExpenseFilter.KEY).isNullOrBlank() && s.expenses.isNotEmpty()
    BlScreen("Site expenses", onBack = { nav.popBackStack() }, scrollable = false) {
        Spacer(Modifier.weight(1f))
        ExpenseEmptyContent(filtered, onAdd = { nav.navigate(S092AddExpense) { popUpTo<S105ExpenseEmptyState> { inclusive = true } } },
            onClear = { list?.savedStateHandle?.set(ExpenseFilter.KEY, ""); nav.popBackStack() })
        Spacer(Modifier.weight(1.4f))
    }
}

// ------------------------------------------------------------------ 103

/** 103 — Expense filter sheet (dialog destination): category, work account and dates → 091's saved state; no match → 105. */
@Composable
fun ExpenseFilterSheet(nav: NavController, vm: ExpensesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val list = remember(nav.currentBackStackEntry) { runCatching { nav.getBackStackEntry<S091ExpensesList>() }.getOrNull() }
    var f by rememberSaveable(stateSaver = Saver({ it.encode() }, ExpenseFilter::decode)) { mutableStateOf(ExpenseFilter.decode(list?.savedStateHandle?.get<String>(ExpenseFilter.KEY))) }
    val c = BlTheme.colors
    val accounts: List<Pair<Long, String>> = listOf(0L to "All accounts", -1L to "General site overhead") + s.finance.workAccounts.map { it.first.id to it.first.label() }
    fun apply() {
        val value = f.encode()
        val none = s.expenses.isNotEmpty() && s.expenses.none(f::matches)
        if (list != null) { list.savedStateHandle[ExpenseFilter.KEY] = value; nav.popBackStack() }
        else { nav.popBackStack(); nav.navigate(S091ExpensesList); nav.currentBackStackEntry?.savedStateHandle?.set(ExpenseFilter.KEY, value) }
        if (none) nav.navigate(S105ExpenseEmptyState)
    }
    BlSheetFrame(onDismiss = { nav.popBackStack() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BlText("Filter expenses", BlTheme.type.headlineSm, Modifier.weight(1f).padding(end = BlSpace.sm))
            BlText("Reset", BlTheme.type.labelMd, Modifier.blClickable(enabled = f != ExpenseFilter()) { f = ExpenseFilter() }.padding(BlSpace.xs), color = if (f != ExpenseFilter()) c.onSurfaceSecondary else c.onSurfaceMuted.copy(alpha = 0.5f))
        }
        BlOverline("Category")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlChip("All", f.category == null) { f = f.copy(category = null) }
            ExpenseCategory.entries.forEach { cat -> BlChip(cat.label, f.category == cat) { f = f.copy(category = if (f.category == cat) null else cat) } }
        }
        BlOverline("Work account")
        BlDropdown(accounts, accounts.firstOrNull { it.first == f.accountId } ?: accounts.first(), { it.second }, { f = f.copy(accountId = it.first) }, sheetTitle = "Work account")
        BlOverline("Date range")
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDateField(f.fromEpochDay?.let(LocalDate::ofEpochDay), { d -> f = f.copy(fromEpochDay = d.toEpochDay()) }, Modifier.weight(1f), placeholder = "From", maxDate = vm.today)
            BlDateField(f.toEpochDay?.let(LocalDate::ofEpochDay), { d -> f = f.copy(toEpochDay = d.toEpochDay()) }, Modifier.weight(1f), placeholder = "To", maxDate = vm.today)
        }
        val bad = f.fromEpochDay != null && f.toEpochDay != null && f.toEpochDay!! < f.fromEpochDay!!
        if (bad) BlText("The end date is before the start date.", BlTheme.type.bodySm, color = c.error)
        BlButton("Apply Filters", Modifier.fillMaxWidth(), enabled = !bad) { apply() }
    }
}

// ------------------------------------------------------------------ 092 / 093

data class ExpenseFormState(
    val title: String = "",
    val category: ExpenseCategory? = null,
    val amount: String = "",
    val fullyPaid: Boolean = true,
    val paid: String = "",
    val mode: PaymentMode = PaymentMode.CASH,
    val account: WorkAccountEntity? = null,
    val purchase: PurchaseEntity? = null,
    val date: LocalDate = LocalDate.now(),
    val vendor: String = "",
    val bill: String = "",
    val notes: String = "",
    val errors: Map<String, String> = emptyMap(),
    val duplicate: Boolean = false,
    val saving: Boolean = false,
    val original: ExpenseEntity? = null,
)

@HiltViewModel
class ExpenseFormViewModel @Inject constructor(
    handle: SavedStateHandle,
    data: ExpensesData,
    private val ledger: LedgerRepository,
    time: TimeSource,
) : ViewModel() {
    /** One per form: a second tap or a retry can't record the money twice. */
    private val kept = KeptForm(handle); private val operationId = kept.operationId
    val expenseId = runCatching { handle.toRoute<S093EditExpense>().expenseId }.getOrDefault(0L)
    val today: LocalDate = time.today()
    val snapshot = data.snapshot().stateIn(viewModelScope, SharingStarted.Eagerly, ExpensesSnapshot(today = today))
    private val _s = MutableStateFlow(ExpenseFormState(date = today))
    val state = _s.asStateFlow()
    /** The expense this form had just recorded when Android closed the app. */
    val recorded = MutableStateFlow<Long?>(null)

    init {
        viewModelScope.launch {
            kept.recorded(ledger::recorded)?.let { recorded.value = it; return@launch }
            val e = kept.entries; if (expenseId > 0 || e != null) load()
            if (e != null) snapshot.value.let { s -> _s.update { it.copy(title = e.text("title", it.title), category = e["category"]?.let { n -> ExpenseCategory.entries.firstOrNull { c -> c.name == n } }, amount = e.text("amount", it.amount), fullyPaid = e.yes("fullyPaid", it.fullyPaid), paid = e.text("paid", it.paid), mode = e.choice("mode", it.mode),
                account = s.account(e.id("account")), purchase = s.purchase(e.id("purchase")), date = e.date("date") ?: it.date, vendor = e.text("vendor", it.vendor), bill = e.text("bill", it.bill), notes = e.text("notes", it.notes)) } }
            kept.keep(viewModelScope, _s) { mapOf("title" to it.title, "category" to it.category?.name, "amount" to it.amount, "fullyPaid" to it.fullyPaid, "paid" to it.paid, "mode" to it.mode.name, "account" to it.account?.id, "purchase" to it.purchase?.id, "date" to it.date, "vendor" to it.vendor, "bill" to it.bill, "notes" to it.notes) }
        }
    }

    private suspend fun load() {
            val s = snapshot.first { it.loaded }
            val e = s.expense(expenseId) ?: return
            _s.value = ExpenseFormState(e.title, e.category, IndianFormat.rupees(Money(e.amountPaise), symbol = false), e.paidPaise == e.amountPaise,
                IndianFormat.rupees(Money(e.paidPaise), symbol = false), e.mode, s.account(e.workAccountId), s.purchase(e.linkedPurchaseId),
                LocalDate.ofEpochDay(e.epochDay), e.vendor, e.billNumber, e.notes, original = e)
    }

    fun edit(f: (ExpenseFormState) -> ExpenseFormState) = _s.update(f)

    private var asked = false
    /** Opened from a kind of work (298): the work is filled in once. What was chosen since stays. */
    fun forWork(accountId: Long) { if (asked || expenseId > 0 || kept.entries != null) return; asked = true; viewModelScope.launch { val a = snapshot.first { it.loaded }.account(accountId); _s.update { if (it.account == null) it.copy(account = a) else it } } }

    fun save(force: Boolean, onSaved: (Long) -> Unit) = viewModelScope.launch {
        val f = _s.value
        val amount = Money.parse(f.amount)
        val paid = if (f.fullyPaid) amount else if (f.paid.isBlank()) Money.ZERO else Money.parse(f.paid)
        val errors = buildMap {
            if (f.title.isBlank()) put("title", "Describe the expense")
            if (f.category == null) put("category", "Choose a category")
            if (amount == null || !amount.isPositive) put("amount", "Enter an amount greater than ₹0")
            if (paid == null || paid.isNegative || (amount != null && paid > amount)) put("paid", "Paid must be between ₹0 and the expense amount")
        }
        if (errors.isNotEmpty()) { _s.update { it.copy(errors = errors) }; return@launch }
        val s = snapshot.value
        val e = (f.original ?: ExpenseEntity(projectId = s.projectId, category = f.category!!, title = "", amountPaise = 0, paidPaise = 0, epochDay = 0, createdAt = 0, updatedAt = 0)).copy(
            projectId = f.original?.projectId ?: s.projectId, workAccountId = f.account?.id, category = f.category!!, title = f.title.trim(), vendor = f.vendor.trim(),
            amountPaise = amount!!.paise, paidPaise = paid!!.paise, mode = f.mode, epochDay = f.date.toEpochDay(), linkedPurchaseId = f.purchase?.id,
            billNumber = f.bill.trim(), notes = f.notes.trim(),
        )
        if (e.projectId <= 0) { _s.update { it.copy(errors = mapOf("title" to "Create a project first")) }; return@launch }
        if (!force && ledger.isDuplicateExpense(e)) { _s.update { it.copy(duplicate = true) }; return@launch }
        _s.update { it.copy(saving = true, duplicate = false) }
        when (val r = ledger.saveExpense(e, operationId)) {
            is Outcome.Success -> onSaved(r.value)
            is Outcome.Invalid -> _s.update { it.copy(errors = r.errors, saving = false) }
            is Outcome.Failure -> _s.update { it.copy(errors = mapOf("title" to r.message), saving = false) }
        }
    }
}

/** 092 — Add expense / 093 — Edit expense (delete with confirmation). Amount, paid part, method, optional work account and purchase link. */
@Composable
fun ExpenseFormScreen(nav: NavController, editing: Boolean, vm: ExpenseFormViewModel = hiltViewModel(), actions: ExpensesViewModel = hiltViewModel()) {
    val f by vm.state.collectAsStateWithLifecycle()
    val s by vm.snapshot.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val c = BlTheme.colors
    val back: () -> Unit = { nav.popBackStack() }
    val onSaved: (Long) -> Unit = { id ->
        if (editing) nav.popBackStack()
        else nav.navigate(S094ExpenseDetail(id)) { popUpTo<S092AddExpense> { inclusive = true } }
    }
    val recorded by vm.recorded.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(recorded) { recorded?.let(onSaved) }
    val work = remember { nav.previousBackStackEntry?.savedStateHandle?.get<Long>(com.buildledger.core.navigation.FOR_WORK) }; androidx.compose.runtime.LaunchedEffect(work) { work?.let(vm::forWork) }
    val accounts: List<WorkAccountEntity?> = listOf<WorkAccountEntity?>(null) + (s.finance.activeWorkAccounts.map { it.first } + listOfNotNull(f.account)).distinctBy { it.id }
    val purchases: List<PurchaseEntity?> = listOf<PurchaseEntity?>(null) + s.finance.ledger.purchases.filter { it.status != PurchaseStatus.CANCELLED && !it.isPurchaseOrder }
    BlScreen(
        title = if (editing) "Edit expense" else "Add expense", onBack = back,
        actions = { if (editing && f.original != null) BlIconButton("delete", "Delete expense") { confirmDelete = true } },
        bottomBar = {
            if (editing) {
                BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, onClick = back)
                BlButton(if (f.saving) "Saving…" else "Update", Modifier.weight(1f), enabled = !f.saving) { vm.save(false, onSaved) }
            } else BlButton(if (f.saving) "Saving…" else "Save Expense", Modifier.fillMaxWidth(), enabled = !f.saving) { vm.save(false, onSaved) }
        },
    ) {
        BlTextField(f.title, { v -> vm.edit { it.copy(title = v, errors = it.errors - "title") } }, label = "Expense title", required = !editing,
            placeholder = "e.g. Tractor sand delivery", error = f.errors["title"])
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDropdown(ExpenseCategory.entries, f.category, { it.label }, { v -> vm.edit { it.copy(category = v, errors = it.errors - "category") } }, Modifier.weight(1f),
                fieldLabel = "Category", required = !editing, error = f.errors["category"], placeholder = "Choose")
            BlTextField(f.amount, { v -> vm.edit { it.copy(amount = v, errors = it.errors - "amount") } }, Modifier.weight(1f), label = "Amount (₹)", required = !editing,
                placeholder = "0", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = f.errors["amount"])
        }
        BlDropdown(accounts, f.account, { it?.label() ?: "General site overhead" }, { v -> vm.edit { it.copy(account = v) } }, fieldLabel = "Linked work account",
            placeholder = "General site overhead")
        BlDateField(f.date, { d -> vm.edit { it.copy(date = d) } }, label = "Date", maxDate = vm.today)
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlFieldLabel("Payment method")
            BlSegmented(listOf(PaymentMode.CASH to "Cash", PaymentMode.UPI to "UPI", PaymentMode.BANK_TRANSFER to "Bank", PaymentMode.CHEQUE to "Cheque"), f.mode, { v -> vm.edit { it.copy(mode = v) } })
        }
        BlSwitchRow("Paid in full", f.fullyPaid, { v -> vm.edit { it.copy(fullyPaid = v, errors = it.errors - "paid") } }, subtitle = "Turn off if part of this bill is still unpaid")
        if (!f.fullyPaid) BlTextField(f.paid, { v -> vm.edit { it.copy(paid = v, errors = it.errors - "paid") } }, label = "Paid so far (₹)", placeholder = "0",
            style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = f.errors["paid"])
        BlTextField(f.vendor, { v -> vm.edit { it.copy(vendor = v) } }, label = "Paid to / vendor", placeholder = "e.g. Tractor owner")
        BlTextField(f.bill, { v -> vm.edit { it.copy(bill = v) } }, label = "Bill / voucher number", placeholder = "Optional")
        if (purchases.size > 1) BlDropdown(purchases, f.purchase, { it?.let(s::purchaseLabel) ?: "Not linked" }, { v -> vm.edit { it.copy(purchase = v) } },
            fieldLabel = "Linked purchase bill", placeholder = "Not linked")
        if (f.purchase != null) BlInfoNote("Linked to a purchase bill: shown for reference only. The bill already counts as cost, so this expense is not added again.", icon = "info")
        BlTextField(f.notes, { v -> vm.edit { it.copy(notes = v) } }, label = "Notes", singleLine = false)
        if (f.account != null) BlText("Site expenses are their own account; linking a work account is for reference and doesn't change that account's balance.",
            BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
    if (f.duplicate) BlConfirmDialog("Possible duplicate expense", "An expense \"${f.title.trim()}\" of ${f.amount} on ${IndianFormat.date(f.date)} already exists. Save anyway?",
        "Save anyway", onConfirm = { vm.save(true, onSaved) }, onDismiss = { vm.edit { it.copy(duplicate = false) } }, icon = "warning", destructive = false)
    if (confirmDelete) f.original?.let { e ->
        BlConfirmDialog("Delete expense?", "${e.title} (${Money(e.amountPaise).inr()}) will be removed from site expenses. This is recorded in the activity history.", "Delete",
            onConfirm = { confirmDelete = false; actions.deleteExpense(e) { if (!nav.popBackStack<S091ExpensesList>(inclusive = false)) { nav.popBackStack(); nav.popBackStack() } } },
            onDismiss = { confirmDelete = false })
    }
}

// ------------------------------------------------------------------ 094

/** 094 — Expense detail: amount, category, bill number, date, account, mode, paid/unpaid, purchase link, attachments; edit → 093. */
@Composable
fun ExpenseDetailScreen(nav: NavController, expenseId: Long, vm: ExpensesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val e = s.expense(expenseId)
    val c = BlTheme.colors
    val snack = remember { SnackbarHostState() }
    BlMessages(vm.messages, snack)
    BlScreen("Expense detail", loading = !s.loaded, onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { if (e != null) BlIconButton("edit", "Edit expense") { nav.navigate(S093EditExpense(e.id)) } }) {
        if (e == null) {
            if (s.loaded) BlEmptyState("search_off", "Expense not found", "It may have been deleted or belong to another project.")
            return@BlScreen
        }
        HeroCard(listOfNotNull(e.category.label, e.billNumber.takeIf { it.isNotBlank() }?.let { "Voucher #$it" }).joinToString(" • "), Money(e.amountPaise).inr(), e.title)
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlKeyValue("Date", IndianFormat.date(e.epochDay))
            BlKeyValue("Work Account", s.account(e.workAccountId)?.label() ?: "General site overhead", mono = false)
            BlKeyValue("Payment Mode", e.mode.label, mono = false)
            if (e.vendor.isNotBlank()) BlKeyValue("Paid to", e.vendor, mono = false)
            BlKeyValue("Paid", Money(e.paidPaise).inr(), valueColor = c.success)
            if (e.paidPaise < e.amountPaise) BlKeyValue("Unpaid", Money(e.amountPaise - e.paidPaise).inr(), valueColor = c.warning)
            if (e.notes.isNotBlank()) BlKeyValue("Notes", e.notes, mono = false)
            BlKeyValue("Recorded", IndianFormat.dateTime(e.createdAt))
        }
        s.purchase(e.linkedPurchaseId)?.let { p ->
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlText("Linked purchase", BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm)); BlBadge("Informational", tone = BadgeTone.NEUTRAL)
                }
                BlText(s.purchaseLabel(p), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                BlText("This expense is not added to cost: the purchase bill already counts.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
        }
        AttachmentsSection(OwnerType.EXPENSE, e.id, e.projectId, nav, snack, e.title)
    }
}

// ------------------------------------------------------------------ 095

/** 095 — Expense categories breakdown: standalone expenses per category with share bars; tap a category to filter 091. */
@Composable
fun ExpenseBreakdownScreen(nav: NavController, vm: ExpensesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val shares = remember(s.expenses) { categoryBreakdown(s.expenses) }
    val palette = listOf(c.primary, c.onSurface, c.warning, c.onSurfaceSecondary, c.onSurfaceMuted)
    BlScreen("Expense breakdown", loading = !s.loaded, onBack = { nav.popBackStack() }) {
        if (s.loaded && shares.isEmpty()) {
            BlEmptyState("pie_chart", "Nothing to break down", "Add site expenses to see where the money goes.", primaryAction = "Add Expense", onPrimary = { nav.navigate(S092AddExpense) })
            return@BlScreen
        }
        shares.forEachIndexed { i, sh ->
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm, onClick = {
                val value = ExpenseFilter(category = sh.category).encode()
                val list = runCatching { nav.getBackStackEntry<S091ExpensesList>() }.getOrNull()
                if (list != null) { list.savedStateHandle[ExpenseFilter.KEY] = value; nav.popBackStack<S091ExpensesList>(inclusive = false) }
                else { nav.navigate(S091ExpensesList); nav.currentBackStackEntry?.savedStateHandle?.set(ExpenseFilter.KEY, value) }
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText("${sh.category.label} (${sh.percent}%)", BlTheme.type.titleSm)
                        BlText("${sh.count} expense${if (sh.count == 1) "" else "s"}", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    }
                    BlText(sh.amount.inr(), BlTheme.type.monoSm)
                }
                BlProgressBar(sh.percent / 100f, color = palette[i % palette.size], height = 6.dp)
            }
        }
        BlInfoNote("Shares of standalone site expenses. Expenses linked to a purchase bill are left out because the bill already counts.", icon = "info")
    }
}
