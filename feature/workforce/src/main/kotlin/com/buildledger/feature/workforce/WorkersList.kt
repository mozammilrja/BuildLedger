package com.buildledger.feature.workforce

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlStatStrip
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.finance.WorkerPosition
import com.buildledger.core.model.Money
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.navigation.S041AllWorkersContractors
import com.buildledger.core.navigation.S042AddWorker
import com.buildledger.core.navigation.S044WorkerProfile
import com.buildledger.core.navigation.S047AllContractorsList
import com.buildledger.core.navigation.S054TeamRoleFilterSheet
import com.buildledger.core.navigation.S295WagesToPay
import com.buildledger.core.ui.inr

/** Balance filter values kept in 041's SavedStateHandle and set by the 054 sheet. */
enum class BalanceFilter(val label: String) { DUE("Payment Due"), OVERPAID("Overpaid / Unverified"), SETTLED("Settled") }

internal const val KEY_ROLE = "workforce.role"
internal const val KEY_BALANCE = "workforce.balance"
private val USUAL = listOf(WorkerRole.MISTRI, WorkerRole.LABOUR, WorkerRole.HELPER).map { WorkerKind(it) }

fun WorkerPosition.matches(f: BalanceFilter?): Boolean = when (f) {
    null -> true
    BalanceFilter.DUE -> due.isPositive
    BalanceFilter.OVERPAID -> paidOver.isPositive
    BalanceFilter.SETTLED -> due.isZero && paidOver.isZero
}

/** 041 — All workers & contractors (bottom nav: Work). Filters live in this entry's saved state, so the 054 sheet can set them. */
@Composable
fun AllWorkersScreen(nav: NavController, entry: NavBackStackEntry, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val handle = entry.savedStateHandle
    val roleKey by handle.getStateFlow(KEY_ROLE, "").collectAsStateWithLifecycle()
    val balanceKey by handle.getStateFlow(KEY_BALANCE, "").collectAsStateWithLifecycle()
    val kinds = s.workers.map { it.kind }.distinct().sortedWith(WorkerKind.ORDER); val role = (kinds + USUAL).firstOrNull { it.key == roleKey }
    val balance = BalanceFilter.entries.firstOrNull { it.name == balanceKey }
    val c = BlTheme.colors
    val active = s.activeWorkers
    val totals = FinancialEngine.summarizeProject(s.finance.workAccounts.map { it.second })
    fun visible(list: List<WorkerEntity>) = list.filter { (role == null || it.kind == role) && s.position(it.id).matches(balance) }
    val shown = visible(active)
    val inactive = visible(s.workers.filterNot { it.isActive })
    BlListScreen(
        title = "Workers & Crew", loading = !s.loaded,
        subtitle = listOfNotNull(s.project?.name, "${active.size} active").joinToString(" • "),
        onBack = { nav.popBackStack() },
        actions = {
            BlIconButton("payments", stringResource(R.string.wages_title)) { nav.navigate(S295WagesToPay) }
            BlIconButton("tune", "Filter crew") { nav.navigate(S054TeamRoleFilterSheet) }
            BlIconButton("person_add", "Add worker", primary = true) { nav.navigate(S042AddWorker()) }
        },
        header = {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                BlStatStrip(listOf(
                    Triple("Active", active.size.toString(), null),
                    Triple("Dues", totals.grossDues.inr(), null),
                    Triple("Overpaid", totals.unverifiedOverpayment.inr(), if (totals.unverifiedOverpayment.isPositive) c.warning else null),
                )) {
                    BlDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BlText("Net Difference (Dues − Overpaid)", BlTheme.type.bodySm, Modifier.weight(1f).padding(end = BlSpace.sm), color = c.onSurfaceSecondary)
                        BlText(totals.netDifference.inr(), BlTheme.type.monoSm)
                    }
                    if (totals.verifiedCredit.isPositive) BlText("Includes ${totals.verifiedCredit.inr()} verified credit", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = BlSpace.page), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                BlChip("All (${active.size})", role == null) { handle[KEY_ROLE] = "" }
                val chip: @Composable (WorkerKind) -> Unit = { k -> BlChip("${k.label} (${active.count { it.kind == k }})", role == k) { handle[KEY_ROLE] = if (role == k) "" else k.key } }
                val first = (USUAL.take(2) + listOfNotNull(role)).distinct(); first.forEach { chip(it) }
                BlChip("Contractors (${s.contractors.count { it.isActive }})", false) { nav.navigate(S047AllContractorsList) }
                // Whatever else there is, the names the user typed included.
                active.map { it.kind }.distinct().filter { it !in first }.sortedWith(WorkerKind.ORDER).forEach { chip(it) }
            }
            if (balance != null) Row(Modifier.padding(horizontal = BlSpace.page), verticalAlignment = Alignment.CenterVertically) {
                BlBadge(balance.label, icon = "filter_list")
                BlText("Clear", BlTheme.type.labelMd, Modifier.padding(start = BlSpace.md).blClickable { handle[KEY_BALANCE] = "" }, color = c.onSurfaceSecondary)
            }
        },
    ) {
        if (s.loaded && s.workers.isEmpty()) item {
            BlEmptyState("groups", "No workers yet", "Add your Mistri, labour and helpers with their daily wage. Attendance and wages are kept on this device.",
                primaryAction = "Add worker", onPrimary = { nav.navigate(S042AddWorker()) })
        }
        if (s.loaded && s.workers.isNotEmpty() && shown.isEmpty() && inactive.isEmpty()) item {
            BlText("No workers match this filter.", BlTheme.type.bodyMd, Modifier.padding(vertical = BlSpace.lg), color = c.onSurfaceSecondary)
        }
        items(shown, key = { it.id }) { w -> WorkerRow(w, s, nav) }
        if (inactive.isNotEmpty()) {
            item { BlSectionHeader("Inactive (${inactive.size})", Modifier.padding(top = BlSpace.md)) }
            items(inactive, key = { it.id }) { w -> WorkerRow(w, s, nav) }
        }
        if (s.workers.isNotEmpty()) item { BlInfoNote(AUTHORITATIVE_NOTE, Modifier.padding(top = BlSpace.sm), icon = "info") }
    }
}

@Composable
private fun WorkerRow(w: WorkerEntity, s: WorkforceSnapshot, nav: NavController) {
    val c = BlTheme.colors
    val p = s.position(w.id)
    val (amount, caption, color) = when {
        p.paidOver.isPositive -> Triple("−" + p.paidOver.inr(), if (p.due.isPositive) "Paid over · ${p.due.inr()} due" else "Overpaid", c.warning)
        p.due.isPositive -> Triple(p.due.inr(), "Due", c.onSurface)
        else -> Triple(Money.ZERO.inr(), "Settled", c.success)
    }
    BlListCard(
        title = w.name,
        subtitle = listOf(w.kind.label, rateText(s.rateOn(w.id)), days(p.days + p.contractDays)).joinToString(" • "),
        avatarName = w.name,
        trailing = amount, trailingCaption = caption, trailingColor = color,
        badge = if (!w.isActive) ({ BlBadge("Inactive") }) else null,
        onClick = { nav.navigate(S044WorkerProfile(w.id)) },
    )
}

/** 054 — Team role filter sheet: filters 041 by role and balance status (stored in 041's saved state). */
@Composable
fun TeamRoleFilterSheet(nav: NavController, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val parent = remember(nav.currentBackStackEntry) { runCatching { nav.getBackStackEntry<S041AllWorkersContractors>() }.getOrNull() }
    var role by rememberSaveable { mutableStateOf(parent?.savedStateHandle?.get<String>(KEY_ROLE).orEmpty()) }
    var balance by rememberSaveable { mutableStateOf(parent?.savedStateHandle?.get<String>(KEY_BALANCE).orEmpty()) }
    val roles = (USUAL + s.workers.map { it.kind }.sortedWith(WorkerKind.ORDER)).distinct()
    val c = BlTheme.colors
    SheetFrame(onDismiss = { nav.popBackStack() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BlText("Filter crew & status", BlTheme.type.headlineSm, Modifier.weight(1f).padding(end = BlSpace.sm))
            BlText("Reset", BlTheme.type.labelMd, Modifier.blClickable(enabled = role.isNotEmpty() || balance.isNotEmpty()) { role = ""; balance = "" }.padding(BlSpace.xs), color = if (role.isNotEmpty() || balance.isNotEmpty()) c.onSurfaceSecondary else c.onSurfaceMuted.copy(alpha = 0.5f))
        }
        BlOverline("Role")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlChip("All Roles", role.isEmpty()) { role = "" }
            roles.forEach { r -> BlChip(r.label, role == r.key) { role = r.key } }
        }
        BlOverline("Balance status")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BalanceFilter.entries.forEach { b -> BlChip(b.label, balance == b.name) { balance = if (balance == b.name) "" else b.name } }
        }
        BlButton("Apply Filters", Modifier.fillMaxWidth()) {
            nav.popBackStack()
            val target = runCatching { nav.getBackStackEntry<S041AllWorkersContractors>() }.getOrNull()
                ?: run { nav.navigate(S041AllWorkersContractors); nav.getBackStackEntry<S041AllWorkersContractors>() }
            target.savedStateHandle[KEY_ROLE] = role
            target.savedStateHandle[KEY_BALANCE] = balance
        }
    }
}
