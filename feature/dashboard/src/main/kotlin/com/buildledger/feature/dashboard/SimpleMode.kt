package com.buildledger.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlTwoPane
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlLoading
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.model.Money
import com.buildledger.core.navigation.S008ProjectSwitcher
import com.buildledger.core.navigation.S012CreateProject
import com.buildledger.core.navigation.S056DailyAttendanceSheet
import com.buildledger.core.navigation.S072AllTransactionsList
import com.buildledger.core.navigation.S079UnverifiedPaymentsAudit
import com.buildledger.core.navigation.S082AccountLedgerDetail
import com.buildledger.core.navigation.S207SitePhotosGallery
import com.buildledger.core.navigation.S222OfflineBillOcrScanner
import com.buildledger.core.navigation.S231ReportsAnalyticsHub
import com.buildledger.core.navigation.S247GlobalOfflineSearch
import com.buildledger.core.navigation.S249RemindersAlerts
import com.buildledger.core.navigation.S252AppSettings
import com.buildledger.core.navigation.S254LocalBackupRestore
import com.buildledger.core.navigation.S268EaseOfUse
import com.buildledger.core.navigation.S269GuidedEntry
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ModeViewModel @Inject constructor(private val prefs: UserPreferencesRepository) : ViewModel() {
    val simple = prefs.preferences.map { it.simpleMode as Boolean? }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    /** [done] only after it is stored: leaving the screen ends this ViewModel and would drop the change. */
    fun advanced(done: () -> Unit) = viewModelScope.launch { prefs.setEase(simple = false); done() }
}

/** The start screen of the chosen mode. Both show the same figures from the same calculation. */
@Composable
fun HomeOrSimple(nav: NavController, mode: ModeViewModel = hiltViewModel()) {
    val simple by mode.simple.collectAsStateWithLifecycle()
    when (simple) { null -> Box(Modifier.fillMaxSize()); true -> SimpleHome(nav); false -> HomeDashboard(nav) }
}

@Composable
private fun SimpleHome(nav: NavController, vm: DashboardViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); val c = BlTheme.colors
    val project = s.project; val f = s.finance
    androidx.activity.compose.ReportDrawnWhen { !s.loading }
    BlScreen(project?.name ?: "BuildLedger", subtitle = project?.location?.ifBlank { null }, wide = true) {
        if (s.loading) { BlLoading(""); return@BlScreen }
        if (project == null || f == null) {
            BlEmptyState("home", stringResource(R.string.simple_no_project), stringResource(R.string.simple_no_project_body))
            BlButton(stringResource(R.string.simple_new_project), Modifier.fillMaxWidth(), icon = "add", height = 64.dp) { nav.navigate(S012CreateProject) }
            return@BlScreen
        }
        BlTwoPane({
        BlCard(Modifier.fillMaxWidth()) {
            Figure(stringResource(R.string.simple_paid), f.summary.totalPaid); Figure(stringResource(R.string.simple_due), f.summary.grossDues, strong = f.summary.grossDues.isPositive)
        }
        Overpaid(f, nav)
        }, {
        BlText(stringResource(R.string.simple_what), BlTheme.type.headlineMd)
        BigAction("payments", stringResource(R.string.simple_pay), stringResource(R.string.simple_pay_hint)) { nav.navigate(S269GuidedEntry("payment")) }
        BigAction("receipt_long", stringResource(R.string.simple_buy), stringResource(R.string.simple_buy_hint)) { nav.navigate(S269GuidedEntry("expense")) }
        BigAction("how_to_reg", stringResource(R.string.simple_attend), stringResource(R.string.simple_attend_hint)) { nav.navigate(S056DailyAttendanceSheet()) }
        BigAction("photo_camera", stringResource(R.string.simple_photo), stringResource(R.string.simple_photo_hint)) { nav.navigate(S207SitePhotosGallery) }
        BigAction("document_scanner", stringResource(R.string.simple_bill), stringResource(R.string.simple_bill_hint)) { nav.navigate(S222OfflineBillOcrScanner) }
        })
    }
}

@Composable
private fun Figure(label: String, amount: Money, strong: Boolean = false) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
    BlText(label, BlTheme.type.bodyLg, color = BlTheme.colors.onSurfaceSecondary); BlText(amount.inr(), BlTheme.type.displayLgMobile, color = if (strong) BlTheme.colors.primary else BlTheme.colors.onSurface)
}

/** Shown apart, never subtracted from what is owed to others. */
@Composable
private fun Overpaid(f: ProjectFinance, nav: NavController) {
    if (!f.summary.unverifiedOverpayment.isPositive) return
    val where = f.workAccounts.filter { it.second.overpayment.isPositive }.joinToString(", ") { it.first.name }
    BlAlertBanner(stringResource(R.string.simple_overpaid), stringResource(R.string.simple_overpaid_body, f.summary.unverifiedOverpayment.inr(), where)) { nav.navigate(S079UnverifiedPaymentsAudit) }
}

/** One large thing to tap: the whole card is the button and is read out as one. */
@Composable
internal fun BigAction(icon: String, title: String, hint: String?, trailing: String? = null, onClick: () -> Unit) = BlCard(Modifier.fillMaxWidth(), onClick = onClick) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BlIcon(icon, size = 28.dp, tint = BlTheme.colors.primary); Spacer(Modifier.width(BlSpace.lg))
        Column(Modifier.weight(1f)) { BlText(title, BlTheme.type.headlineSm); if (hint != null) BlText(hint, BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary); if (trailing != null) BlText(trailing, BlTheme.type.titleMd) }
        BlIcon("chevron_right", size = 22.dp, tint = BlTheme.colors.onSurfaceSecondary)
    }
}

/** 270 — Simple Mode: what each work cost, what was paid and what is still due. */
@Composable
fun SimpleMoneyScreen(nav: NavController, vm: DashboardViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); val c = BlTheme.colors
    BlScreen(stringResource(R.string.simple_money), subtitle = s.project?.name, wide = true) {
        if (s.loading) { BlLoading(""); return@BlScreen }
        val f = s.finance
        if (f == null || (f.workAccounts.isEmpty() && f.ledger.expenses.isEmpty())) { BlEmptyState("account_balance_wallet", stringResource(R.string.simple_money_empty), stringResource(R.string.simple_money_empty_body)); return@BlScreen }
        BlTwoPane({
        BlCard(Modifier.fillMaxWidth()) { Figure(stringResource(R.string.simple_cost), f.summary.totalCost); Figure(stringResource(R.string.simple_paid), f.summary.totalPaid); Figure(stringResource(R.string.simple_due), f.summary.grossDues, strong = f.summary.grossDues.isPositive) }
        Overpaid(f, nav)
        }, {
        BigAction("pie_chart", stringResource(R.string.simple_categories), stringResource(R.string.simple_categories_hint)) { nav.navigate(com.buildledger.core.navigation.S297WorkByCategory) }
        BlOverline(stringResource(R.string.simple_works))
        f.workAccounts.forEach { (a, sum) ->
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S082AccountLedgerDetail(a.id)) }) {
                BlText(a.name, BlTheme.type.headlineSm)
                BlText(stringResource(R.string.simple_work_line, sum.totalPaid.inr(), sum.totalCost.inr()), BlTheme.type.bodyLg, color = c.onSurfaceSecondary)
                val (text, tone) = when { sum.overpayment.isPositive -> stringResource(R.string.simple_over, sum.overpayment.inr()) to c.warning; sum.outstanding.isPositive -> stringResource(R.string.guide_due, sum.outstanding.inr()) to c.primary; else -> stringResource(R.string.simple_settled) to c.success }
                BlText(text, BlTheme.type.titleMd, color = tone)
            }
        }
        val other = f.ledger.expenses.filter { it.workAccountId == null }.fold(Money.ZERO) { sum, e -> sum + Money(e.amountPaise) }
        if (other.isPositive) BlCard(Modifier.fillMaxWidth()) { Figure(stringResource(R.string.simple_other), other) }
        BigAction("receipt_long", stringResource(R.string.simple_all), null) { nav.navigate(S072AllTransactionsList) }
        })
    }
}

/** 271 — Simple Mode: the few other things, and the way back to Advanced Mode. */
@Composable
fun SimpleMoreScreen(nav: NavController, mode: ModeViewModel = hiltViewModel()) = BlScreen(stringResource(R.string.simple_more)) {
    BigAction("search", stringResource(R.string.simple_search), null) { nav.navigate(S247GlobalOfflineSearch) }
    BigAction("event_note", stringResource(R.string.simple_plan), stringResource(R.string.simple_plan_hint)) { nav.navigate(com.buildledger.core.navigation.S272PlanHub) }
    BigAction("description", stringResource(R.string.simple_reports), stringResource(R.string.simple_reports_hint)) { nav.navigate(S231ReportsAnalyticsHub) }
    BigAction("backup", stringResource(R.string.simple_backup), stringResource(R.string.simple_backup_hint)) { nav.navigate(S254LocalBackupRestore) }
    BigAction("notifications", stringResource(R.string.simple_reminders), null) { nav.navigate(S249RemindersAlerts) }
    BigAction("home", stringResource(R.string.simple_projects), null) { nav.navigate(S008ProjectSwitcher) }
    BigAction("visibility", stringResource(R.string.simple_display), null) { nav.navigate(S268EaseOfUse) }
    BigAction("settings", stringResource(R.string.simple_settings), null) { nav.navigate(S252AppSettings) }
    BigAction("apps", stringResource(R.string.simple_advanced), stringResource(R.string.simple_advanced_hint)) { mode.advanced { nav.popBackStack() } }
}
