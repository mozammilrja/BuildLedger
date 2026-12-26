package com.buildledger.feature.ledger

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import com.buildledger.core.designsystem.component.BlIcon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.toRoute
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlResultState
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.navigation.S071LedgerOverview
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S089PaymentValidationErrorState
import com.buildledger.core.navigation.S090PaymentSuccessState
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.state
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject

data class PaymentOutcome(val amount: Money, val accountName: String, val remaining: Money?, val overpaid: Money?)

@HiltViewModel
class PaymentStateViewModel @Inject constructor(
    handle: SavedStateHandle,
    projects: ProjectRepository,
    finance: FinanceRepository,
    ledger: LedgerRepository,
) : ViewModel() {
    private val success = runCatching { handle.toRoute<S090PaymentSuccessState>() }.getOrNull()
    val invalid = runCatching { handle.toRoute<S089PaymentValidationErrorState>() }.getOrNull()

    @OptIn(ExperimentalCoroutinesApi::class)
    val outcome = state(projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(null) else combine(finance.observeFinance(p.id), success?.let { ledger.observePayment(it.paymentId) } ?: flowOf(null)) { f, pay ->
            val accId = pay?.workAccountId ?: invalid?.accountId?.takeIf { it > 0 }
            val supId = pay?.supplierId ?: invalid?.supplierId?.takeIf { it > 0 }
            val (name, sum) = when {
                accId != null -> f.workAccounts.firstOrNull { it.first.id == accId }?.let { "Account ${it.first.code} — ${it.first.name}" to it.second } ?: ("Account" to null)
                supId != null -> f.supplierAccounts.firstOrNull { it.first.id == supId }?.let { it.first.name to it.second } ?: ("Supplier" to null)
                else -> "Account" to null
            }
            PaymentOutcome(Money(pay?.amountPaise ?: invalid?.amountPaise ?: 0), name, sum?.outstanding, sum?.overpayment?.takeIf { it.isPositive })
        }
    }, null)
}

/** 089 — Amount exceeds the remaining balance. The user fixes the amount, records the excess as an advance, or records it for verification. */
@Composable
fun PaymentValidationState(nav: NavController, vm: PaymentStateViewModel = hiltViewModel()) {
    val o by vm.outcome.collectAsStateWithLifecycle()
    // The form passes its edit-adjusted maximum (an edited payment's own amount is not "already paid").
    val adjustedMax = androidx.compose.runtime.remember { nav.previousBackStackEntry?.savedStateHandle?.get<Long>(OVERPAY_MAX) }
    val remaining = adjustedMax?.let { Money(it) } ?: o?.remaining ?: Money.ZERO
    fun back(result: String?) { nav.previousBackStackEntry?.savedStateHandle?.set(OVERPAY_RESULT, result); nav.popBackStack() }
    BlScreen("Log payment", onBack = { back(null) }, bottomBar = {
        // On its side the phone has room for the three next to each other, not above each other.
        if (com.buildledger.core.designsystem.component.BlWindow.low) {
            BlButton("Fix & Retry", Modifier.weight(1f), horizontalPadding = BlSpace.sm) { back(null) }
            BlButton("Record excess as advance", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, horizontalPadding = BlSpace.sm) { back("advance") }
            BlButton("Record and flag for verification", Modifier.weight(1f), style = BlButtonStyle.OUTLINED, horizontalPadding = BlSpace.sm) { back("verify") }
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlButton("Fix & Retry", Modifier.fillMaxWidth()) { back(null) }
            BlButton("Record excess as advance", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { back("advance") }
            BlButton("Record and flag for verification", Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED) { back("verify") }
        }
    }) {
        BlAlertBanner("Amount exceeds the remaining balance",
            "Amount ${o?.amount?.inr() ?: ""} exceeds remaining balance (${remaining.inr()}) on ${o?.accountName ?: "this account"}. Log excess as an advance or adjust amount.",
            tone = BadgeTone.ERROR, icon = "error")
        BlTextField(IndianFormat.rupees(o?.amount ?: Money.ZERO, symbol = false), {}, label = "Amount (₹)", required = true, style = FieldStyle.DISPLAY, enabled = false,
            error = "Maximum without overpaying: ${remaining.inr()}")
    }
}

/** 090 — Payment recorded (offline) confirmation. */
@Composable
fun PaymentSuccessState(nav: NavController, vm: PaymentStateViewModel = hiltViewModel()) {
    val o by vm.outcome.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    // Design 090: no app bar; a centred result (tinted check, overline, dot-matrix amount, one sentence) and the bottom action.
    Column(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = BlSpace.xl), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(BlSpace.md, Alignment.CenterVertically)) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(c.success.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                BlIcon("check_circle", size = 28.dp, tint = c.success, filled = true)
            }
            BlOverline("Payment recorded offline")
            BlText(o?.amount?.inr() ?: "", BlTheme.type.displayLgMobile)
            val msg = when {
                o == null -> ""
                o!!.overpaid != null -> "${o!!.accountName} is overpaid by ${o!!.overpaid!!.inr()}. It is flagged for verification and kept separate from other dues."
                o!!.remaining?.isZero == true -> "${o!!.accountName} is now settled (₹0 remaining due)."
                else -> "${o!!.accountName}: ${o!!.remaining?.inr()} remaining due."
            }
            BlText(msg, BlTheme.type.bodyMd, color = c.onSurfaceSecondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        Column(Modifier.widthIn(max = com.buildledger.core.designsystem.component.BlWindow.READING).fillMaxWidth().padding(BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            // Ledger tab root: clear the payment flow back to the graph start (no state restore, which could bring this screen back).
            BlButton("Back to Ledger", Modifier.fillMaxWidth()) {
                nav.navigate(S071LedgerOverview) { popUpTo(nav.graph.findStartDestination().id); launchSingleTop = true }
            }
            BlButton("View payment", Modifier.fillMaxWidth(), style = BlButtonStyle.GHOST) {
                nav.currentBackStackEntry?.let { e -> runCatching { e.toRoute<S090PaymentSuccessState>().paymentId }.getOrNull() }?.let { nav.navigate(S075PaymentDetail(it)) }
            }
        }
    }
}
