package com.buildledger.feature.materials

import com.buildledger.core.calculations.CalcOutcome
import com.buildledger.core.calculations.CalcValues
import com.buildledger.core.calculations.CalculatorRegistry
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.SavedCalculationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import kotlinx.serialization.builtins.serializer

class MaterialAuditTest {
    private fun material(name: String, unit: String) = MaterialEntity(projectId = 1, name = name, category = "", unit = unit, createdAt = 0, updatedAt = 0)

    @Test fun keywordFromMaterialName() {
        assertEquals("cement", MaterialAudit.keyword("UltraTech Cement (50kg)"))
        assertEquals("sand", MaterialAudit.keyword("River Sand (Coarse)"))
        assertNull(MaterialAudit.keyword("Shuttering plates"))
    }

    @Test fun variance_oneDecimal_andZeroTheoretical() {
        assertEquals(BigDecimal("2.5"), MaterialAudit.variancePercent(BigDecimal(118), BigDecimal(121)))
        assertEquals(BigDecimal("-10.0"), MaterialAudit.variancePercent(BigDecimal(100), BigDecimal(90)))
        assertNull(MaterialAudit.variancePercent(BigDecimal.ZERO, BigDecimal(5)))
    }

    @Test fun theoretical_reRunsSavedCalculations_andMatchesUnit() {
        // Use a real calculator with its defaults; find a result line that names cement in bags.
        val calc = CalculatorRegistry.all.first { c ->
            val r = (c.calculate(c.inputs.associate { it.key to (it.default ?: "10") }) as? CalcOutcome.Success)?.result
            r?.lines?.any { it.label.contains("cement", true) && it.value.contains("bag") } == true
        }
        val inputs = calc.inputs.associate { it.key to (it.default ?: "10") }
        val json = kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.MapSerializer(String.serializer(), String.serializer()), inputs)
        val saved = SavedCalculationEntity(projectId = 1, calculatorKey = calc.key, title = "t", inputsJson = json, resultSummary = "", createdAt = 0, updatedAt = 0)
        val r = MaterialAudit.theoretical(material("UltraTech Cement", "bag"), listOf(saved, saved.copy(id = 2), saved.copy(id = 3, inputsJson = json.replace("}", ",\"_note\":\"x\"}"))))
        assertNotNull(r); assertEquals(2, r!!.second) // identical saved calculations (same key + inputs) count once
        assertNull(MaterialAudit.theoretical(material("UltraTech Cement", "kg"), listOf(saved))) // unit mismatch is not counted
    }

    private fun saved(key: String, inputs: Map<String, String>) = SavedCalculationEntity(projectId = 1, calculatorKey = key, title = "t",
        inputsJson = kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.MapSerializer(String.serializer(), String.serializer()), inputs),
        resultSummary = "", createdAt = 0, updatedAt = 0)

    @Test fun theoretical_usesPrimaryResult_forBricks() {
        val bricks = (CalculatorRegistry.byKey("brickwork")!!.calculate(emptyMap()) as CalcOutcome.Success).result.primaryValue.replace(",", "")
        val r = MaterialAudit.theoretical(material("Red bricks", "nos"), listOf(saved("brickwork", emptyMap())))
        assertEquals(BigDecimal(bricks), r!!.first)
    }

    @Test fun theoretical_convertsMetreLengths() {
        val calc = CalculatorRegistry.byKey("brickwork")!!
        val inputs = mapOf("_lengthUnit" to "m", "length" to "10", "height" to "3")
        val expected = (calc.calculate(CalcValues.engineValues(calc, inputs)) as CalcOutcome.Success).result.primaryValue.replace(",", "")
        val asFeet = (calc.calculate(mapOf("length" to "10", "height" to "3")) as CalcOutcome.Success).result.primaryValue.replace(",", "")
        val r = MaterialAudit.theoretical(material("Red bricks", "bricks"), listOf(saved("brickwork", inputs)))
        assertEquals(BigDecimal(expected), r!!.first)
        assertNotEquals(expected, asFeet)
    }
}
