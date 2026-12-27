package com.buildledger.core.designsystem

import androidx.compose.ui.text.TextStyle
import com.buildledger.core.designsystem.SmallPhone.on
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Text on phones smaller than the ones the designs were drawn for. */
class SmallPhoneTest {
    private val design = BlTypography()
    private fun BlTypography.styles() = listOf(displayLg, displayLgMobile, displayMd, displayMdMobile, headlineLg, headlineMd, headlineSm, titleMd, titleSm, bodyLg, bodyMd, bodySm, labelLg, labelMd, labelSm, monoMd, monoSm)
    /** The size a style really has on a screen [width] dp wide, with Android's usual text size. */
    private fun TextStyle.at(width: Int) = fontSize.value * SmallPhone.all(SmallPhone.part(width))
    private fun on(width: Int) = design.on(SmallPhone.part(width))

    @Test fun phonesAsDesigned_andLargerOnes_keepEverySize() {
        for (width in listOf(390, 393, 412, 448, 600, 840, 1280)) { assertEquals(1f, SmallPhone.all(SmallPhone.part(width)), 0f); assertSame(design, on(width)) }
    }

    @Test fun headingsAndAmounts_takeNoMoreOfASmallScreenThanDesigned() {
        for (width in listOf(320, 344, 360, 375)) { val t = on(width)
            for ((small, usual) in listOf(t.displayLg to design.displayLg, t.displayLgMobile to design.displayLgMobile, t.displayMd to design.displayMd, t.headlineLg to design.headlineLg))
                assertEquals("$width", usual.fontSize.value / 390, small.at(width) / width, 0.0002f)
        }
    }

    @Test fun smallText_staysReadable() {
        for (width in 240..390) for (s in on(width).styles()) assertTrue("${s.fontSize} on $width dp: ${s.at(width)}", s.at(width) >= 10.9f)
    }

    /** The order of importance is that of the design: what is larger there is never smaller on a small phone, and no text grows. */
    @Test fun theOrderOfSizes_stays() {
        for (width in listOf(320, 344, 360, 375, 384)) { val t = on(width).styles()
            t.zip(design.styles()).forEach { (small, usual) -> assertTrue(small.at(width) < usual.fontSize.value); assertEquals(usual.lineHeight.value / usual.fontSize.value, small.lineHeight.value / small.fontSize.value, 0.001f) }
            val order = design.styles().indices.sortedBy { design.styles()[it].fontSize.value }
            order.zipWithNext { a, b -> assertTrue("$width: ${t[a].fontSize} and ${t[b].fontSize}", t[a].fontSize.value <= t[b].fontSize.value + 0.001f) }
        }
    }
}
