package app.aura

import android.app.Application
import android.content.Context
import app.aura.core.net.UrlConnectionHttpClient
import app.aura.core.observation.MetarClient
import app.aura.core.metno.MetNorwayWeatherProvider
import app.aura.data.AndroidPlaceSearch
import app.aura.data.LocationRepository
import app.aura.data.SettingsRepository
import app.aura.data.WeatherRepository
import app.aura.studio.data.ProjectRepository
import app.aura.widget.WidgetUpdater
import app.aura.work.RefreshScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AuraApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        container = AppContainer(this)
        container.appScope.launch {
            RefreshScheduler.schedule(this@AuraApp, container.settings.current(), replace = false)
        }
    }
}

/** Contenedor de dependencias manual: la app es pequeña y no justifica un framework de DI. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = UrlConnectionHttpClient(userAgent = "Aura/${BuildConfig.VERSION_NAME} (Android; github.com/georgestrike25-afk/Aura)")

    // MET Norway pide identificar la app en el User-Agent (nombre y una dirección de contacto).
    // La probabilidad de lluvia la suma Open-Meteo donde MET Norway no la da (fuera del norte de Europa).
    val weatherProvider = app.aura.core.weather.WithRainChance(MetNorwayWeatherProvider(http), app.aura.core.openmeteo.OpenMeteoWeatherProvider(http))
    val placeSearch = AndroidPlaceSearch(context)
    val settings = SettingsRepository(context)
    val weather = WeatherRepository(context, weatherProvider, settings, MetarClient(http))
    val location = LocationRepository(context)
    val widgets = WidgetUpdater(context, settings, weather)
    val studio = ProjectRepository(context)
}

/**
 * Si la app se cierra sola, guarda el error (solo en el teléfono, no se manda a ningún lado) para poder
 * verlo y copiarlo desde Ajustes → Acerca de.
 */
object CrashLog {
    private const val FILE = "ultimo_cierre.txt"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val text = buildString {
                    append("Aura ").append(BuildConfig.VERSION_NAME).append(" · ")
                    append(java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date()))
                    append(" · Android ").append(android.os.Build.VERSION.RELEASE).append(" · ").append(android.os.Build.MODEL)
                    append(" · hilo ").append(thread.name).append('\n')
                    append(android.util.Log.getStackTraceString(error))
                }
                java.io.File(app.filesDir, FILE).writeText(text.take(60_000))
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String? = runCatching { java.io.File(context.filesDir, FILE).takeIf { it.exists() }?.readText() }.getOrNull()

    fun clear(context: Context) { runCatching { java.io.File(context.filesDir, FILE).delete() } }
}

val Context.aura: AppContainer get() = (applicationContext as AuraApp).container
