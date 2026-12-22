package app.aura.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import app.aura.CrashLog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aura.BuildConfig
import app.aura.core.metno.MetNorwayWeatherProvider
import app.aura.core.settings.AppSettings
import app.aura.core.settings.LocationMode
import app.aura.core.settings.ThemeMode
import app.aura.core.time.HourFormat
import app.aura.core.units.TemperatureUnit
import app.aura.ui.AuraViewModel
import app.aura.ui.components.AuraCard
import app.aura.ui.components.LabeledRow
import app.aura.ui.components.ScreenHeader
import app.aura.ui.components.SectionTitle
import app.aura.ui.components.Segmented
import app.aura.ui.theme.Aura

@Composable
fun SettingsScreen(viewModel: AuraViewModel, onOpenLocation: () -> Unit, onBack: (() -> Unit)? = null) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Aviso de lluvia: en Android 13+ hace falta el permiso de notificaciones.
    var rainAlertMessage by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
    fun enableRainAlert() {
        rainAlertMessage = null
        viewModel.updateSettings { it.copy(rainAlert = true) }
        app.aura.work.RainAlertNotifier.checkSoon(context)
    }
    val askNotifications = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) enableRainAlert()
        else rainAlertMessage = "Sin permiso de notificaciones Aura no puede avisarte. Activalo en Ajustes del teléfono → Apps → Aura → Notificaciones."
    }
    fun rainAlertOn() {
        val needs = android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (needs) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) else enableRainAlert()
    }
    fun rainAlertOff() {
        rainAlertMessage = null
        viewModel.updateSettings { it.copy(rainAlert = false) }
        app.aura.work.RainAlertNotifier.cancel(context)
    }
    var confirmClear by remember { mutableStateOf(false) }
    val provider = MetNorwayWeatherProvider.INFO

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        ScreenHeader("Ajustes", onBack = onBack)

        SectionTitle("Unidades y hora")
        Segmented(listOf(TemperatureUnit.CELSIUS to "°C", TemperatureUnit.FAHRENHEIT to "°F"), settings.temperatureUnit, { u ->
            viewModel.updateSettings { it.copy(temperatureUnit = u) }
        })
        Spacer(Modifier.height(10.dp))
        Segmented(listOf(HourFormat.SYSTEM to "Sistema", HourFormat.H12 to "12 h", HourFormat.H24 to "24 h"), settings.hourFormat, { f ->
            viewModel.updateSettings { it.copy(hourFormat = f) }
        })

        SectionTitle("Actualización")
        Segmented(
            AppSettings.REFRESH_CHOICES.map { it to if (it < 60) "$it min" else "${it / 60} h" },
            settings.refreshIntervalMinutes,
            { m -> viewModel.updateSettings { it.copy(refreshIntervalMinutes = m) } },
        )
        Text(
            "Android decide el momento exacto según batería y red; el reloj de los widgets no depende de esto.",
            style = MaterialTheme.typography.bodySmall,
            color = Aura.tokens.mutedText,
            modifier = Modifier.padding(top = 6.dp),
        )
        LabeledRow("Solo con Wi-Fi", supporting = "Evita usar datos móviles en segundo plano") {
            Switch(settings.wifiOnly, { v -> viewModel.updateSettings { it.copy(wifiOnly = v) } })
        }

        SectionTitle("Avisos")
        AuraCard(padding = 16) {
            LabeledRow("Aviso de lluvia", supporting = "Te avisa unas 2 h antes de que empiece a llover") {
                Switch(settings.rainAlert, { v -> if (v) rainAlertOn() else rainAlertOff() })
            }
            Text(
                "Una notificación por tanda de lluvia, cuando la probabilidad es del 50 % o más (si no se pudo obtener la " +
                    "probabilidad, cuando se esperan al menos 0,5 mm). Usa la ciudad elegida; " +
                    "Android puede demorarla unos minutos para cuidar la batería.",
                style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText,
            )
            rainAlertMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp)) }
        }

        SectionTitle("Ubicación")
        AuraCard(padding = 16) {
            LabeledRow(
                if (settings.locationMode == LocationMode.DEVICE) "Ubicación del dispositivo" else "Ciudad elegida",
                supporting = settings.activePlace?.name ?: "Sin definir",
            ) { TextButton(onClick = onOpenLocation) { Text("Cambiar") } }
        }

        SectionTitle("Apariencia de la app")
        Segmented(listOf(ThemeMode.SYSTEM to "Sistema", ThemeMode.LIGHT to "Claro", ThemeMode.DARK to "Oscuro"), settings.themeMode, { m ->
            viewModel.updateSettings { it.copy(themeMode = m) }
        })

        SectionTitle("Fuente meteorológica")
        AuraCard(padding = 16) {
            Text(provider.displayName, style = MaterialTheme.typography.titleMedium)
            Text(provider.attribution, style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText)
            Text(provider.termsSummary, style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText)
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(provider.attributionUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text("api.met.no") }
            val chance = app.aura.core.openmeteo.OpenMeteoWeatherProvider.INFO
            Text(
                "Probabilidad de lluvia: ${chance.attribution}, donde MET Norway no la da (fuera del norte de Europa).",
                style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText,
            )
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(chance.attributionUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text("open-meteo.com") }
        }
        Spacer(Modifier.height(10.dp))
        AuraCard(padding = 16) {
            LabeledRow("Observaciones de aeropuertos", supporting = "Lo que se observa ahora en el aeropuerto más cercano (METAR)") {
                Switch(settings.useObservations, { v -> viewModel.updateSettings { it.copy(useObservations = v) } })
            }
            Text(
                "Temperatura, viento y si llueve o hay tormenta, informados cada hora por la estación del aeropuerto " +
                    "(por ejemplo Córdoba Taravella). Se usa si está a menos de 30 km y el dato tiene menos de 2 horas; " +
                    "el pronóstico sigue siendo de MET Norway. Servicio público y gratuito de NOAA, sin clave.",
                style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText,
            )
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aviationweather.gov")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text("aviationweather.gov") }
        }

        SectionTitle("Acerca de Aura")
        AuraCard(padding = 16) { app.aura.update.UpdateSettingsRow() }

        SectionTitle("Privacidad")
        AuraCard(padding = 16) {
            Text(
                "Aura no tiene cuentas, anuncios ni analítica. Guarda tus ajustes y la última respuesta meteorológica solo en este teléfono. " +
                    "Para consultar el tiempo envía a MET Norway (api.met.no) las coordenadas del lugar (redondeadas a ~1 km si usás tu ubicación) " +
                    "y, para buscar ciudades, el texto que escribas al buscador de Android del teléfono " +
                    "y, si las observaciones de aeropuertos están activadas, a aviationweather.gov una zona de unos 35 km alrededor. " +
                    "La ubicación se lee con permiso aproximado y únicamente con la app abierta.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { confirmClear = true }) { Text("Borrar todos los datos de Aura") }
        }

        // Si la app se cerró sola, el error queda guardado acá para copiarlo y mandarlo.
        var crash by remember { mutableStateOf(CrashLog.read(context)) }
        crash?.let { text ->
            SectionTitle("La app se cerró sola")
            AuraCard(padding = 16) {
                Text(text.lineSequence().first(), style = MaterialTheme.typography.bodyMedium)
                Text(
                    text.lineSequence().drop(1).take(3).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText,
                )
                Row {
                    TextButton(onClick = {
                        val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                        clip?.setPrimaryClip(android.content.ClipData.newPlainText("Error de Aura", text))
                    }) { Text("Copiar el error") }
                    TextButton(onClick = { CrashLog.clear(context); crash = null }) { Text("Borrar") }
                }
            }
        }

        SectionTitle("Acerca de")
        AuraCard(padding = 16) {
            Text("Aura ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
            Text("El cielo y el tiempo, a tu manera.", style = MaterialTheme.typography.bodyMedium, color = Aura.tokens.mutedText)
            Spacer(Modifier.height(8.dp))
            Text(
                "Código abierto de terceros: AndroidX y Jetpack Compose (Apache 2.0), Kotlin y kotlinx (Apache 2.0). " +
                    "Iconografía e icono de Aura: diseño propio.",
                style = MaterialTheme.typography.bodySmall,
                color = Aura.tokens.mutedText,
            )
        }
        Spacer(Modifier.height(32.dp))
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("¿Borrar todo?") },
            text = { Text("Se eliminan ajustes, perfiles, ciudades guardadas, configuración de widgets y caché meteorológica.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; viewModel.clearAllData() }) { Text("Borrar") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancelar") } },
        )
    }
}
