package app.aura.core.weather

/**
 * Aviso de lluvia: unas 2 horas antes de que empiece una tanda de lluvia probable (≥ 50 %, o ≥ 0,5 mm donde el pronóstico no da probabilidad), una sola vez
 * por tanda. Lógica pura: la app decide con esto si avisa ya o cuándo volver a mirar.
 */
object RainAlert {
    const val LEAD_SEC = 2 * 3600L
    const val MIN_PROBABILITY = 50

    /** Sin probabilidad en el pronóstico: lluvia total prevista en la tanda para avisar. */
    const val MIN_MM = 0.5

    /** Margen: si falta un poco más de 2 h al revisar, igual se avisa (WorkManager no es exacto). */
    private const val EARLY_SLACK_SEC = 15 * 60L

    /** Dos tandas que empiezan a menos de esto se toman como la misma (el pronóstico se corre de hora). */
    private const val SAME_WINDOW_SEC = 3 * 3600L

    sealed interface Decision {
        /** Avisar ahora de esta tanda. */
        data class Notify(val window: RainWindow) : Decision
        /** Volver a mirar en [atSec] (2 h antes del comienzo). */
        data class CheckAt(val atSec: Long, val window: RainWindow) : Decision
        /** No hay lluvia probable o ya se avisó. */
        data object Nothing : Decision
    }

    fun decide(hourly: List<HourlyPoint>, nowSec: Long, lastNotifiedStart: Long?): Decision {
        // MET Norway da la probabilidad solo en el norte de Europa: en el resto (Argentina) se avisa por los mm previstos.
        val byMm = hourly.none { it.precipitationProbability != null }
        val window = if (byMm) {
            WeatherInsights.nextRain(hourly, nowSec, horizonHours = 24, threshold = 101)?.takeIf { it.totalMm >= MIN_MM }
        } else {
            WeatherInsights.nextRain(hourly, nowSec, horizonHours = 24, threshold = MIN_PROBABILITY)?.takeIf { it.peakProbability >= MIN_PROBABILITY }
        } ?: return Decision.Nothing
        // Ya está lloviendo (o empieza en esta misma hora): avisar ahora no sirve de nada.
        if (window.start <= nowSec) return Decision.Nothing
        if (lastNotifiedStart != null && kotlin.math.abs(window.start - lastNotifiedStart) < SAME_WINDOW_SEC) return Decision.Nothing
        val alertAt = window.start - LEAD_SEC
        return if (nowSec >= alertAt - EARLY_SLACK_SEC) Decision.Notify(window) else Decision.CheckAt(alertAt, window)
    }
}
