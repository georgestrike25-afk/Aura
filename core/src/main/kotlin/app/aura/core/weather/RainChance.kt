package app.aura.core.weather

/**
 * Pronóstico de [primary] (MET Norway) con la probabilidad de lluvia de [extra] (Open-Meteo) donde el primero
 * no la da: MET Norway solo la publica para el norte de Europa. Si [extra] falla, queda el pronóstico sin %.
 */
class WithRainChance(
    private val primary: WeatherProvider,
    private val extra: WeatherProvider,
) : WeatherProvider {
    override val info: ProviderInfo get() = primary.info

    override suspend fun fetch(coordinates: Coordinates, timeZoneId: String?): WeatherData {
        val data = primary.fetch(coordinates, timeZoneId)
        if (!RainChance.missing(data)) return data
        val chance = try {
            extra.fetch(coordinates, timeZoneId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return data // sin conexión o respuesta rara: el pronóstico sigue, sin %
        }
        return RainChance.merge(data, chance)
    }
}

object RainChance {
    fun missing(data: WeatherData): Boolean = data.hourly.none { it.precipitationProbability != null }

    /** Copia en [data] las probabilidades de [chance] (por hora y por día); lo demás no se toca. */
    fun merge(data: WeatherData, chance: WeatherData): WeatherData {
        val byHour = chance.hourly.mapNotNull { h -> h.precipitationProbability?.let { hourOf(h.time) to it } }.toMap()
        val byDay = chance.daily.mapNotNull { d -> d.precipitationProbabilityMax?.let { d.date to it } }.toMap()
        val hourly = data.hourly.map { h -> if (h.precipitationProbability != null) h else h.copy(precipitationProbability = byHour[hourOf(h.time)]) }
        val daily = data.daily.map { d -> if (d.precipitationProbabilityMax != null) d else d.copy(precipitationProbabilityMax = byDay[d.date]) }
        val current = data.current.let { c -> if (c.precipitationProbability != null) c else c.copy(precipitationProbability = byHour[hourOf(c.time)]) }
        return data.copy(current = current, hourly = hourly, daily = daily)
    }

    private fun hourOf(sec: Long) = sec - Math.floorMod(sec, 3600L)
}
