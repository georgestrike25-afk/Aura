package app.aura.core

import app.aura.core.studio.ArtisticClock
import app.aura.core.studio.ClockColoring
import app.aura.core.studio.ClockColors
import app.aura.core.studio.ClockDesign
import app.aura.core.studio.ClockMaterial
import app.aura.core.studio.ColorMode
import app.aura.core.studio.DigitSlot
import app.aura.core.studio.DigitStyle
import kotlin.random.Random
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class ClockColorsTest {
    private val original = ClockDesign(
        customFont = "clock_avant", size = 0.33f, centerY = 0.2f, material = ClockMaterial.METAL, lightX = 0.7f, lightY = 0.4f,
        chameleon = 40, artistic = ArtisticClock(enabled = true, digits = mapOf(DigitSlot.HOUR_TENS to DigitStyle(color = 0xFF00FF00.toInt()))),
    )
    private val gold = 0xFFD9AD6C.toInt()
    private val rose = 0xFFF2A7B8.toInt()

    @Test
    fun originalKeepsTheDesign() {
        assertEquals(original, ClockColors.apply(original, ClockColoring()))
    }

    @Test
    fun singleColorKeepsFontPlaceAndLight() {
        val d = ClockColors.apply(original, ClockColoring(ColorMode.SINGLE, gold))
        assertEquals(gold, d.color)
        assertEquals(gold, d.accentColor) // el metal se tiñe del mismo color
        assertEquals(0, d.chameleon)
        assertNull(d.artistic.style(DigitSlot.HOUR_TENS).color)
        assertEquals(original.customFont, d.customFont)
        assertEquals(original.size, d.size)
        assertEquals(original.centerY, d.centerY)
        assertEquals(original.lightX, d.lightX)
        assertEquals(original.material, d.material)
    }

    @Test
    fun combinedAndGradient() {
        val c = ClockColors.apply(original, ClockColoring(ColorMode.COMBINED, gold, rose))
        assertEquals(gold, c.color)
        assertEquals(rose, c.minutesColor)
        assertNull(c.gradientColor)
        val g = ClockColors.apply(original, ClockColoring(ColorMode.GRADIENT, gold, rose, 45))
        assertEquals(rose, g.gradientColor)
        assertEquals(45, g.gradientAngle)
        assertNull(g.minutesColor)
        assertEquals(ColorMode.GRADIENT, ClockColors.modeOf(g))
        // Volver a un color quita el degradé (siempre se parte del original).
        assertNull(ClockColors.apply(g, ClockColoring(ColorMode.SINGLE, gold)).gradientColor)
    }

    @Test
    fun materialChangeOnlyWhenChosen() {
        val neon = ClockColors.apply(original, ClockColoring(material = ClockMaterial.NEON))
        assertEquals(ClockMaterial.NEON, neon.material)
        assertEquals(original.customFont, neon.customFont)
        assertEquals(original, ClockColors.apply(original, ClockColoring(material = ClockMaterial.METAL)))
    }

    @Test
    fun paletteFindsTheMainColorsOfThePhoto() {
        val orange = 0xFFE08040.toInt()
        val blue = 0xFF2050A0.toInt()
        val px = IntArray(1000) { if (it < 600) orange else if (it < 950) blue else 0xFF808080.toInt() }
        val pal = ClockColors.palette(px)
        assertTrue(pal.size >= 2)
        assertTrue(pal.map { Integer.toHexString(it) }.toString(), pal.take(2).any { it.close(orange) } && pal.take(2).any { it.close(blue) })
    }

    @Test
    fun surpriseChangesSomething() {
        val photo = listOf(0xFFE08040.toInt(), 0xFF2050A0.toInt())
        val a = ClockColors.surprise(photo, Random(1))
        assertNotEquals(ColorMode.ORIGINAL, a.mode)
        assertNotEquals(a, ClockColors.surprise(photo, Random(1), a))
    }

    private fun Int.close(other: Int): Boolean =
        listOf(16, 8, 0).all { kotlin.math.abs(((this shr it) and 0xFF) - ((other shr it) and 0xFF)) < 24 }
}
