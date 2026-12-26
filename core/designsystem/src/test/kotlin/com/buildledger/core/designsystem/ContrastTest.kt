package com.buildledger.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class ContrastTest {
    private fun ratio(a: Color, b: Color): Double { val x = a.luminance() + 0.05; val y = b.luminance() + 0.05; return maxOf(x, y).toDouble() / minOf(x, y) }
    private fun check(name: String, c: BlColors, text: Double, tones: Double) {
        for (bg in listOf(c.background, c.surface, c.surfaceElevated)) {
            listOf("onSurface" to c.onSurface, "secondary" to c.onSurfaceSecondary, "muted" to c.onSurfaceMuted).forEach { (n, f) -> val r = ratio(f, bg); assertTrue("$name $n: %.2f".format(r), r >= text) }
            listOf("primary" to c.primary, "success" to c.success, "warning" to c.warning, "error" to c.error).forEach { (n, f) -> val r = ratio(f, bg); assertTrue("$name $n: %.2f".format(r), r >= tones) }
        }
        assertTrue(ratio(c.onPrimary, c.primary) >= 4.5); assertTrue(ratio(c.onSelected, c.selected) >= text); assertTrue("$name lines", ratio(c.border, c.surface) >= if (tones > 4) 3.0 else 1.0)
    }
    /** WCAG AAA for text, AA for coloured text and 3:1 for lines. */
    @Test fun highContrast_reachesWhatItPromises() { check("dark", DarkBlColors.highContrast(), 7.0, 4.5); check("light", LightBlColors.highContrast(), 7.0, 4.5) }
    /** The approved colours: main and secondary text reach AA. */
    @Test fun approvedThemes_textIsReadable() { listOf(DarkBlColors, LightBlColors).forEach { c -> listOf(c.background, c.surface).forEach { bg -> assertTrue(ratio(c.onSurface, bg) >= 7); assertTrue(ratio(c.onSurfaceSecondary, bg) >= 4.5) } } }

    /** The label of the open tab is small text in the same red as its icon, on every tab. */
    @Test fun activeTab_isReadable() { listOf(DarkBlColors, LightBlColors).forEach { c -> assertTrue(ratio(c.activeTab, c.background) >= 4.5); assertTrue(ratio(c.highContrast().activeTab, c.highContrast().background) >= 7) } }
}
