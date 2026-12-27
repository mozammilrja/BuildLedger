package com.buildledger.feature.calculators

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.calculations.CalculatorRegistry
import com.buildledger.core.designsystem.component.BlTabPage
import com.buildledger.core.navigation.S106CalculatorsMeasurementHub
import com.buildledger.core.navigation.S107SavedMeasurements
import com.buildledger.core.navigation.S108MeasurementDetail
import com.buildledger.core.navigation.S109CalculationHistory
import com.buildledger.core.navigation.S110UnitSettings
import com.buildledger.core.navigation.S112PlasteringDeductions
import com.buildledger.core.navigation.S113RoomPlasteringBreakdown
import com.buildledger.core.navigation.S153PickRoomDimensions
import com.buildledger.core.navigation.S146RatePresetsManager
import com.buildledger.core.navigation.S148EngineeringFormulaReference
import com.buildledger.core.navigation.S149SaveToWorkAccount
import com.buildledger.core.navigation.S151CalculatorValidationError
import com.buildledger.core.navigation.S152SavedMeasurementsEmptyState
import com.buildledger.core.navigation.S154MaterialWastageDefaults
import com.buildledger.core.navigation.S155MeasurementExportSummary

/**
 * Calculators & measurements (106–155) plus every generic calculator route, including the tile calculators (157–166, 168):
 * those share the calculator screen, which lives in this module (feature modules don't depend on each other).
 */
fun NavGraphBuilder.calculatorsGraph(nav: NavController) {
    composable<S106CalculatorsMeasurementHub> { BlTabPage { CalculatorsHubScreen(nav) } }
    composable<S107SavedMeasurements> { SavedMeasurementsScreen(nav) }
    composable<S108MeasurementDetail> { MeasurementDetailScreen(nav, it.toRoute<S108MeasurementDetail>().measurementId) }
    composable<S109CalculationHistory> { CalculationHistoryScreen(nav) }
    composable<S110UnitSettings> { UnitSettingsScreen(nav) }
    composable<S112PlasteringDeductions> { PlasteringDeductionsScreen(nav) }
    composable<S113RoomPlasteringBreakdown> { RoomBreakdownScreen(nav) }
    composable<S153PickRoomDimensions> { RoomPickerScreen(nav) }
    composable<S146RatePresetsManager> { RatePresetsScreen(nav) }
    composable<S148EngineeringFormulaReference> { FormulaReferenceScreen(nav) }
    composable<S149SaveToWorkAccount> { SaveToWorkAccountScreen(nav, it.toRoute<S149SaveToWorkAccount>().calculationId) }
    composable<S151CalculatorValidationError> { CalculatorValidationScreen(nav) }
    composable<S152SavedMeasurementsEmptyState> { MeasurementsEmptyScreen(nav) }
    composable<S154MaterialWastageDefaults> { WastageDefaultsScreen(nav) }
    composable<S155MeasurementExportSummary> { MeasurementExportScreen(nav, it.toRoute<S155MeasurementExportSummary>().measurementId) }
    // Generic calculator screens: one registration per route class; the screen number selects the calculator.
    CalcRoutes.routeClasses.forEach { routeClass ->
        val calc = CalcRoutes.calculatorFor(routeClass) ?: return@forEach
        composable(route = routeClass, typeMap = emptyMap()) { entry ->
            val id = entry.arguments?.getLong("calculationId") ?: 0L
            when (calc.key) {
                // Designs 147 and 168 are compact layouts rather than the standard calculator form.
                "dimension_sheet" -> DimensionPadScreen(nav, id)
                "tile_cost" -> TileCostSummaryScreen(nav, id)
                else -> CalculatorRouteScreen(nav, calc.key, id)
            }
        }
    }
    check(CalcRoutes.routeClasses.size + 4 == CalculatorRegistry.all.size) { "Every calculator needs a screen (four run in the hub sheet)" }
}
