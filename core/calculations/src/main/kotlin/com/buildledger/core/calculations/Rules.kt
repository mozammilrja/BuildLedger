package com.buildledger.core.calculations

import java.math.BigDecimal

/**
 * Site rules of thumb shared by several calculators. Each constant states its source or assumption.
 * These are planning estimates for quantity and billing checks, not structural design values.
 */
internal object Rules {
    /** 1 cement bag (50 kg) = 1.226 cu ft = 0.0347 m³ at 1,440 kg/m³ bulk density (screen 148, approved spec). */
    val CEMENT_BAG_CFT: BigDecimal = bd("1.226")
    val CEMENT_BAG_KG: BigDecimal = bd(50)

    /** Plaster dry-volume factor 1.30 (voids/bulking) — approved spec, screen 114: Dry = Area × T × 1.30 × 1.25. */
    val PLASTER_DRY_FACTOR: BigDecimal = bd("1.30")
    /** Plaster wastage factor 1.25 (droppings, uneven surface) — approved spec, screen 114. */
    val PLASTER_WASTAGE_FACTOR: BigDecimal = bd("1.25")

    /** Wet mortar ≈ 25% of brick masonry volume (screen 117; common Indian site rule, 20–30%). */
    val BRICK_MORTAR_SHARE: BigDecimal = bd("0.25")
    /** Mortar dry-volume factor 1.33 (screen 148: Mortar_dry = Mortar_wet × 1.33). */
    val MORTAR_DRY_FACTOR: BigDecimal = bd("1.33")

    /**
     * 500 bricks per m³ of masonry: modular brick 190 × 90 × 90 mm with 10 mm joints → 200 × 100 × 100 mm
     * (IS 1077 / CPWD analysis of rates). Wastage is added separately.
     */
    val BRICKS_PER_CUM: BigDecimal = bd(500)

    /** Brick laid flat for soling, 230 × 110 mm conventional brick, joints filled with sand (no mortar). */
    val SOLING_BRICK_FACE_SQM: BigDecimal = bd("0.0253")

    /** Concrete dry-volume factor 1.54 (approved spec, screen 148: V_dry = V_wet × 1.54). */
    val CONCRETE_DRY_FACTOR: BigDecimal = bd("1.54")

    /** IS 1786 / site formula: TMT bar weight kg/m = D² / 162.2 (D in mm). */
    val STEEL_DIVISOR: BigDecimal = bd("162.2")
    /** Standard TMT bar length in India: 12 m. */
    val STANDARD_ROD_M: BigDecimal = bd(12)

    /** Bulking of excavated soil, loose vs in-situ: 25% (ordinary soil, CPWD guidance 20–30%). */
    val DEFAULT_SOIL_BULKING_PERCENT = "25"

    /** Wastage defaults from screen 154: bricks & blocks 5%, tiles 10%. */
    const val BRICK_WASTAGE_PERCENT = "5"
    const val TILE_WASTAGE_PERCENT = "10"

    /** Bend deduction for a 90° bend in bar bending schedules: 2d (IS 2502 site practice). */
    val BEND_DEDUCTION_90_D: BigDecimal = bd(2)
}

/** Nominal concrete mixes by volume (IS 456 Table 9 era nominal proportions, still used on Indian sites). */
internal enum class ConcreteGrade(val label: String, val cement: BigDecimal, val sand: BigDecimal, val aggregate: BigDecimal) {
    M15("M15 (1 : 2 : 4)", bd(1), bd(2), bd(4)),
    M20("M20 (1 : 1.5 : 3)", bd(1), bd("1.5"), bd(3)),
    M25("M25 (1 : 1 : 2)", bd(1), bd(1), bd(2)),
    ;

    val ratio: String get() = label.substringAfter("(").removeSuffix(")")
    val parts: BigDecimal get() = cement + sand + aggregate

    companion object {
        val options = entries.map { Option(it.name, it.label) }
    }
}

/** Concrete materials for a wet volume. Cement bags, sand and aggregate CFT are rounded up to what must be bought. */
internal data class ConcreteMaterials(
    val wetCft: BigDecimal,
    val dryCft: BigDecimal,
    val cementCft: BigDecimal,
    val cementBags: BigDecimal,
    val sandCft: BigDecimal,
    val aggregateCft: BigDecimal,
) {
    val wetCum: BigDecimal get() = Units.cuftToCum(wetCft)
    val dryCum: BigDecimal get() = Units.cuftToCum(dryCft)

    companion object {
        fun ofWet(wetCft: BigDecimal, grade: ConcreteGrade): ConcreteMaterials = ofDry(wetCft, wetCft * Rules.CONCRETE_DRY_FACTOR, grade)

        fun ofDry(wetCft: BigDecimal, dryCft: BigDecimal, grade: ConcreteGrade): ConcreteMaterials {
            val cementCft = dryCft * grade.cement over grade.parts
            return ConcreteMaterials(
                wetCft = wetCft,
                dryCft = dryCft,
                cementCft = cementCft,
                cementBags = (cementCft over Rules.CEMENT_BAG_CFT).ceilWhole(),
                sandCft = (dryCft * grade.sand over grade.parts).ceilWhole(),
                aggregateCft = (dryCft * grade.aggregate over grade.parts).ceilWhole(),
            )
        }
    }
}

/** Cement–sand mortar from a dry volume and a 1:N mix. */
internal data class MortarMaterials(val dryCft: BigDecimal, val cementCft: BigDecimal, val cementBags: BigDecimal, val sandCft: BigDecimal) {
    companion object {
        fun ofDry(dryCft: BigDecimal, sandParts: BigDecimal): MortarMaterials {
            val parts = ONE + sandParts
            val cementCft = dryCft over parts
            return MortarMaterials(
                dryCft = dryCft,
                cementCft = cementCft,
                cementBags = (cementCft over Rules.CEMENT_BAG_CFT).ceilWhole(),
                sandCft = (dryCft * sandParts over parts).ceilWhole(),
            )
        }

        /** Plaster: Dry = Area × T × 1.30 × 1.25 (approved spec). */
        fun plaster(areaSqft: BigDecimal, thicknessMm: BigDecimal, sandParts: BigDecimal): MortarMaterials {
            val wet = areaSqft * Units.mmToFeet(thicknessMm)
            return ofDry(wet * Rules.PLASTER_DRY_FACTOR * Rules.PLASTER_WASTAGE_FACTOR, sandParts)
        }

        /** Brickwork: wet mortar = 25% of masonry, dry = wet × 1.33. */
        fun brickwork(masonryCft: BigDecimal, sandParts: BigDecimal, dryFactor: BigDecimal = Rules.MORTAR_DRY_FACTOR): MortarMaterials =
            ofDry(masonryCft * Rules.BRICK_MORTAR_SHARE * dryFactor, sandParts)
    }
}

internal fun mixOptions(vararg sandParts: Int) = sandParts.map { Option("1:$it", "1:$it") }
internal fun sandPartsOf(mix: String): BigDecimal = bd(mix.substringAfter(':'))

/** Bricks for a masonry volume, including wastage, rounded up. */
internal fun bricksFor(masonryCft: BigDecimal, wastagePercent: BigDecimal): BigDecimal =
    (Units.cuftToCum(masonryCft) * Rules.BRICKS_PER_CUM * wastagePercent.plusPercent()).ceilWhole()
