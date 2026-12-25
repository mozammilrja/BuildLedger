package com.buildledger.core.calculations

import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Test

class ServicesConvertersTest {
    /** CFT = (L_ft × W_in × T_in) / 144: 126 × 5 × 3 / 144 = 13.125 → 13.13 CFT × ₹3,200 = ₹42,016; holdfasts 36 × ₹80. */
    @Test fun woodworkCft() {
        val r = run(WoodworkCftCalculator)
        r.assertPrimary("13.13", "CFT")
        assertEquals("6 door frames (chaukhat)", r.caption)
        assertEquals("₹42,016", r.value("Timber cost (@ ₹3,200)"))
        assertEquals("₹2,880", r.value("Holdfasts (36 nos)"))
        assertEquals(Money.rupees(44_896), r.cost)
        run(WoodworkCftCalculator, "length" to "10", "width" to "4", "thickness" to "2.5").assertPrimary("0.69", "CFT") // 100/144
    }

    @Test fun doorWindow() {
        val r = run(DoorWindowCalculator)
        r.assertPrimary("287", "sq ft")
        assertEquals("147 sq ft doors + 140 sq ft UPVC", r.caption)
        assertEquals("₹35,280", r.value("Flush doors"))
        assertEquals("₹72,800", r.value("UPVC windows"))
        assertEquals("₹19,500", r.value("Hardware sets (13)"))
        assertEquals("Enter at least one door or window", errors(DoorWindowCalculator, "doors" to "0", "windows" to "0")["_"])
    }

    /** CPVC 3 × 9 + 5 = 32, SWR 3 × 8 + 6 = 30 → 62 × 3 m = 186 m; (32 × 420 + 30 × 650) × 1.4 = ₹46,116. */
    @Test fun plumbing() {
        val r = run(PlumbingPipeCalculator)
        r.assertPrimary("186", "m")
        assertEquals("62 pipes (CPVC + SWR 110 mm)", r.caption)
        assertEquals("32 nos", r.value("CPVC"))
        assertEquals("30 nos", r.value("SWR"))
        assertEquals("₹46,116", r.value("Est. pipe & fittings"))
    }

    /** 8 × 6 × 5.5 = 264 CFT × 28.316846592 = 7,475.65 L; 1,974.86 US gal; 11 days for 5 × 135 L. */
    @Test fun waterTank() {
        val r = run(WaterTankCalculator)
        r.assertPrimary("7,476", "L")
        assertEquals("264 CFT • ~1,975 US gallons", r.caption)
        assertEquals("154 sq ft", r.value("Brickwork / RCC wall"))
        assertEquals("11 days", r.value("Daily 5-person supply"))
        assertEquals("1,500 L", r.value("Overhead tank rec."))
    }

    @Test fun electricalWire() {
        val r = run(ElectricalWireCalculator)
        r.assertPrimary("14", "coils")
        assertEquals("1,230 m wire • 90 m coils", r.caption)
        assertEquals("6 coils", r.value("1.5 sq mm"))
        assertEquals("5 coils", r.value("2.5 sq mm"))
        assertEquals("3 coils", r.value("4.0 sq mm"))
        assertEquals("1 coil", run(ElectricalWireCalculator, "rooms" to "1", "powerPoints" to "0").value("1.5 sq mm"))
    }

    /** 1,150 ÷ 0.8 = 1,437.5 → 1,500 VA; 4,600 Wh ÷ 19.2 = 239.6 Ah → 2 strings × 2 = 4 batteries; solar 1.23 → 1.5 kW. */
    @Test fun inverter() {
        val r = run(InverterLoadCalculator)
        r.assertPrimary("1,500", "VA")
        assertEquals("24 V bank: 4 × 12 V 150 Ah batteries", r.caption)
        assertEquals("239.6 Ah at 24 V", r.value("Battery capacity needed"))
        assertEquals("1.5 kW", r.value("Recommended solar"))
        assertEquals(1, run(InverterLoadCalculator, "load" to "20000").warnings.size)
    }

    /** Matches design 141: 260.96 m², 312.11 gaj, 0.0645 acre, 2.58 guntha, 6.45 cent. */
    @Test fun areaConverter() {
        val r = run(AreaConverterCalculator)
        r.assertPrimary("260.96", "m²")
        assertEquals("312.11 gaj • 0.0645 acre", r.caption)
        assertEquals("2.58 / 6.45", r.value("Guntha / cent"))
        assertEquals("0.0261 ha", r.value("Hectare"))
        val back = run(AreaConverterCalculator, "value" to "1", "from" to "ACRE")
        assertEquals("43,560 sq ft", back.value("Square feet"))
        assertEquals("40 guntha", back.value("Guntha"))
    }

    /** Matches design 142: 215 CFT = 2.15 brass = 6.09 m³ = 6,088 L. */
    @Test fun volumeConverter() {
        val r = run(VolumeConverterCalculator)
        r.assertPrimary("2.15", "Brass")
        assertEquals("6.09 m³ • 6,088 litres", r.caption)
        assertEquals("3 trips", r.value("Tractor trips"))
        run(VolumeConverterCalculator, "value" to "3", "from" to "BRASS").assertPrimary("300", "CFT")
    }

    /** Matches design 143: 10'6" = 3.20 m, 10.50 ft, 3,200 mm, 126 in, 1,008 soot. */
    @Test fun lengthConverter() {
        val r = run(LengthConverterCalculator)
        r.assertPrimary("3.20", "m")
        assertEquals("10.50 decimal ft • 3,200 mm", r.caption)
        assertEquals("126 in", r.value("Inches"))
        assertEquals("1,008 soot", r.value("Soot"))
        assertEquals("320.04 cm", r.value("Centimetres"))
        assertEquals("3.5 yd", r.value("Yards"))
        assertEquals("Inches must be less than 12", errors(LengthConverterCalculator, "inches" to "12")["inches"])
        assertEquals("Enter a length more than 0", errors(LengthConverterCalculator, "feet" to "0", "inches" to "0")["_"])
    }
}
