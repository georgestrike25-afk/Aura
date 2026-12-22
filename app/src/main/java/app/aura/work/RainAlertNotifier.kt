package app.aura.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.aura.R
import app.aura.aura
import app.aura.core.time.ClockPatterns
import app.aura.core.weather.RainAlert
import app.aura.core.weather.RainWindow
import app.aura.ui.MainActivity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Aviso de lluvia (Ajustes → «Aviso de lluvia»): después de cada actualización del clima se mira la próxima
 * tanda de lluvia. Si faltan unas 2 h, notifica (una vez por tanda); si falta más, deja programada una
 * revisión justo 2 h antes, que vuelve a pedir el pronóstico por si cambió.
 */
object RainAlertNotifier {
    private const val CHANNEL = "lluvia"
    private const val NOTIFICATION_ID = 4201
    private const val WORK = "aura-rain-alert"
    private const val PREFS = "rain_alert"
    private const val KEY_LAST = "last_start"

    suspend fun check(context: Context) {
        val app = context.applicationContext.aura
        val settings = app.settings.current()
        if (!settings.rainAlert) return cancel(context)
        val snap = app.weather.cached() ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST, 0L).takeIf { it > 0 }
        val now = System.currentTimeMillis() / 1000
        when (val d = RainAlert.decide(snap.data.hourly, now, last)) {
            is RainAlert.Decision.Notify -> {
                val zone = runCatching { ZoneId.of(snap.place.timeZoneId) }.getOrDefault(ZoneId.systemDefault())
                val is24 = ClockPatterns.is24(settings.hourFormat, DateFormat.is24HourFormat(context))
                if (notify(context, d.window, snap.place.name, zone, is24)) prefs.edit().putLong(KEY_LAST, d.window.start).apply()
                WorkManager.getInstance(context).cancelUniqueWork(WORK)
            }
            is RainAlert.Decision.CheckAt -> schedule(context, (d.atSec - now).coerceAtLeast(60))
            RainAlert.Decision.Nothing -> WorkManager.getInstance(context).cancelUniqueWork(WORK)
        }
    }

    /** Revisar ya (al activar el aviso en Ajustes). */
    fun checkSoon(context: Context) = schedule(context, 0)

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    private fun schedule(context: Context, delaySec: Long) {
        val request = OneTimeWorkRequestBuilder<RainAlertWorker>().setInitialDelay(delaySec, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
    }

    /** Texto del aviso (separado para probarlo): título y detalle. */
    fun texts(window: RainWindow, place: String, zone: ZoneId, is24: Boolean): Pair<String, String> {
        val fmt = DateTimeFormatter.ofPattern(if (is24) ClockPatterns.TIME_24 else "h:mm a", Locale.forLanguageTag("es"))
        fun at(sec: Long) = fmt.format(Instant.ofEpochSecond(sec).atZone(zone))
        val amount = if (window.totalMm >= 0.95) "unos ${window.totalMm.roundToInt()} mm" else "poca lluvia"
        // Sin probabilidad (pronóstico fuera del norte de Europa) solo se dicen los mm.
        val chance = if (window.peakProbability > 0) "${window.peakProbability} % · " else ""
        return "Lluvia a las ${at(window.start)} en $place" to "$chance$amount, hasta las ${at(window.end)}"
    }

    /** Muestra el aviso (lo usa [check]; público para la prueba del emulador). */
    fun notify(context: Context, window: RainWindow, place: String, zone: ZoneId, is24: Boolean): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return false
        if (Build.VERSION.SDK_INT >= 26) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Aviso de lluvia", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Unas 2 horas antes de que empiece a llover"
                },
            )
        }
        val open = PendingIntent.getActivity(
            context, NOTIFICATION_ID,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_DESTINATION, "forecast")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val (title, text) = texts(window, place, zone, is24)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rain)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setTimeoutAfter(TimeUnit.HOURS.toMillis(3))
            .build()
        return try {
            manager.notify(NOTIFICATION_ID, notification)
            true
        } catch (e: SecurityException) {
            false
        }
    }
}

/** Revisión programada 2 h antes de la lluvia: trae el pronóstico (si hace falta) y decide. */
class RainAlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { applicationContext.aura.weather.refresh(manual = false) }
        RainAlertNotifier.check(applicationContext)
        return Result.success()
    }
}
