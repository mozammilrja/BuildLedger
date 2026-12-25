package com.buildledger.core.calculations

import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LabourRegistryValidationTest {
    /** 4 × 6 × ₹650 = ₹15,600; OT 10 h × (650 ÷ 8 = ₹81.25) = ₹813. */
    @Test fun labourWage() {
        val r = run(LabourWageCalculator, "otHours" to "10")
        r.assertPrimary("₹16,413", "payable")
        assertEquals("24 man-days @ ₹650/day", r.caption)
        assertEquals("₹15,600", r.value("Wages"))
        assertEquals("₹813", r.value("Overtime (10 hrs @ ₹81.25/hr)"))
        assertEquals(Money.rupees(16_413), r.cost)
        val advance = run(LabourWageCalculator, "days" to "5.5", "otRate" to "100", "otHours" to "4", "advance" to "5,000")
        assertEquals("₹9,700", advance.primaryValue) // 4 × 5.5 × 650 = 14,300 + 400 − 5,000
        assertEquals(1, run(LabourWageCalculator, "advance" to "20000").warnings.size)
    }

    /** 1 × 8 h × ₹1,200 + ₹1,500 = ₹11,100; 2 tractors × 14 trips × ₹900 = ₹25,200. */
    @Test fun equipmentRental() {
        run(EquipmentRentalCalculator).assertPrimary("₹11,100", "total")
        val trips = run(EquipmentRentalCalculator, "basis" to "trips", "units" to "2", "quantity" to "14", "rate" to "900", "fixed" to "")
        trips.assertPrimary("₹25,200", "total")
        assertEquals("28 trips @ ₹900/trip", trips.caption)
    }

    @Test fun registryKeysUniqueAndLookups() {
        val all = CalculatorRegistry.all
        assertEquals(50, all.size)
        assertEquals(all.size, all.map { it.key }.toSet().size)
        all.forEach { assertEquals(it, CalculatorRegistry.byKey(it.key)) }
        assertEquals(WallPlasterCalculator, CalculatorRegistry.byScreen("111_wall_plastering_calculator"))
        assertEquals(LabourWageCalculator, CalculatorRegistry.byScreen("106_calculators_measurement_hub"))
        assertNull(CalculatorRegistry.byKey("nope"))
        assertNull(CalculatorRegistry.byScreen("999_missing"))
    }

    @Test fun everyScreenFolderExistsInDesign() {
        val designDir = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "design/stitch_buildledger_offline_construction_app") }
            .firstOrNull { it.isDirectory } ?: return // design folder not available in this environment
        CalculatorRegistry.all.forEach { assertTrue("missing ${it.screen}", File(designDir, it.screen).isDirectory) }
    }

    /** Every calculator succeeds on its defaults, and its inputs/labels follow the display rules. */
    @Test fun allDefaultsCalculate() {
        for (calc in CalculatorRegistry.all) {
            val r = run(calc)
            assertTrue("${calc.key} primary", r.primaryValue.isNotBlank())
            assertTrue("${calc.key} breakdown", r.breakdown.isNotEmpty())
            assertNotNull("${calc.key} quantity", r.quantity)
            assertTrue("${calc.key} formula", calc.formula.isNotBlank())
            calc.inputs.filter { it.kind == InputKind.CHOICE }.forEach { f -> assertTrue("${calc.key}.${f.key}", f.options.any { it.key == f.default }) }
            (r.lines.map { it.label } + calc.inputs.map { it.label } + calc.title).forEach {
                assertTrue("${calc.key} label '$it' should start upper-case", it.first().isUpperCase() || it.first().isDigit() || it.first() == '₹')
            }
        }
    }

    @Test fun requiredFieldMissing() {
        assertEquals("Enter wall height", errors(WallPlasterCalculator, "height" to "")["height"])
        assertEquals("Enter carpet area", errors(CarpetBuiltUpCalculator, "carpet" to " ")["carpet"])
    }

    @Test fun nonNumericInput() {
        assertEquals("Enter a number for thickness, for example 10.5", errors(ConcreteSlabCalculator, "thickness" to "five")["thickness"])
        assertEquals("Enter total length in feet, for example 10.5 or 10'6\"", errors(WallPlasterCalculator, "length" to "ten")["length"])
        assertEquals("Enter an amount for rate, for example 650 or 1,200.50", errors(WallPlasterCalculator, "rate" to "abc")["rate"])
        assertEquals("Enter a whole number for footing count", errors(ColumnFootingCalculator, "count" to "2.5")["count"])
    }

    @Test fun negativeInputs() {
        assertEquals("Wall height can't be negative", errors(WallPlasterCalculator, "height" to "-10")["height"])
        assertEquals("Openings can't be negative", errors(WallPlasterCalculator, "openings" to "-5")["openings"])
        assertEquals("Rate can't be negative", errors(WallPlasterCalculator, "rate" to "-65")["rate"])
        assertEquals("Steps can't be negative", errors(StaircaseConcreteCalculator, "steps" to "-3")["steps"])
    }

    @Test fun zeroAndRangeChecks() {
        assertEquals("Wall height must be more than 0", errors(WallPlasterCalculator, "height" to "0")["height"])
        assertEquals("Plaster thickness can't be more than 50 mm", errors(WallPlasterCalculator, "thickness" to "60")["thickness"])
        assertEquals("Wastage can't be more than 100%", errors(FloorTileCalculator, "wastage" to "120")["wastage"])
        assertEquals("Dry factor must be at least 1 ×", errors(BrickMortarCalculator, "dryFactor" to "0.9")["dryFactor"])
    }

    @Test fun invalidChoice() {
        assertEquals("Choose a valid option for grade", errors(ConcreteSlabCalculator, "grade" to "M40")["grade"])
        // Option labels are accepted as well as keys
        assertEquals("118 bags", run(ConcreteSlabCalculator, "grade" to "M20 (1 : 1.5 : 3)").value("Cement"))
    }

    @Test fun multipleErrorsReportedTogether() {
        val e = errors(WallPlasterCalculator, "length" to "", "height" to "x", "rate" to "-1")
        assertEquals(setOf("length", "height", "rate"), e.keys)
    }

    @Test fun overflowIsAFormError() {
        val e = errors(WallPlasterCalculator, "length" to "9".repeat(12), "height" to "9".repeat(12), "openings" to "0")
        assertEquals("These numbers are too large to calculate. Check the values entered.", e["_"])
    }

    @Test fun indianGroupingAndCommasInInput() {
        val r = run(PlasterMortarCalculator, "area" to "1,00,000")
        assertTrue(r.breakdown[0].startsWith("Wet volume = 1,00,000 × "))
    }
}
