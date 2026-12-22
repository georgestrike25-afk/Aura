package app.aura.core

import app.aura.core.weather.HourlyPoint
import app.aura.core.weather.RainAlert
import app.aura.core.weather.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RainAlertTest {
    private val base = 1_700_000_000L - Math.floorMod(1_700_000_000L, 3600L)
    private fun day(vararg wet: Pair<Int, Int>) = (0 until 30).map { i ->
        val pop = wet.firstOrNull { it.first == i }?.second ?: 5
        HourlyPoint(base + i * 3600L, 20.0, 61, true, pop, WeatherCondition.RAIN, precipitationMm = 0.0)
    }

    @Test
    fun `waits until two hours before the rain`() {
        val hours = day(10 to 80, 11 to 70)
        val d = RainAlert.decide(hours, base + 600, null)
        assertTrue(d is RainAlert.Decision.CheckAt)
        assertEquals(base + 8 * 3600, (d as RainAlert.Decision.CheckAt).atSec)
    }

    @Test
    fun `notifies two hours before, once per rain`() {
        val hours = day(10 to 80, 11 to 70)
        val d = RainAlert.decide(hours, base + 8 * 3600 + 60, null)
        assertTrue(d is RainAlert.Decision.Notify)
        val w = (d as RainAlert.Decision.Notify).window
        assertEquals(base + 10 * 3600, w.start)
        assertEquals(base + 12 * 3600, w.end)
        assertEquals(80, w.peakProbability)
        // Ya avisado: aunque el pronóstico corra la lluvia una hora, no repite.
        assertEquals(RainAlert.Decision.Nothing, RainAlert.decide(hours, base + 8 * 3600 + 900, w.start))
        assertEquals(RainAlert.Decision.Nothing, RainAlert.decide(day(11 to 80), base + 9 * 3600, w.start))
    }

    @Test
    fun `a little early still counts, a later rain gets its own alert`() {
        assertTrue(RainAlert.decide(day(10 to 80), base + 8 * 3600 - 600, null) is RainAlert.Decision.Notify)
        // Otra tanda mucho después de la avisada.
        assertTrue(RainAlert.decide(day(20 to 90), base + 18 * 3600, base + 10 * 3600) is RainAlert.Decision.Notify)
    }

    @Test
    fun `below fifty percent or already raining does not alert`() {
        assertEquals(RainAlert.Decision.Nothing, RainAlert.decide(day(10 to 45), base + 8 * 3600, null))
        assertEquals(RainAlert.Decision.Nothing, RainAlert.decide(day(0 to 90, 1 to 90), base + 600, null))
        assertEquals(RainAlert.Decision.Nothing, RainAlert.decide(day(), base, null))
    }

    @Test
    fun `without probabilities it goes by the millimetres`() {
        fun mmDay(vararg wet: Pair<Int, Double>) = (0 until 30).map { i ->
            HourlyPoint(base + i * 3600L, 20.0, 61, true, null, WeatherCondition.RAIN, precipitationMm = wet.firstOrNull { it.first == i }?.second ?: 0.0)
        }
        val d = RainAlert.decide(mmDay(10 to 0.6, 11 to 0.4), base + 8 * 3600, null)
        assertTrue(d is RainAlert.Decision.Notify)
        assertEquals(base + 12 * 3600, (d as RainAlert.Decision.Notify).window.end)
        // Una llovizna de 0,3 mm no avisa.
        assertEquals(RainAlert.Decision.Nothing, RainAlert.decide(mmDay(10 to 0.3), base + 8 * 3600, null))
    }
}
