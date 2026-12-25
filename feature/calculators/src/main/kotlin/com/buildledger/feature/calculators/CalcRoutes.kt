package com.buildledger.feature.calculators

import com.buildledger.core.calculations.Calculator
import com.buildledger.core.calculations.CalculatorRegistry
import com.buildledger.core.navigation.S111WallPlasteringCalculator
import com.buildledger.core.navigation.S114PlasteringMortarResult
import com.buildledger.core.navigation.S115CeilingPlasterPop
import com.buildledger.core.navigation.S116BrickworkCalculator
import com.buildledger.core.navigation.S117BrickworkMortarResult
import com.buildledger.core.navigation.S118AacBlockCalculator
import com.buildledger.core.navigation.S119ParapetBoundaryWall
import com.buildledger.core.navigation.S120ConcreteSlabCalculator
import com.buildledger.core.navigation.S121ConcreteMixResult
import com.buildledger.core.navigation.S122ColumnFootingConcrete
import com.buildledger.core.navigation.S123BeamLintelConcrete
import com.buildledger.core.navigation.S124StaircaseConcrete
import com.buildledger.core.navigation.S125SteelBbsCalculator
import com.buildledger.core.navigation.S126StirrupsRingsCalculator
import com.buildledger.core.navigation.S127SlabSteelMeshCalculator
import com.buildledger.core.navigation.S128SteelWeightReferenceTable
import com.buildledger.core.navigation.S129PaintPuttyCalculator
import com.buildledger.core.navigation.S130PaintMaterialResult
import com.buildledger.core.navigation.S131ExcavationEarthwork
import com.buildledger.core.navigation.S132SandFillingSoling
import com.buildledger.core.navigation.S133AntiTermiteCalculator
import com.buildledger.core.navigation.S134WaterproofingCalculator
import com.buildledger.core.navigation.S135WoodworkCftCalculator
import com.buildledger.core.navigation.S136DoorWindowShutter
import com.buildledger.core.navigation.S137PlumbingPipeEstimator
import com.buildledger.core.navigation.S138WaterTankCapacity
import com.buildledger.core.navigation.S139ElectricalWireEstimator
import com.buildledger.core.navigation.S140InverterSolarLoad
import com.buildledger.core.navigation.S141AreaUnitConverter
import com.buildledger.core.navigation.S142VolumeUnitConverter
import com.buildledger.core.navigation.S143LengthUnitConverter
import com.buildledger.core.navigation.S144StaircaseGeometry
import com.buildledger.core.navigation.S145CarpetBuiltUpArea
import com.buildledger.core.navigation.S147QuickDimensionSheet
import com.buildledger.core.navigation.S150MeasurementDiscrepancyCheck
import com.buildledger.core.navigation.S157FloorTileCalculator
import com.buildledger.core.navigation.S158WallTileCalculator
import com.buildledger.core.navigation.S159SkirtingTileCalculator
import com.buildledger.core.navigation.S160TileWastagePattern
import com.buildledger.core.navigation.S161TileBoxEstimator
import com.buildledger.core.navigation.S162TileAdhesiveGrout
import com.buildledger.core.navigation.S163GraniteMarble
import com.buildledger.core.navigation.S164WoodenLaminateFloor
import com.buildledger.core.navigation.S165ParkingPaverBlocks
import com.buildledger.core.navigation.S166StaircaseGranite
import com.buildledger.core.navigation.S168TileCostBreakdown
import kotlin.reflect.KClass

/**
 * Maps calculator design folders (e.g. "111_wall_plastering_calculator") to their typed routes and back.
 * Every registry calculator has a route here except four that run in the hub's calculator sheet (106): the two labour
 * calculators, and room plastering / room dimensions, whose design screens (113 room breakdown, 153 pick from rooms) are lists.
 */
object CalcRoutes {
    private val factories: Map<Int, (Long) -> Any> = mapOf(
        111 to { id -> S111WallPlasteringCalculator(id) },
        114 to { id -> S114PlasteringMortarResult(id) },
        115 to { id -> S115CeilingPlasterPop(id) },
        116 to { id -> S116BrickworkCalculator(id) },
        117 to { id -> S117BrickworkMortarResult(id) },
        118 to { id -> S118AacBlockCalculator(id) },
        119 to { id -> S119ParapetBoundaryWall(id) },
        120 to { id -> S120ConcreteSlabCalculator(id) },
        121 to { id -> S121ConcreteMixResult(id) },
        122 to { id -> S122ColumnFootingConcrete(id) },
        123 to { id -> S123BeamLintelConcrete(id) },
        124 to { id -> S124StaircaseConcrete(id) },
        125 to { id -> S125SteelBbsCalculator(id) },
        126 to { id -> S126StirrupsRingsCalculator(id) },
        127 to { id -> S127SlabSteelMeshCalculator(id) },
        128 to { id -> S128SteelWeightReferenceTable(id) },
        129 to { id -> S129PaintPuttyCalculator(id) },
        130 to { id -> S130PaintMaterialResult(id) },
        131 to { id -> S131ExcavationEarthwork(id) },
        132 to { id -> S132SandFillingSoling(id) },
        133 to { id -> S133AntiTermiteCalculator(id) },
        134 to { id -> S134WaterproofingCalculator(id) },
        135 to { id -> S135WoodworkCftCalculator(id) },
        136 to { id -> S136DoorWindowShutter(id) },
        137 to { id -> S137PlumbingPipeEstimator(id) },
        138 to { id -> S138WaterTankCapacity(id) },
        139 to { id -> S139ElectricalWireEstimator(id) },
        140 to { id -> S140InverterSolarLoad(id) },
        141 to { id -> S141AreaUnitConverter(id) },
        142 to { id -> S142VolumeUnitConverter(id) },
        143 to { id -> S143LengthUnitConverter(id) },
        144 to { id -> S144StaircaseGeometry(id) },
        145 to { id -> S145CarpetBuiltUpArea(id) },
        147 to { id -> S147QuickDimensionSheet(id) },
        150 to { id -> S150MeasurementDiscrepancyCheck(id) },
        157 to { id -> S157FloorTileCalculator(id) },
        158 to { id -> S158WallTileCalculator(id) },
        159 to { id -> S159SkirtingTileCalculator(id) },
        160 to { id -> S160TileWastagePattern(id) },
        161 to { id -> S161TileBoxEstimator(id) },
        162 to { id -> S162TileAdhesiveGrout(id) },
        163 to { id -> S163GraniteMarble(id) },
        164 to { id -> S164WoodenLaminateFloor(id) },
        165 to { id -> S165ParkingPaverBlocks(id) },
        166 to { id -> S166StaircaseGranite(id) },
        168 to { id -> S168TileCostBreakdown(id) },
    )

    /** Route classes of every generic calculator screen, in screen order. */
    val routeClasses: List<KClass<*>> = listOf(
        S111WallPlasteringCalculator::class,
        S114PlasteringMortarResult::class,
        S115CeilingPlasterPop::class,
        S116BrickworkCalculator::class,
        S117BrickworkMortarResult::class,
        S118AacBlockCalculator::class,
        S119ParapetBoundaryWall::class,
        S120ConcreteSlabCalculator::class,
        S121ConcreteMixResult::class,
        S122ColumnFootingConcrete::class,
        S123BeamLintelConcrete::class,
        S124StaircaseConcrete::class,
        S125SteelBbsCalculator::class,
        S126StirrupsRingsCalculator::class,
        S127SlabSteelMeshCalculator::class,
        S128SteelWeightReferenceTable::class,
        S129PaintPuttyCalculator::class,
        S130PaintMaterialResult::class,
        S131ExcavationEarthwork::class,
        S132SandFillingSoling::class,
        S133AntiTermiteCalculator::class,
        S134WaterproofingCalculator::class,
        S135WoodworkCftCalculator::class,
        S136DoorWindowShutter::class,
        S137PlumbingPipeEstimator::class,
        S138WaterTankCapacity::class,
        S139ElectricalWireEstimator::class,
        S140InverterSolarLoad::class,
        S141AreaUnitConverter::class,
        S142VolumeUnitConverter::class,
        S143LengthUnitConverter::class,
        S144StaircaseGeometry::class,
        S145CarpetBuiltUpArea::class,
        S147QuickDimensionSheet::class,
        S150MeasurementDiscrepancyCheck::class,
        S157FloorTileCalculator::class,
        S158WallTileCalculator::class,
        S159SkirtingTileCalculator::class,
        S160TileWastagePattern::class,
        S161TileBoxEstimator::class,
        S162TileAdhesiveGrout::class,
        S163GraniteMarble::class,
        S164WoodenLaminateFloor::class,
        S165ParkingPaverBlocks::class,
        S166StaircaseGranite::class,
        S168TileCostBreakdown::class,
    )

    /** Screen number from a route class name such as "S115CeilingPlasterPop". */
    fun screenNumber(route: KClass<*>): Int? = route.simpleName?.takeIf { it.length > 4 && it[0] == 'S' }?.substring(1, 4)?.toIntOrNull()

    /** Typed route for a calculator screen folder, reopening [calculationId] when it is not 0. */
    fun route(folder: String, calculationId: Long = 0): Any? = folder.take(3).toIntOrNull()?.let { factories[it] }?.invoke(calculationId)

    /** The calculator a route class shows (via its screen number). */
    fun calculatorFor(route: KClass<*>): Calculator? = screenNumber(route)?.let { n -> CalculatorRegistry.all.firstOrNull { it.screen.take(3).toIntOrNull() == n } }

    /** True when the calculator is hosted inside the hub (labour calculators) instead of its own route. */
    fun isHubHosted(calculator: Calculator): Boolean = route(calculator.screen) == null
}
