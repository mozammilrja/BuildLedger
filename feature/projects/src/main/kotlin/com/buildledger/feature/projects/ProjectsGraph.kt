package com.buildledger.feature.projects

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.buildledger.core.designsystem.component.BlTabPage
import com.buildledger.core.ui.lockAwareDialog
import com.buildledger.core.navigation.S008ProjectSwitcher
import com.buildledger.core.navigation.S011AllProjects
import com.buildledger.core.navigation.S012CreateProject
import com.buildledger.core.navigation.S013EditProject
import com.buildledger.core.navigation.S014ProjectOverview
import com.buildledger.core.navigation.S015ProjectFinancialSummary
import com.buildledger.core.navigation.S016ProjectTimeline
import com.buildledger.core.navigation.S017BuildingList
import com.buildledger.core.navigation.S018AddBuilding
import com.buildledger.core.navigation.S019FloorList
import com.buildledger.core.navigation.S020AddFloor
import com.buildledger.core.navigation.S021FloorDetails
import com.buildledger.core.navigation.S022RoomList
import com.buildledger.core.navigation.S023AddRoom
import com.buildledger.core.navigation.S024RoomDetails
import com.buildledger.core.navigation.S025ArchivedProjects

fun NavGraphBuilder.projectsGraph(nav: NavController) {
    lockAwareDialog<S008ProjectSwitcher> { ProjectSwitcher(nav) }
    composable<S011AllProjects> { BlTabPage { AllProjectsScreen(nav) } }
    composable<S012CreateProject> { ProjectFormScreen(nav, editing = false) }
    composable<S013EditProject> { ProjectFormScreen(nav, editing = true) }
    composable<S014ProjectOverview> { ProjectOverviewScreen(nav) }
    composable<S015ProjectFinancialSummary> { ProjectFinancialSummaryScreen(nav) }
    composable<S016ProjectTimeline> { ProjectTimelineScreen(nav) }
    composable<S017BuildingList> { BuildingListScreen(nav) }
    composable<S018AddBuilding> { AddBuildingScreen(nav) }
    composable<S019FloorList> { FloorListScreen(nav) }
    composable<S020AddFloor> { AddFloorScreen(nav) }
    composable<S021FloorDetails> { FloorDetailsScreen(nav) }
    composable<S022RoomList> { RoomListScreen(nav) }
    composable<S023AddRoom> { AddRoomScreen(nav) }
    composable<S024RoomDetails> { RoomDetailsScreen(nav) }
    composable<S025ArchivedProjects> { ArchivedProjectsScreen(nav) }
}
