package com.buildledger.feature.reports

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.navigation.S231ReportsAnalyticsHub
import com.buildledger.core.navigation.S232CostBreakdownByCategory
import com.buildledger.core.navigation.S233MonthlySpendTrend
import com.buildledger.core.navigation.S234BudgetVsActual
import com.buildledger.core.navigation.S235AccountWiseStatement
import com.buildledger.core.navigation.S236AttendancePayrollReport
import com.buildledger.core.navigation.S237MaterialConsumptionReport
import com.buildledger.core.navigation.S238OverpaymentDiscrepancyAudit
import com.buildledger.core.navigation.S239CostPerSqFtAnalytics
import com.buildledger.core.navigation.S240ContractorSettlement
import com.buildledger.core.navigation.S241CustomReportBuilder
import com.buildledger.core.navigation.S242PdfReportPreview
import com.buildledger.core.navigation.S243ExportCsvJson
import com.buildledger.core.navigation.S244ReportDateRange
import com.buildledger.core.navigation.S245ReportsEmptyState
import com.buildledger.core.navigation.S300PaymentPdf

/** Reports and analytics (231–245). Every figure comes from the financial engine; nothing is stored as a total. */
fun NavGraphBuilder.reportsGraph(nav: NavController) {
    composable<S231ReportsAnalyticsHub> { ReportsHubScreen(nav) }
    composable<S232CostBreakdownByCategory> { CategoryBreakdownScreen(nav) }
    composable<S233MonthlySpendTrend> { MonthlyTrendScreen(nav) }
    composable<S234BudgetVsActual> { BudgetVsActualReportScreen(nav) }
    composable<S235AccountWiseStatement> { AccountStatementReportScreen(nav, it.toRoute<S235AccountWiseStatement>().accountId) }
    composable<S236AttendancePayrollReport> { PayrollReportScreen(nav) }
    composable<S237MaterialConsumptionReport> { MaterialReportScreen(nav) }
    composable<S238OverpaymentDiscrepancyAudit> { AuditReportScreen(nav) }
    composable<S239CostPerSqFtAnalytics> { CostPerSqFtScreen(nav) }
    composable<S240ContractorSettlement> { SettlementReportScreen(nav) }
    composable<S241CustomReportBuilder> { CustomReportScreen(nav) }
    composable<S242PdfReportPreview> { PdfReportPreview(nav) }
    composable<S243ExportCsvJson> { ExportDataScreen(nav) }
    composable<S244ReportDateRange> { ReportDateRangeScreen(nav) }
    composable<S245ReportsEmptyState> { ReportsEmptyScreen(nav) }
    composable<S300PaymentPdf> { PaymentPdfScreen(nav) }
}
