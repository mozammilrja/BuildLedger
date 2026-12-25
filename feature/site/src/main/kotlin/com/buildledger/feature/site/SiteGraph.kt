package com.buildledger.feature.site

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.navigation.S196ProgressSiteDiaryHub
import com.buildledger.core.navigation.S197StageProgressTracker
import com.buildledger.core.navigation.S198DailySiteDiary
import com.buildledger.core.navigation.S199AddSiteDiaryEntry
import com.buildledger.core.navigation.S200SiteDiaryDetail
import com.buildledger.core.navigation.S201CuringScheduleTracker
import com.buildledger.core.navigation.S202QualityInspection
import com.buildledger.core.navigation.S203OpenSnagList
import com.buildledger.core.navigation.S204ReportSnagIssue
import com.buildledger.core.navigation.S205SiteDiaryEmptyState

/** Construction progress and site diary (196–205). Implemented screens are listed in docs/SCREEN_IMPLEMENTATION_MATRIX.csv. */
fun NavGraphBuilder.siteGraph(nav: NavController) {
    composable<S196ProgressSiteDiaryHub> { SiteHubScreen(nav) }
    composable<S197StageProgressTracker> { StageProgressScreen(nav) }
    composable<S198DailySiteDiary> { SiteDiaryScreen(nav) }
    composable<S199AddSiteDiaryEntry> { AddDiaryEntryScreen(nav, it.toRoute<S199AddSiteDiaryEntry>().logId) }
    composable<S200SiteDiaryDetail> { DiaryDetailScreen(nav, it.toRoute<S200SiteDiaryDetail>().logId) }
    composable<S201CuringScheduleTracker> { CuringTrackerScreen(nav) }
    composable<S202QualityInspection> { QualityChecklistScreen(nav) }
    composable<S203OpenSnagList> { SnagListScreen(nav) }
    composable<S204ReportSnagIssue> { ReportSnagScreen(nav, it.toRoute<S204ReportSnagIssue>().issueId) }
    composable<S205SiteDiaryEmptyState> { SiteDiaryEmptyScreen(nav) }
}
