package com.buildledger.feature.workforce

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.designsystem.component.BlTabPage
import com.buildledger.core.ui.lockAwareDialog
import com.buildledger.core.navigation.S041AllWorkersContractors
import com.buildledger.core.navigation.S042AddWorker
import com.buildledger.core.navigation.S043EditWorker
import com.buildledger.core.navigation.S044WorkerProfile
import com.buildledger.core.navigation.S045WorkerAttendanceHistory
import com.buildledger.core.navigation.S046WorkerPaymentHistory
import com.buildledger.core.navigation.S047AllContractorsList
import com.buildledger.core.navigation.S048AddContractor
import com.buildledger.core.navigation.S049EditContractor
import com.buildledger.core.navigation.S050ContractorProfile
import com.buildledger.core.navigation.S051ContractorWorkAssignments
import com.buildledger.core.navigation.S052ContractorSettlementSummary
import com.buildledger.core.navigation.S053WorkerWageRateHistory
import com.buildledger.core.navigation.S054TeamRoleFilterSheet
import com.buildledger.core.navigation.S055WorkerDeactivateDialog
import com.buildledger.core.navigation.S056DailyAttendanceSheet
import com.buildledger.core.navigation.S057MarkSingleAttendance
import com.buildledger.core.navigation.S058BulkAttendanceEntry
import com.buildledger.core.navigation.S059AttendanceCalendarView
import com.buildledger.core.navigation.S060AttendanceSummaryByWork
import com.buildledger.core.navigation.S061AttendanceSummaryByWorker
import com.buildledger.core.navigation.S062MistriVsLabourBreakdown
import com.buildledger.core.navigation.S063OvertimeHalfDayLog
import com.buildledger.core.navigation.S064WeeklyAttendanceRollUp
import com.buildledger.core.navigation.S065EditAttendanceEntry
import com.buildledger.core.navigation.S066AttendanceDiscrepancyAlert
import com.buildledger.core.navigation.S067DailySiteHeadcountReport
import com.buildledger.core.navigation.S068AttendanceDatePickerSheet
import com.buildledger.core.navigation.S069AttendanceEmptyState
import com.buildledger.core.navigation.S070AttendanceExportSheet
import com.buildledger.core.navigation.S293WorkerAccount
import com.buildledger.core.navigation.S294PayWorker
import com.buildledger.core.navigation.S295WagesToPay
import com.buildledger.core.navigation.S296PaidToWhom


/** Workforce screens 041–070. */
fun NavGraphBuilder.workforceGraph(nav: NavController) {
    composable<S041AllWorkersContractors> { entry -> BlTabPage { AllWorkersScreen(nav, entry) } }
    composable<S042AddWorker> { WorkerFormScreen(nav, editing = false) }
    composable<S043EditWorker> { WorkerFormScreen(nav, editing = true) }
    composable<S044WorkerProfile> { WorkerProfileScreen(nav, it.toRoute<S044WorkerProfile>().workerId) }
    composable<S045WorkerAttendanceHistory> { WorkerAttendanceHistoryScreen(nav, it.toRoute<S045WorkerAttendanceHistory>().workerId) }
    composable<S046WorkerPaymentHistory> { WorkerPaymentHistoryScreen(nav, it.toRoute<S046WorkerPaymentHistory>().workerId) }
    composable<S047AllContractorsList> { AllContractorsScreen(nav) }
    composable<S048AddContractor> { ContractorFormScreen(nav, editing = false) }
    composable<S049EditContractor> { ContractorFormScreen(nav, editing = true) }
    composable<S050ContractorProfile> { ContractorProfileScreen(nav, it.toRoute<S050ContractorProfile>().contractorId) }
    composable<S051ContractorWorkAssignments> { ContractorAssignmentsScreen(nav, it.toRoute<S051ContractorWorkAssignments>().contractorId) }
    composable<S052ContractorSettlementSummary> { ContractorSettlementScreen(nav, it.toRoute<S052ContractorSettlementSummary>().contractorId) }
    composable<S053WorkerWageRateHistory> { WorkerRateHistoryScreen(nav, it.toRoute<S053WorkerWageRateHistory>().workerId) }
    lockAwareDialog<S054TeamRoleFilterSheet> { TeamRoleFilterSheet(nav) }
    lockAwareDialog<S055WorkerDeactivateDialog> { WorkerDeactivateDialog(nav, it.toRoute<S055WorkerDeactivateDialog>().workerId) }
    composable<S056DailyAttendanceSheet> { entry -> BlTabPage { DailyAttendanceScreen(nav, entry) } }
    composable<S057MarkSingleAttendance> { MarkAttendanceScreen(nav, it) }
    composable<S058BulkAttendanceEntry> { BulkAttendanceScreen(nav, it) }
    composable<S059AttendanceCalendarView> { AttendanceCalendarScreen(nav, it.toRoute<S059AttendanceCalendarView>().workerId) }
    composable<S060AttendanceSummaryByWork> { AttendanceByWorkScreen(nav, it.toRoute<S060AttendanceSummaryByWork>().accountId) }
    composable<S061AttendanceSummaryByWorker> { AttendanceByWorkerScreen(nav, it.toRoute<S061AttendanceSummaryByWorker>().workerId) }
    composable<S062MistriVsLabourBreakdown> { MistriVsLabourScreen(nav) }
    composable<S063OvertimeHalfDayLog> { OvertimeHalfDayScreen(nav) }
    composable<S064WeeklyAttendanceRollUp> { WeeklyRollUpScreen(nav, it.toRoute<S064WeeklyAttendanceRollUp>().epochDay) }
    composable<S065EditAttendanceEntry> { EditAttendanceScreen(nav) }
    composable<S066AttendanceDiscrepancyAlert> { DiscrepancyScreen(nav, it.toRoute<S066AttendanceDiscrepancyAlert>().accountId) }
    composable<S067DailySiteHeadcountReport> { SiteHeadcountScreen(nav, it.toRoute<S067DailySiteHeadcountReport>().epochDay) }
    lockAwareDialog<S068AttendanceDatePickerSheet> { AttendanceDatePicker(nav, it.toRoute<S068AttendanceDatePickerSheet>().epochDay) }
    composable<S069AttendanceEmptyState> { AttendanceEmptyScreen(nav, it.toRoute<S069AttendanceEmptyState>().epochDay) }
    composable<S070AttendanceExportSheet> { AttendanceExportScreen(nav) }
    composable<S293WorkerAccount> { it.toRoute<S293WorkerAccount>().let { r -> WorkerAccountScreen(nav, r.workerId, r.accountId) } }
    composable<S294PayWorker> { PayWorkerScreen(nav) }
    composable<S295WagesToPay> { WagesToPayScreen(nav) }
    composable<S296PaidToWhom> { PaidToWhomScreen(nav) }
}
