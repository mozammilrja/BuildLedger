package com.buildledger.core.calculations

/** All calculators in hub order. Keys are stable identifiers stored with saved calculations. */
object CalculatorRegistry {
    val all: List<Calculator> = listOf(
        WallPlasterCalculator, RoomPlasterCalculator, PlasterMortarCalculator, CeilingPopCalculator,
        BrickworkCalculator, BrickMortarCalculator, AacBlockCalculator, ParapetWallCalculator,
        ConcreteSlabCalculator, ConcreteMixCalculator, ColumnFootingCalculator, BeamLintelCalculator, StaircaseConcreteCalculator,
        SteelBbsCalculator, StirrupsCalculator, SlabMeshCalculator, SteelWeightTableCalculator,
        PaintPuttyCalculator, PaintCostCalculator,
        ExcavationCalculator, SandFillingCalculator, AntiTermiteCalculator, WaterproofingCalculator,
        WoodworkCftCalculator, DoorWindowCalculator,
        PlumbingPipeCalculator, WaterTankCalculator, ElectricalWireCalculator, InverterLoadCalculator,
        AreaConverterCalculator, VolumeConverterCalculator, LengthConverterCalculator,
        StaircaseGeometryCalculator, CarpetBuiltUpCalculator, DimensionSheetCalculator, DiscrepancyCheckCalculator, RoomDimensionsCalculator,
        FloorTileCalculator, WallTileCalculator, SkirtingTileCalculator, TilePatternCalculator, TileBoxCalculator,
        TileAdhesiveCalculator, GraniteMarbleCalculator, LaminateFloorCalculator, PaverBlockCalculator,
        StaircaseGraniteCalculator, TileCostCalculator,
        LabourWageCalculator, EquipmentRentalCalculator,
    )

    private val byKeyMap: Map<String, Calculator> = all.associateBy { it.key }

    fun byKey(key: String): Calculator? = byKeyMap[key]

    /**
     * First calculator implementing a design screen folder. Screen 106 (the hub) hosts both labour calculators;
     * this returns the labour wage one — use [byKey] for "equipment_rental".
     */
    fun byScreen(folder: String): Calculator? = all.firstOrNull { it.screen == folder }

    fun byCategory(category: CalculatorCategory): List<Calculator> = all.filter { it.category == category }
}
