package com.buildledger.feature.calculators

import com.buildledger.core.calculations.CalcOutcome
import com.buildledger.core.calculations.CalcResult
import com.buildledger.core.calculations.CalculatorRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class CalcRoutesTest {
    @Test fun all50CalculatorsAreReachable() {
        assertEquals(50, CalculatorRegistry.all.size)
        assertEquals(50, CalculatorRegistry.all.map { it.key }.toSet().size)
        val routed = CalculatorRegistry.all.filterNot { CalcRoutes.isHubHosted(it) }
        val hubHosted = CalculatorRegistry.all.filter { CalcRoutes.isHubHosted(it) }
        assertEquals(46, routed.size)
        // Labour wage / equipment rental (106) and room plastering / room dimensions (whose design screens 113 and 153 are
        // room lists) run in the hub's calculator sheet instead of their own route.
        assertEquals(setOf("labour_wage", "equipment_rental", "room_plaster", "room_dimensions"), hubHosted.map { it.key }.toSet())
        assertEquals(CalcRoutes.routeClasses.size, routed.size)
    }

    @Test fun routeClassMapsBackToItsCalculator() {
        CalcRoutes.routeClasses.forEach { rc ->
            val calc = CalcRoutes.calculatorFor(rc)
            assertNotNull("No calculator for ${rc.simpleName}", calc)
            assertEquals(rc, CalcRoutes.route(calc!!.screen)!!::class)
        }
    }

    @Test fun routeCarriesCalculationIdForReopening() {
        val r = CalcRoutes.route("157_floor_tile_calculator", 42)
        assertEquals("S157FloorTileCalculator(calculationId=42)", r.toString())
        assertNull(CalcRoutes.route("106_calculators_hub"))
        assertNull(CalcRoutes.route("113_room_plastering_breakdown")); assertNull(CalcRoutes.route("153_pick_room_dimensions"))
        assertNull(CalcRoutes.route("xyz"))
    }

    @Test fun inputsRoundTripAndTolerateCorruption() {
        val v = mapOf("length" to "12.5", "width" to "10", "unit" to "ft", "note" to "Bedroom \"A\"")
        assertEquals(v, CalcInputs.decode(CalcInputs.encode(v)))
        assertEquals(emptyMap<String, String>(), CalcInputs.decode("{not json"))
        assertEquals(emptyMap<String, String>(), CalcInputs.decode(null))
    }

    @Test fun everyCalculatorRejectsEmptyInputWithoutCrashing() {
        CalculatorRegistry.all.forEach { c ->
            val out = runCatching { c.calculate(emptyMap()) }
            assertTrue("${c.key} threw ${out.exceptionOrNull()}", out.isSuccess)
        }
    }

    @Test fun saveToAccountUsesResultQuantityAndUnit() {
        val calc = CalculatorRegistry.all.first { it.screen.startsWith("157") }
        val r = CalcResult(primaryValue = "120", primaryUnit = calc.resultUnit, caption = "", lines = emptyList(), breakdown = emptyList(), quantity = BigDecimal("120.50"))
        val (m, sections) = measurementFor(calc, r, projectId = 1, accountId = 7, roomId = null, title = "", note = " n ", epochDay = 20000)!!
        assertEquals(7L, m.workAccountId); assertEquals(calc.resultUnit, m.unit); assertEquals("n", m.notes); assertEquals(calc.title, m.title)
        assertEquals(1, sections.size); assertEquals(BigDecimal("120.50"), sections[0].length); assertEquals(BigDecimal.ONE, sections[0].count)
        assertNull(measurementFor(calc, r.copy(quantity = BigDecimal.ZERO), 1, 7, null, "", "", 20000))
    }

    @Test fun unitMismatchIgnoresSpacingAndPlural() {
        assertFalse(unitMismatch("Sq. Ft", "sq ft")); assertFalse(unitMismatch("bags", "bag")); assertFalse(unitMismatch("", "sq ft"))
        assertTrue(unitMismatch("cu ft", "sq ft"))
    }

    @Test fun emptyRequiredInputsAreReportedAsInvalid() {
        CalculatorRegistry.all.filter { c -> c.inputs.any { it.required && it.default == null } }.forEach { c ->
            assertTrue("${c.key} accepted empty required input", c.calculate(emptyMap()) is CalcOutcome.Invalid)
        }
    }
}

class DimensionPadTest {
    private val calc = com.buildledger.core.calculations.CalculatorRegistry.byKey("dimension_sheet")!!
    private val defaults = calc.inputs.associate { it.key to it.default }

    @org.junit.Test fun rowsUseDefaultsAndMatchTheSubtotal() {
        val values = emptyMap<String, String>()
        val rows = (1..6).mapNotNull { lineQuantity(values, it, false, defaults) }
        val total = rows.fold(java.math.BigDecimal.ZERO) { a, b -> a + b }
        org.junit.Assert.assertEquals(0, java.math.BigDecimal("715").compareTo(total)) // 42×10 + 29.5×10, as designed
        val r = (calc.calculate(values) as com.buildledger.core.calculations.CalcOutcome.Success).result
        org.junit.Assert.assertEquals(0, total.compareTo(r.quantity))
    }

    @org.junit.Test fun feetInchesCountsAndLabelsIgnoredByFormula() {
        val v = mapOf("l1" to "10'6\"", "b1" to "10", "n1" to "2", "${CalcInputs.META}label1" to "North", "l2" to "", "b2" to "")
        org.junit.Assert.assertEquals(0, java.math.BigDecimal("210").compareTo(lineQuantity(v, 1, false)))
        val r = (calc.calculate(CalcInputs.engineValues(calc, v)) as com.buildledger.core.calculations.CalcOutcome.Success).result
        org.junit.Assert.assertTrue(r.quantity!! >= java.math.BigDecimal("210"))
    }
}

class CarryOverTest {
    private fun calc(key: String) = CalculatorRegistry.byKey(key)!!
    private fun result(key: String, values: Map<String, String> = emptyMap()) = (calc(key).calculate(values) as CalcOutcome.Success).result

    @Test fun steelBbsToStirrups_keepsStirrupDiameter_carriesRate() {
        val v = mapOf("diameter" to "16", "rate" to "72", "cutLength" to "38.5", "bars" to "64")
        val out = carryOver(calc("steel_bbs"), calc("stirrups"), v, result("steel_bbs", v))
        assertFalse(out.containsKey("diameter"))
        assertEquals("72", out["rate"])
    }

    @Test fun brickworkToMortar_carriesMasonryVolume() {
        val out = carryOver(calc("brickwork"), calc("brick_mortar"), emptyMap(), result("brickwork"))
        assertEquals(0, BigDecimal("855").compareTo(BigDecimal(out.getValue("volume")))) // 114 × 10 × 9/12, the design default
    }

    @Test fun slabToMix_carriesDryVolume() {
        val out = carryOver(calc("concrete_slab"), calc("concrete_mix"), emptyMap(), result("concrete_slab"))
        val wet = result("concrete_slab").quantity!!
        assertEquals(0, (wet * BigDecimal("1.54")).setScale(2, java.math.RoundingMode.HALF_UP).compareTo(BigDecimal(out.getValue("dryVolume"))))
    }

    @Test fun paintToCost_carriesPrimerPuttyAndEmulsion() {
        val out = carryOver(calc("paint_putty"), calc("paint_cost"), emptyMap(), result("paint_putty"))
        assertEquals("65", out["emulsion"]); assertEquals("34", out["primer"]); assertEquals("6", out["puttyBags"])
    }

    @Test fun dimensionSheetVolume_savesInCubicFeet() {
        val c = calc("dimension_sheet")
        val r = result("dimension_sheet", mapOf("mode" to "volume", "d1" to "1", "d2" to "1"))
        val (m, _) = measurementFor(c, r, 1, 7, null, "", "", 20000)!!
        assertEquals("cu ft", m.unit)
    }
}

class RatePresetUnitTest {
    @Test fun unitSpellingsAreEquivalent() {
        listOf("cu ft" to "CFT", "cft" to "cu. ft", "running ft" to "RFT", "rft" to "running feet", "hour" to "hr", "hours" to "hrs",
            "piece" to "pcs", "pc" to "nos", "Nos." to "pieces", "sq ft" to "sq. ft").forEach { (a, b) ->
            assertEquals("$a vs $b", RatePresets.norm(a), RatePresets.norm(b))
        }
        assertFalse(RatePresets.norm("sq ft") == RatePresets.norm("cu ft"))
    }

    @Test fun billDiffPrefill_unitAndRateFromAccount() {
        val m = com.buildledger.core.database.entity.MeasurementEntity(projectId = 1, workAccountId = 7, title = "t", unit = "running ft", epochDay = 0,
            verified = true, createdAt = 0, updatedAt = 0)
        val sec = com.buildledger.core.database.entity.MeasurementSectionEntity(measurementId = 0, label = "a", length = BigDecimal("12.5"), count = BigDecimal.ONE)
        val v = MeasurementView(m, listOf(sec), null)
        val out = discrepancyPrefill(v)
        assertEquals("RFT", out["unit"])
        assertEquals("12.5", out["measured"])
        assertNull(out["rate"])
    }
}
