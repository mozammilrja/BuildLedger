package com.buildledger.feature.expenses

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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.database.entity.AdditionalWorkEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.navigation.S102AddVariationOrder
import com.buildledger.core.ui.inr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.buildledger.core.ui.rememberOpen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** 101 — Variation orders (extra work) on one account: approved ones add to the account's cost; pending ones don't. */
@Composable
fun VariationOrdersScreen(nav: NavController, accountId: Long, vm: ExpensesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    BlMessages(vm.messages, snack)
    var toDelete by remember { mutableStateOf<AdditionalWorkEntity?>(null) }
    val account = s.account(accountId)
    val extras = s.extras(accountId)
    val c = BlTheme.colors
    BlListScreen("Variation orders", loading = !s.loaded, subtitle = account?.label(), onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { BlIconButton("add", "Add variation order", primary = true) { nav.navigate(S102AddVariationOrder(accountId)) } }) {
        if (s.loaded && extras.isEmpty()) item {
            BlEmptyState("note_add", "No variation orders", "Record extra work agreed beyond the original scope. Approved orders add to this account's cost.",
                primaryAction = "Add extra work", onPrimary = { nav.navigate(S102AddVariationOrder(accountId)) })
        }
        items(extras, key = { it.id }) { e ->
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText("VO-${e.id.toString().padStart(2, '0')}: ${e.title}", BlTheme.type.titleMd)
                        BlText("${account?.label() ?: ""} • ${if (e.approved) "Approved" else "Pending"} ${IndianFormat.date(e.epochDay)}", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                        if (e.notes.isNotBlank()) BlText(e.notes, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        BlText("+${Money(e.amountPaise).inr()}", BlTheme.type.monoMd, color = if (e.approved) c.onSurface else c.onSurfaceSecondary)
                        BlBadge(if (e.approved) "Approved" else "Pending", tone = if (e.approved) BadgeTone.SUCCESS else BadgeTone.WARNING)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlButton(if (e.approved) "Mark pending" else "Approve", Modifier.weight(1f), style = com.buildledger.core.designsystem.component.BlButtonStyle.SECONDARY, height = androidx.compose.ui.unit.Dp(40f)) {
                        vm.setExtraApproved(e, !e.approved) {}
                    }
                    BlButton("Remove", Modifier.weight(1f), style = com.buildledger.core.designsystem.component.BlButtonStyle.OUTLINED, height = androidx.compose.ui.unit.Dp(40f)) { toDelete = e }
                }
            }
        }
        if (extras.isNotEmpty()) item {
            BlText("Approved: ${extras.filter { it.approved }.fold(Money.ZERO) { a, e -> a + Money(e.amountPaise) }.inr()} · Pending: ${extras.filterNot { it.approved }.fold(Money.ZERO) { a, e -> a + Money(e.amountPaise) }.inr()}",
                BlTheme.type.monoSm, color = c.onSurfaceSecondary)
        }
    }
    toDelete?.let { e ->
        BlConfirmDialog("Remove ${e.title}?", "The account's cost drops by ${Money(e.amountPaise).inr()} if it was approved. The removal is kept in the account history.", "Remove",
            onConfirm = { toDelete = null; vm.deleteExtra(e) {} }, onDismiss = { toDelete = null })
    }
}

@HiltViewModel
class VariationFormViewModel @Inject constructor(private val ledger: LedgerRepository) : ViewModel() {
    fun save(projectId: Long, e: AdditionalWorkEntity, onResult: (Outcome<Long>) -> Unit) = viewModelScope.launch { onResult(ledger.saveExtra(e, projectId)) }
}

/** 102 — Add extra work / variation order: account, description, amount, date, approval. Saved via `saveExtra`. */
@Composable
fun AddVariationOrderScreen(nav: NavController, accountId: Long, vm: ExpensesViewModel = hiltViewModel(), form: VariationFormViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var title by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var approved by rememberSaveable { mutableStateOf(true) }
    var date by rememberSaveable { mutableStateOf(vm.today) }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var saving by remember { mutableStateOf(false) }
    val accounts = s.finance.activeWorkAccounts.map { it.first }
    var account by rememberOpen(accounts) { it.id }
    LaunchedEffect(accounts) { if (account == null) account = accounts.firstOrNull { it.id == accountId } }
    BlScreen("Add extra work", onBack = { nav.popBackStack() }, bottomBar = {
        BlButton(if (saving) "Saving…" else if (approved) "Approve & Add to Contract" else "Save as pending", Modifier.fillMaxWidth(), enabled = !saving) {
            val m = Money.parse(amount)
            val e = buildMap {
                if (account == null) put("account", "Choose the work account")
                if (title.isBlank()) put("title", "Describe the extra work")
                if (m == null || !m.isPositive) put("amount", "Enter an amount greater than ₹0")
                if (date.isAfter(vm.today)) put("date", "Date can't be in the future")
            }
            errors = e
            if (e.isNotEmpty()) return@BlButton
            saving = true
            form.save(s.projectId, AdditionalWorkEntity(workAccountId = account!!.id, contractId = s.accountContract(account!!.id)?.id, title = title.trim(),
                amountPaise = m!!.paise, epochDay = date.toEpochDay(), approved = approved, notes = notes.trim(), createdAt = 0)) { r ->
                saving = false
                when (r) {
                    is Outcome.Success -> nav.popBackStack()
                    is Outcome.Invalid -> errors = r.errors
                    is Outcome.Failure -> errors = mapOf("title" to r.message)
                }
            }
        }
    }) {
        BlDropdown(accounts, account, { it.label() }, { account = it; errors = errors - "account" }, fieldLabel = "Work account", required = true, error = errors["account"])
        BlTextField(title, { title = it; errors = errors - "title" }, label = "Description", required = true, placeholder = "e.g. Exterior elevation grooves", error = errors["title"])
        BlTextField(amount, { amount = it; errors = errors - "amount" }, label = "Extra amount (₹)", required = true, placeholder = "30,000",
            style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = errors["amount"])
        BlDateField(date, { date = it }, label = "Date agreed", maxDate = vm.today, error = errors["date"])
        BlTextField(notes, { notes = it }, label = "Notes", placeholder = "Who approved it, drawing reference…", singleLine = false, minLines = 2)
        BlSwitchRow("Approved", approved, { approved = it }, subtitle = "Approved extra work is added to the account's total cost. Pending items are tracked only.")
        account?.let { a -> s.summary(a.id)?.let { sum ->
            BlText("Account total now ${sum.totalCost.inr()}${Money.parse(amount)?.takeIf { approved && it.isPositive }?.let { " → ${(sum.totalCost + it).inr()} after this" } ?: ""}",
                BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
        } }
    }
}
