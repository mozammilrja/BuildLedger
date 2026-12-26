package com.buildledger.feature.tiles

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.navigation.S156TilesFlooringHub
import com.buildledger.core.navigation.S167RoomByRoomTileSchedule
import com.buildledger.core.navigation.S169StandardTileSizes
import com.buildledger.core.navigation.S170TilePatternPreview
import com.buildledger.core.navigation.S171TilingSiteChecklist
import com.buildledger.core.navigation.S172AddTileRoomEntry
import com.buildledger.core.navigation.S173TileDeliveryBreakage
import com.buildledger.core.navigation.S174FilterTileSchedule
import com.buildledger.core.navigation.S175TileScheduleEmptyState

/** Tiles & flooring (156–175). The tile calculators (157–166, 168) are registered by calculatorsGraph (shared calculator screen). */
fun NavGraphBuilder.tilesGraph(nav: NavController) {
    composable<S156TilesFlooringHub> { TilesHubScreen(nav) }
    composable<S167RoomByRoomTileSchedule> { TileScheduleScreen(nav) }
    composable<S169StandardTileSizes> { StandardTileSizesScreen(nav) }
    composable<S170TilePatternPreview> { TilePatternPreviewScreen(nav) }
    composable<S171TilingSiteChecklist> { TilingChecklistScreen(nav) }
    composable<S172AddTileRoomEntry> { it.toRoute<S172AddTileRoomEntry>().let { r -> AddTileRoomScreen(nav, r.entryId, r.roomId, r.surface) } }
    composable<S173TileDeliveryBreakage> { TileDeliveryScreen(nav) }
    composable<S174FilterTileSchedule> { TileFilterSheet(nav) }
    composable<S175TileScheduleEmptyState> { TileScheduleEmptyScreen(nav) }
}
