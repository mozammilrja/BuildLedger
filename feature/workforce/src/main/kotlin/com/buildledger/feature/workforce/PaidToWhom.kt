package com.buildledger.feature.workforce

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.common.DefaultDispatcher
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.AllocationRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.finance.PayeeNames
import com.buildledger.core.finance.Recipient
import com.buildledger.core.finance.RecipientKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S296PaidToWhom
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.rememberOpen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Somebody who can have got a payment for a work: who worked there, or its contractor. */
data class Payee(val who: Recipient, val name: String, /** null for a contractor. */ val role: String?, /** Wages still to be paid for this work. */ val due: Money = Money.ZERO)

/** A payment for wages that doesn't say, or not completely, who got it. [open] below zero: more is counted than was paid. [meant]: who it was, by the name on it or because nobody else can have got it. */
data class OpenPay(val payment: PaymentEntity, val open: Money, val account: WorkAccountEntity, val people: List<Payee>, val meant: Payee?)

/** [rows] is null until they are loaded. */
data class PaidToWhomState(val project: String? = null, val rows: List<OpenPay>? = null)

/** What was said last, so that it can be taken back. [name] is null when several people got something. */
data class JustSaid(val given: List<AllocationRepository.Given>, val accounts: Set<Long>, val name: String?, val amount: Money)

/**
 * 296: who got payments that were recorded for a work without the worker, as all of them were in the first versions. Saying it adds to the history of the payment and
 * lowers what remains for that worker. The payment itself, the work and the totals stay as they are.
 */
@HiltViewModel
class PaidToWhomViewModel @Inject constructor(handle: SavedStateHandle, data: WorkforceData, private val repo: AllocationRepository, private val ledger: LedgerRepository, @DefaultDispatcher compute: CoroutineDispatcher) : ViewModel() {
    private val only = handle.toRoute<S296PaidToWhom>().accountId; private val storing = Storing(); @Volatile private var project = 0L
    private val _said = MutableStateFlow<JustSaid?>(null); val said = _said.asStateFlow()
    private val _problem = MutableStateFlow<String?>(null); val problem = _problem.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<PaidToWhomState> = data.snapshot().mapLatest(::rows).flowOn(compute).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PaidToWhomState())

    private suspend fun rows(s: WorkforceSnapshot): PaidToWhomState {
        project = s.projectId; val known = HashMap<Triple<Long?, Long?, Long?>, List<Payee>>()
        return PaidToWhomState(s.project?.name, s.openPayments.mapNotNull { (p, open) ->
            val a = s.account(p.workAccountId)?.takeIf { only == 0L || it.id == only } ?: return@mapNotNull null
            val people = known.getOrPut(Triple(a.id, p.workerId, p.contractorId)) { repo.eligible(p).mapNotNull { payee(s, it, a.id) }.sortedWith(compareByDescending<Payee> { it.due.paise }.thenBy { it.name }) }
            OpenPay(p, open, a, people, if (open.isPositive) PayeeNames.likely(p.payeeName, p.noteOnIt(), people) { it.name } else null)
        })
    }

    private fun payee(s: WorkforceSnapshot, r: Recipient, accountId: Long): Payee? = when (r.kind) {
        RecipientKind.WORKER -> s.worker(r.id)?.let { w -> Payee(r, w.name, w.role.label, s.wages(w.id).accounts.firstOrNull { it.accountId == accountId }?.due ?: Money.ZERO) }
        RecipientKind.CONTRACTOR -> s.contractors.firstOrNull { it.id == r.id }?.let { Payee(r, it.name, null) }
    }

    fun say(who: List<Pair<OpenPay, Payee>>) = viewModelScope.launch { storing.once("say ${who.map { it.first.payment.id }}") {
        _problem.value = null; val given = ArrayList<AllocationRepository.Given>()
        for ((r, to) in who) when (val g = repo.give(r.payment.id, to.who)) { is Outcome.Success -> given += g.value; is Outcome.Invalid -> _problem.value = g.errors.values.first(); is Outcome.Failure -> _problem.value = g.message }
        if (given.isEmpty()) return@launch
        val works = who.map { it.first.account.id }.toSet(); _said.value = JustSaid(given, works, who.map { it.second }.distinctBy { it.who }.singleOrNull()?.name, given.sumOfMoney { it.amount }); look(works)
    } }

    fun takeBack() = viewModelScope.launch { val j = _said.value ?: return@launch; storing.once("back") {
        _problem.value = null; j.given.forEach { g -> (repo.takeBack(g) as? Outcome.Invalid)?.let { _problem.value = it.errors.values.first() } }; _said.value = null; look(j.accounts)
    } }

    /** Two equal payments are no duplicate once they went to two people. */
    private suspend fun look(accounts: Set<Long>) = accounts.forEach { ledger.detectDiscrepancies(project, it) }
}

/** 296 — Who got this money? One tap says it. What a payment says about a person is only a suggestion; nothing is counted for anybody by itself. */
@Composable
fun PaidToWhomScreen(nav: NavController, vm: PaidToWhomViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); val said by vm.said.collectAsStateWithLifecycle(); val problem by vm.problem.collectAsStateWithLifecycle(); val c = BlTheme.colors
    val rows = s.rows.orEmpty(); val open = rows.filter { it.open.isPositive }; val named = open.filter { it.meant != null }
    var choosing by rememberOpen(open) { it.payment.id }; var all by rememberSaveable { mutableStateOf(false) }; val last = said
    BlListScreen(stringResource(R.string.who_title), subtitle = s.project, onBack = { nav.popBackStack() }, bottomBar = if (last == null) null else ({
        BlText(if (last.name == null) stringResource(R.string.who_said_all, last.amount.inr()) else stringResource(R.string.who_said, last.amount.inr(), last.name), BlTheme.type.bodyMd, Modifier.weight(1f).align(Alignment.CenterVertically).semantics { liveRegion = LiveRegionMode.Polite })
        BlButton(stringResource(R.string.who_back), style = BlButtonStyle.SECONDARY, icon = "undo") { vm.takeBack() }
    })) {
        problem?.let { item(key = "problem") { BlAlertBanner(stringResource(R.string.who_problem), it, tone = BadgeTone.ERROR) } }
        if (s.rows != null && rows.isEmpty()) item(key = "none") { BlEmptyState("check_circle", stringResource(R.string.who_none), stringResource(R.string.who_none_body)) }
        if (open.isNotEmpty()) item(key = "sum") { HeroCard(stringResource(R.string.who_total), open.sumOfMoney { it.open }.inr(), caption = pluralStringResource(R.plurals.who_caption, open.size, open.size)) }
        if (named.size > 1) item(key = "all") { BlButton(stringResource(R.string.who_all, named.size), Modifier.fillMaxWidth(), icon = "check") { all = true } }
        items(rows, key = { it.payment.id }) { r ->
            if (r.open.isNegative) BlAlertBanner(stringResource(R.string.who_twice, (-r.open).inr()), stringResource(R.string.who_twice_body, onDay(r)), onClick = { nav.navigate(S075PaymentDetail(r.payment.id)) })
            else BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm) {
                val p = r.payment; val which = onDay(r)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BlText(which, BlTheme.type.titleMd)
                    BlText(listOfNotNull(typed(p), if (p.type == PaymentType.ADVANCE) p.type.label else null, p.mode.label, r.account.label(), p.notes.ifBlank { null }, p.reference.ifBlank { null }).joinToString(" · "), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    if (r.open < Money(p.amountPaise)) BlText(stringResource(R.string.who_part, r.open.inr()), BlTheme.type.bodySm, color = c.warning)
                }
                val yes = r.meant?.let { stringResource(R.string.who_yes, it.name) }; val other = stringResource(if (yes == null) R.string.who_choose else R.string.who_other)
                if (yes != null) BlButton(yes, Modifier.fillMaxWidth().semantics { contentDescription = "$yes, $which" }, style = if (named.size > 1) BlButtonStyle.SECONDARY else BlButtonStyle.PRIMARY, icon = "check") { vm.say(listOf(r to r.meant)) }
                BlButton(other, Modifier.fillMaxWidth().semantics { contentDescription = "$other, $which" }, style = if (yes == null) BlButtonStyle.SECONDARY else BlButtonStyle.OUTLINED) { choosing = r }
            }
        }
    }
    choosing?.let { r -> val back = r.payment.type == PaymentType.REFUND
        BlBottomSheet(stringResource(if (back) R.string.who_ask_back else R.string.who_ask, r.open.inr()), onDismiss = { choosing = null }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = BlSpace.page)) {
                BlText(listOf(onDay(r), typed(r.payment), r.account.label()).joinToString(" · "), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                if (r.people.isEmpty()) BlText(stringResource(R.string.who_nobody), BlTheme.type.bodyMd, Modifier.padding(vertical = BlSpace.md))
                r.people.forEach { p -> BlNavRow(p.name, icon = "person", subtitle = if (p.role == null) stringResource(R.string.who_contractor) else stringResource(R.string.who_role, p.role, p.due.inr())) { choosing = null; vm.say(listOf(r to p)) } }
                if (r.people.size > 1) BlNavRow(stringResource(R.string.who_several), icon = "groups", subtitle = stringResource(R.string.who_several_hint)) { choosing = null; nav.navigate(S075PaymentDetail(r.payment.id)) }
            }
        }
    }
    if (all && named.isNotEmpty()) {
        val lines = named.groupBy { it.meant!!.who }.values.map { l -> val name = l[0].meant!!.name; val others = l.map { it.payment.nameOnIt() }.filterNot { it.equals(name, ignoreCase = true) }.distinctBy { it.lowercase() }; val none = stringResource(R.string.who_untyped)
            "$name: " + pluralStringResource(R.plurals.who_all_sum, l.size, l.sumOfMoney { it.open }.inr(), l.size) + if (others.isEmpty()) "" else "\n" + stringResource(R.string.who_all_as, others.take(5).joinToString { if (it.isEmpty()) none else "“$it”" } + if (others.size > 5) "…" else "") }
        BlConfirmDialog(stringResource(R.string.who_all_ask), lines.joinToString("\n\n"), stringResource(R.string.who_all_yes), onConfirm = { all = false; vm.say(named.map { it to it.meant!! }) }, onDismiss = { all = false }, icon = "groups", destructive = false)
    }
}

@Composable
private fun onDay(r: OpenPay): String = stringResource(if (r.payment.type == PaymentType.REFUND) R.string.who_on_back else R.string.who_on, Money(r.payment.amountPaise).inr(), IndianFormat.date(r.payment.epochDay))

@Composable
private fun typed(p: PaymentEntity): String = if (p.payeeName.isBlank()) stringResource(R.string.who_untyped) else stringResource(R.string.who_typed, p.payeeName.trim())
