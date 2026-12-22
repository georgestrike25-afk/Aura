package app.aura.core

import app.aura.core.weather.Coordinates
import app.aura.core.weather.CurrentConditions
import app.aura.core.weather.DailyPoint
import app.aura.core.weather.HourlyPoint
import app.aura.core.weather.ProviderInfo
import app.aura.core.weather.RainChance
import app.aura.core.weather.WeatherCondition
import app.aura.core.weather.WeatherData
import app.aura.core.weather.WeatherProvider
import app.aura.core.weather.WeatherProviderException
import app.aura.core.weather.WithRainChance
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class RainChanceTest {
    private val base = 1_700_000_000L - Math.floorMod(1_700_000_000L, 3600L)
    private fun data(pops: List<Int?>, mm: Double = 0.4, dayPop: Int? = null) = WeatherData(
        current = CurrentConditions(base + 600, 30.0, weatherCode = 3, isDay = true, condition = WeatherCondition.CLOUDY),
        hourly = pops.mapIndexed { i, p -> HourlyPoint(base + i * 3600L, 30.0, 3, true, p, WeatherCondition.CLOUDY, precipitationMm = mm) },
        daily = listOf(DailyPoint("2023-11-14", 34.0, 22.0, 3, dayPop, condition = WeatherCondition.CLOUDY, precipitationSumMm = 1.0)),
    )

    private class Fake(val result: () -> WeatherData) : WeatherProvider {
        override val info = ProviderInfo("fake", "Fake", "", "", "")
        var calls = 0
        override suspend fun fetch(coordinates: Coordinates, timeZoneId: String?): WeatherData { calls++; return result() }
    }

    @Test
    fun `adds the chance of rain and keeps the millimetres`() {
        val merged = RainChance.merge(data(listOf(null, null, null)), data(listOf(10, 60, 70), mm = 9.9, dayPop = 70))
        assertEquals(listOf(10, 60, 70), merged.hourly.map { it.precipitationProbability })
        assertEquals(listOf(0.4, 0.4, 0.4), merged.hourly.map { it.precipitationMm })
        assertEquals(70, merged.daily.single().precipitationProbabilityMax)
        assertEquals(1.0, merged.daily.single().precipitationSumMm!!, 0.0)
        assertEquals(10, merged.current.precipitationProbability)
    }

    @Test
    fun `only asks the second service when the first has no chance, and survives its failure`() = runBlocking {
        val withPop = Fake { data(listOf(20, 30)) }
        val extra = Fake { data(listOf(90, 90)) }
        assertEquals(listOf(20, 30), WithRainChance(withPop, extra).fetch(Coordinates(-31.4, -64.2), null).hourly.map { it.precipitationProbability })
        assertEquals(0, extra.calls)
        val plain = data(listOf(null, null))
        val broken = Fake { throw WeatherProviderException("sin conexión") }
        val result = WithRainChance(Fake { plain }, broken).fetch(Coordinates(-31.4, -64.2), null)
        assertSame(plain, result)
        assertNull(result.hourly.first().precipitationProbability)
    }
}
