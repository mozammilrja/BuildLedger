package com.buildledger.core.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.finance.ProjectSummary
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import java.math.BigDecimal

fun Money.inr(): String = IndianFormat.rupees(this)
fun Long.inr(): String = IndianFormat.rupees(Money(this))
fun BigDecimal.qty(maxDecimals: Int = 2): String = IndianFormat.quantity(this, maxDecimals)
fun Long.dmy(): String = IndianFormat.date(this)

/** Amount in mono tabular figures (all ₹ amounts use Source Code Pro + tnum per the design system). */
@Composable
fun MoneyText(money: Money, modifier: Modifier = Modifier, style: TextStyle = BlTheme.type.monoMd, color: Color = BlTheme.colors.onSurface) =
    BlText(money.inr(), style, modifier, color = color, maxLines = 1)

fun BalanceStatus.tone(): BadgeTone = when (this) {
    BalanceStatus.SETTLED -> BadgeTone.SUCCESS
    BalanceStatus.DUE -> BadgeTone.NEUTRAL
    BalanceStatus.OVERPAID_PENDING -> BadgeTone.WARNING
    BalanceStatus.OVERPAID_VERIFIED -> BadgeTone.SUCCESS
}

/** "Due" / "Settled" / "Pending verification" with the right colour, and the matching amount. */
fun AccountSummary.statusAmount(): String = when (status) {
    BalanceStatus.SETTLED -> Money.ZERO.inr()
    BalanceStatus.DUE -> outstanding.inr()
    else -> "−" + overpayment.inr()
}

@Composable
fun AccountSummary.statusColor(): Color = when (status) {
    BalanceStatus.SETTLED, BalanceStatus.OVERPAID_VERIFIED -> BlTheme.colors.success
    BalanceStatus.DUE -> BlTheme.colors.onSurface
    BalanceStatus.OVERPAID_PENDING -> BlTheme.colors.warning
}

@Composable
fun BalanceBadge(summary: AccountSummary, modifier: Modifier = Modifier) = BlBadge(summary.status.label, modifier, summary.status.tone())

/**
 * Project reconciliation card (financial-summary-card spec): total recorded cost in dot-matrix, budget bar,
 * and paid / dues / net difference. Unverified overpayment is never netted into dues here.
 */
@Composable
fun FinancialSummaryCard(summary: ProjectSummary, accountCount: Int, modifier: Modifier = Modifier, /** What the total consists of, named. */ parts: List<Pair<String, Money>> = emptyList(), onClick: (() -> Unit)? = null) {
    val c = BlTheme.colors
    BlCard(modifier.fillMaxWidth(), onClick = onClick) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BlOverline("Total recorded cost", Modifier.weight(1f).padding(end = BlSpace.sm))
            BlBadge("$accountCount Account${if (accountCount == 1) "" else "s"}")
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
            BlText(summary.totalCost.inr(), BlTheme.type.displayLgMobile, Modifier.padding(end = BlSpace.sm), maxLines = 1)
            if (summary.budget.isPositive) BlText("Budget: ${summary.budget.inr()}", BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1, textAlign = TextAlign.End)
        }
        if (summary.budget.isPositive) BlProgressBar(summary.budgetUsedPercent / 100f, color = if (summary.totalCost > summary.budget) c.warning else c.primary)
        BlDivider()
        Row(Modifier.fillMaxWidth()) {
            SummaryCell("Total paid", summary.totalPaid.inr(), Modifier.weight(1f))
            SummaryCell("Dues", summary.grossDues.inr(), Modifier.weight(1f))
            SummaryCell("Net difference", summary.netDifference.inr(), Modifier.weight(1f))
        }
        if (parts.isNotEmpty()) BlDivider()
        parts.chunked(3).forEach { row -> Row(Modifier.fillMaxWidth()) { row.forEach { (l, m) -> SummaryCell(l, m.inr(), Modifier.weight(1f)) }; repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } } }
    }
}

@Composable
fun SummaryCell(label: String, value: String, modifier: Modifier = Modifier, color: Color = BlTheme.colors.onSurface) {
    Column(modifier.padding(end = BlSpace.sm)) {
        BlText(label, BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary, maxLines = 1, whole = true)
        BlText(value, BlTheme.type.headlineSm.copy(fontFeatureSettings = "tnum"), color = color, maxLines = 1, whole = true)
    }
}

/** Account balance card used on account detail screens (031, 082): total cost, paid, remaining/overpaid. */
@Composable
fun AccountBalanceCard(summary: AccountSummary, title: String, modifier: Modifier = Modifier, badge: String? = null) {
    val c = BlTheme.colors
    BlCard(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BlOverline(title, Modifier.weight(1f).padding(end = BlSpace.sm))
            if (badge != null) BlBadge(badge) else BalanceBadge(summary)
        }
        BlText(summary.totalCost.inr(), BlTheme.type.displayLgMobile)
        BlDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            Column(Modifier.weight(1f)) {
                BlText("Total paid", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                BlText(summary.totalPaid.inr(), BlTheme.type.monoMd)
            }
            Column(Modifier.weight(1f)) {
                BlText(if (summary.overpayment.isPositive) "Possible overpayment" else "Remaining balance", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                BlText(if (summary.overpayment.isPositive) summary.overpayment.inr() else summary.outstanding.inr(), BlTheme.type.monoMd, color = summary.statusColor())
            }
        }
    }
}
