package com.buildledger.feature.workforce

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.DefaultDispatcher
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.AttendanceEntity
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkerAssignmentEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlWindow
import com.buildledger.core.designsystem.component.BlScrim
import com.buildledger.core.designsystem.component.blConsumeTaps
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.finance.AttendanceDiscrepancy
import com.buildledger.core.finance.AttendanceFact
import com.buildledger.core.finance.PayeeNames
import com.buildledger.core.finance.WorkerPayment
import com.buildledger.core.finance.WorkerPosition
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.AppLocale
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/**
 * Everything the workforce screens show, for the active project. Money figures come from the financial engine:
 * account balances from [ProjectFinance], and worker figures from [WorkforceMath] over the engine's attendance lines.
 */
data class WorkforceSnapshot(
    val loaded: Boolean = false,
    val project: ProjectEntity? = null,
    val finance: ProjectFinance = FinanceRepository.empty(),
    val workers: List<WorkerEntity> = emptyList(),
    val rates: List<RateHistoryEntity> = emptyList(),
    val assignments: List<WorkerAssignmentEntity> = emptyList(),
    val contractors: List<ContractorEntity> = emptyList(),
    val facts: List<AttendanceFact> = emptyList(),
    val payments: List<WorkerPayment> = emptyList(),
    val today: LocalDate = LocalDate.now(),
    /** Verified measured quantity per account (engine input for area/volume/quantity pricing). */
    val measured: Map<Long, java.math.BigDecimal> = emptyMap(),
) {
    val projectId: Long get() = project?.id ?: 0L
    val accounts: List<WorkAccountEntity> get() = finance.ledger.accounts
    val activeWorkers: List<WorkerEntity> get() = workers.filter { it.isActive }
    private val accountById by lazy { accounts.associateBy { it.id } }
    private val workerById by lazy { workers.associateBy { it.id } }
    private val entryById by lazy { finance.ledger.attendance.associateBy { it.id } }
    private val positions = HashMap<Long, WorkerPosition>()

    fun account(id: Long?): WorkAccountEntity? = id?.let { accountById[it] }
    fun worker(id: Long): WorkerEntity? = workerById[id]
    fun entry(attendanceId: Long): AttendanceEntity? = entryById[attendanceId]
    fun summary(accountId: Long): AccountSummary? = finance.account(accountId)
    fun factsOf(workerId: Long): List<AttendanceFact> = facts.filter { it.workerId == workerId }
    /** Payments allocated to this worker (v5 explicit allocations) with the allocated amount, newest first. */
    fun paymentsOf(workerId: Long): List<Pair<com.buildledger.core.database.entity.PaymentEntity, Money>> =
        FinanceRepository.recipientPayments(finance, com.buildledger.core.finance.Recipient.worker(workerId))
    /** Worker-level payment lines (allocated amounts; deleted / reversed payments marked so they don't count). */
    fun payLinesOf(workerId: Long, accountId: Long? = null) = payments.filter { it.workerId == workerId && (accountId == null || it.accountId == accountId) }.map { it.line }

    /** The rate that applies to [workerId] on [epochDay] (newest effective on or before that day). */
    fun rateOn(workerId: Long, epochDay: Long = today.toEpochDay()): RateHistoryEntity? =
        rates.filter { it.workerId == workerId && it.effectiveFromEpochDay <= epochDay }.maxByOrNull { it.effectiveFromEpochDay }

    /** The account the worker is assigned to on [epochDay], else the account of their latest attendance. */
    fun primaryAccount(workerId: Long, epochDay: Long = today.toEpochDay()): WorkAccountEntity? =
        assignments.filter { it.workerId == workerId && it.fromEpochDay <= epochDay && (it.toEpochDay ?: Long.MAX_VALUE) >= epochDay }
            .maxByOrNull { it.fromEpochDay }?.let { account(it.workAccountId) }
            ?: facts.filter { it.workerId == workerId }.maxByOrNull { it.epochDay }?.let { account(it.accountId) }

    /** Where new attendance for the worker goes by default: primary account, else the first daily-wage account. */
    fun defaultAccount(workerId: Long, epochDay: Long = today.toEpochDay()): WorkAccountEntity? =
        primaryAccount(workerId, epochDay) ?: accounts.firstOrNull { it.pricing.isWage } ?: accounts.firstOrNull()

    fun position(workerId: Long): WorkerPosition = positions.getOrPut(workerId) { WorkforceMath.position(workerId, facts, payments) }

    /** Payments for daily wages that don't say which worker got them, newest first, with what is open of each. Nothing of them is taken off anybody's wages. */
    val openPayments: List<Pair<PaymentEntity, Money>> by lazy { FinanceRepository.openPayments(finance, accounts.filter { it.pricing.isWage }.map { it.id }.toSet()) }
    /** What of [openPayments] is probably one worker's, by the name on it or because nobody else worked there, by worker and work. Not counted before a person says so. */
    private val carriesName: Map<Pair<Long, Long>, Money> by lazy {
        val people = HashMap<Long, List<WorkerEntity>>(); val meant = HashMap<Triple<Long, String, String>, Long>()
        openPayments.filter { (p, open) -> open.isPositive && p.type != PaymentType.REFUND }.groupBy { (p, _) -> val a = p.workAccountId!!
            meant.getOrPut(Triple(a, p.payeeName, p.noteOnIt())) { PayeeNames.likely(p.payeeName, p.noteOnIt(), people.getOrPut(a) { workersOn(a) }) { it.name }?.id ?: 0 } to a }.filterKeys { it.first > 0 }.mapValues { (_, l) -> l.sumOfMoney { it.second } } }
    /** What was probably paid to this worker and isn't counted for them yet, on one work or on all. */
    fun notCounted(workerId: Long, accountId: Long? = null): Money = carriesName.entries.filter { (k, _) -> k.first == workerId && (accountId == null || k.second == accountId) }.sumOfMoney { it.value }
    private fun workersOn(accountId: Long): List<WorkerEntity> { val there = facts.filter { it.accountId == accountId }.map { it.workerId }.toSet() + assignments.filter { it.workAccountId == accountId }.map { it.workerId }; val contractor = account(accountId)?.contractorId
        return workers.filter { it.id in there || contractor != null && it.contractorId == contractor } }

    /** Engine summaries of daily-wage and hourly accounts. */
    val wageAccounts: List<AccountSummary> get() = finance.workAccounts.filter { it.first.pricing.isWage }.map { it.second }
    val discrepancies: List<AttendanceDiscrepancy> by lazy { WorkforceMath.discrepancies(facts, payments, wageAccounts) }

    /** Accounts of a contractor: linked on the account or through a contract. */
    fun contractorAccounts(contractorId: Long): List<Pair<WorkAccountEntity, AccountSummary>> {
        val viaContract = finance.ledger.contracts.filter { it.contractorId == contractorId }.mapNotNull { it.workAccountId }.toSet()
        return finance.workAccounts.filter { it.first.contractorId == contractorId || it.first.id in viaContract }
    }
}

/** Whatever was typed on a payment that could be a name. */
internal fun PaymentEntity.nameOnIt(): String = payeeName.trim().ifEmpty { noteOnIt() }
internal fun PaymentEntity.noteOnIt(): String = listOf(reference.trim(), notes.trim()).filter { it.isNotEmpty() }.joinToString(", ")

val PricingMethod.isWage: Boolean get() = this == PricingMethod.DAILY_WAGE || this == PricingMethod.HOURLY

fun WorkAccountEntity.label(): String = "Account $code — $name"

class WorkforceData @Inject constructor(
    private val projects: ProjectRepository,
    private val finance: FinanceRepository,
    private val repo: WorkforceRepository,
    private val time: TimeSource,
    @DefaultDispatcher private val compute: CoroutineDispatcher,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun snapshot(): Flow<WorkforceSnapshot> = projects.observeActiveProject().flatMapLatest { p ->
        combine(
            if (p == null) flowOf(FinanceRepository.empty()) else finance.observeFinance(p.id),
            repo.observeWorkers(), repo.observeAllRates(), repo.observeAllAssignments(), repo.observeContractors(),
        ) { pf, workers, rates, assigns, contractors ->
            WorkforceSnapshot(true, p, pf, workers, rates, assigns, contractors, finance.attendanceFacts(pf), FinanceRepository.workerPayments(pf), time.today(),
                pf.ledger.accounts.filter { it.pricing == PricingMethod.AREA || it.pricing == PricingMethod.VOLUME || it.pricing == PricingMethod.QUANTITY }.associate { it.id to finance.inputsFor(it, pf.ledger).measuredQuantity })
        }
    }.flowOn(compute)
}

/** Read-only workforce screens share this ViewModel: one live snapshot of the active project, plus simple actions. */
@HiltViewModel
class WorkforceViewModel @Inject constructor(
    data: WorkforceData,
    private val repo: WorkforceRepository,
    time: TimeSource,
) : ViewModel() {
    val today: LocalDate = time.today()
    val state: StateFlow<WorkforceSnapshot> = data.snapshot().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkforceSnapshot(today = today))
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun setActive(workerId: Long, active: Boolean, reason: String, then: () -> Unit = {}) = viewModelScope.launch {
        repo.setWorkerActive(workerId, active, reason.trim()); then()
    }
}

// ------------------------------------------------------------------ formatting

private val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE dd/MM", AppLocale.NAMES)
private val LONG_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMM yyyy", AppLocale.NAMES)
private val MONTH_FULL: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", AppLocale.NAMES)
private val MONTH_FILE: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMyyyy", AppLocale.NAMES)

fun dayMonth(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(DAY_MONTH)
fun longDay(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(LONG_DAY)
fun weekday(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, AppLocale.NAMES)
fun monthTitle(d: LocalDate): String = d.format(MONTH_FULL)
fun monthFile(d: LocalDate): String = d.format(MONTH_FILE)
fun days(d: java.math.BigDecimal): String = "${IndianFormat.quantity(d)}d"

/** "Full (1.0)", "Half (0.5)", "Absent", "Custom (0.75)", "6 h" — as on 045 and 056. */
fun shiftLabel(e: AttendanceEntity): String = when (e.status) {
    AttendanceStatus.PRESENT -> "Full (${e.fraction.setScale(1, java.math.RoundingMode.HALF_UP).toPlainString()})"
    AttendanceStatus.HALF_DAY -> "Half (0.5)"
    AttendanceStatus.ABSENT -> "Absent"
    AttendanceStatus.CUSTOM -> "Custom (${IndianFormat.quantity(e.fraction)})"
    AttendanceStatus.HOURLY -> "${IndianFormat.quantity(e.hours)} h"
}

fun shiftTone(e: AttendanceEntity): BadgeTone = when {
    e.status == AttendanceStatus.ABSENT -> BadgeTone.NEUTRAL
    e.status == AttendanceStatus.HOURLY -> BadgeTone.NEUTRAL
    e.fraction >= java.math.BigDecimal.ONE -> BadgeTone.SUCCESS
    else -> BadgeTone.WARNING
}

fun rateText(r: RateHistoryEntity?): String = r?.let { "${Money(it.dailyRatePaise).inr()}/day" } ?: "No rate"

// ------------------------------------------------------------------ navigation

/** Navigates to [preferred] when that screen is registered (another batch may not have built it yet), else to [fallback]. */
inline fun <reified T : Any> NavController.navigateOr(preferred: T, fallback: Any) {
    if (graph.findNode<T>() != null) navigate(preferred) else navigate(fallback)
}

// ------------------------------------------------------------------ shared pieces

/** Summary card: overline + large dot-matrix figure, optional trailing overline/figure and caption (045, 052, 064, 067). */
@Composable
internal fun HeroCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    trailingLabel: String? = null,
    trailingValue: String? = null,
    trailingColor: Color = BlTheme.colors.onSurfaceSecondary,
    caption: String? = null,
    borderColor: Color = BlTheme.colors.border,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = BlTheme.colors
    BlCard(modifier.fillMaxWidth(), borderColor = borderColor, verticalSpacing = BlSpace.xs) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                BlOverline(label)
                BlText(value, BlTheme.type.displayLgMobile, maxLines = 1)
            }
            if (trailingLabel != null || trailingValue != null) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                if (trailingLabel != null) BlOverline(trailingLabel)
                if (trailingValue != null) BlText(trailingValue, BlTheme.type.monoSm, color = trailingColor, maxLines = 1)
            }
        }
        if (caption != null) BlText(caption, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        content?.invoke(this)
    }
}

/** List row card: title, subtitle and a trailing slot (045, 060–064). */
@Composable
internal fun LineCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    monoSubtitle: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val c = BlTheme.colors
    BlCard(modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(BlSpace.md), verticalSpacing = 2.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BlText(title, BlTheme.type.titleSm.copy(fontSize = BlTheme.type.titleMd.fontSize * 0.93f), maxLines = 2)
                if (!subtitle.isNullOrBlank()) BlText(subtitle, if (monoSubtitle) BlTheme.type.monoSm else BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 2)
            }
            Spacer(Modifier.width(BlSpace.sm))
            trailing()
        }
    }
}

@Composable
internal fun MonoValue(text: String, color: Color = BlTheme.colors.onSurface) = BlText(text, BlTheme.type.monoSm.copy(fontSize = BlTheme.type.monoMd.fontSize * 0.93f), color = color, maxLines = 1)

/** Three-column figure row inside a card (044, 047, 050): overline + mono value. */
@Composable
internal fun FigureRow(cells: List<Triple<String, String, Color?>>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth()) {
        cells.forEach { (label, value, color) ->
            Column(Modifier.weight(1f)) {
                BlOverline(label)
                BlText(value, BlTheme.type.monoSm, color = color ?: BlTheme.colors.onSurface, maxLines = 1)
            }
        }
    }
}

/** Bottom sheet drawn by a dialog destination (054, 070-style sheets): scrim, rounded elevated panel, tap outside to close. */
@Composable
internal fun SheetFrame(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = BlTheme.colors
    Box(Modifier.fillMaxSize()) {
        BlScrim(onDismiss)
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = BlWindow.READING).fillMaxWidth().clip(RoundedCornerShape(topStart = BlRadius.xl, topEnd = BlRadius.xl))
                .background(c.surfaceElevated).blConsumeTaps().windowInsetsPadding(WindowInsets.navigationBars).verticalScroll(rememberScrollState()).padding(BlSpace.page),
            verticalArrangement = Arrangement.spacedBy(BlSpace.md),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(c.border))
            content()
        }
    }
}

/** Centred card dialog drawn by a dialog destination (055, 068). */
@Composable
internal fun DialogFrame(onDismiss: () -> Unit, icon: String? = null, iconTint: Color = BlTheme.colors.warning, content: @Composable ColumnScope.() -> Unit) {
    val c = BlTheme.colors
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        BlScrim(onDismiss)
        BlCard(Modifier.padding(horizontal = BlSpace.page).widthIn(max = BlWindow.DIALOG).fillMaxWidth().blConsumeTaps().verticalScroll(rememberScrollState()), background = c.surface, radius = BlRadius.lg, padding = PaddingValues(BlSpace.xl)) {
            if (icon != null) Box(Modifier.size(48.dp).clip(CircleShape).background(iconTint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                BlIcon(icon, size = 24.dp, tint = iconTint)
            }
            content()
        }
    }
}

/** Info note stating that account balances, not worker figures, are authoritative. */
const val AUTHORITATIVE_NOTE = "Account balances are authoritative: each work account is balanced on its own. Worker figures show wages from " +
    "attendance and payments recorded against this worker; an overpayment on one account is never set against dues on another."
