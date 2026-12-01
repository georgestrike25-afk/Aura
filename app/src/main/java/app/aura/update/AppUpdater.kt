package app.aura.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.aura.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * Actualizador de Aura sin tienda: compara la compilación instalada con la publicada en la versión
 * «aura-latest» de GitHub, baja el APK nuevo y abre el instalador de Android (un toque en «Actualizar»).
 * Android exige ese toque en las apps instaladas a mano; la firma tiene que ser la misma (la de Aura).
 */
object AppUpdater {
    private val release: String get() = "https://github.com/georgestrike25-afk/Aura/releases/download/${BuildConfig.AURA_UPDATE_TAG}/"
    private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L
    private const val TEST_CHECK_EVERY_MS = 60_000L

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val build: String) : State
        data class Downloading(val done: Long, val total: Long) : State
        data class Ready(val file: File) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** El aviso de abajo: se oculta con «Después» hasta el día siguiente. */
    private val _bannerHidden = MutableStateFlow(false)
    val bannerHidden: StateFlow<Boolean> = _bannerHidden.asStateFlow()

    val installedBuild: String get() = BuildConfig.AURA_BUILD.take(7)
    /** La estable y la prueba buscan releases de su propio canal. */
    val enabled: Boolean get() = BuildConfig.AURA_UPDATES && !BuildConfig.DEBUG && BuildConfig.AURA_BUILD != "dev"
    val isTestChannel: Boolean get() = BuildConfig.AURA_UPDATE_TAG == "aura-signature-studio-test"

    private fun prefs(context: Context) = context.getSharedPreferences(
        if (isTestChannel) "aura_update_signature_studio_test" else "aura_update", Context.MODE_PRIVATE,
    )

    /** Busca una versión nueva (como mucho cada 6 h, salvo [force]). */
    suspend fun check(context: Context, force: Boolean = false) {
        if (!enabled) return
        val p = prefs(context)
        _bannerHidden.value = p.getString("hidden_day", null) == LocalDate.now().toString()
        val busy = _state.value is State.Checking || _state.value is State.Downloading || _state.value is State.Ready
        if (busy) return
        val interval = if (isTestChannel) TEST_CHECK_EVERY_MS else CHECK_EVERY_MS
        if (!force && System.currentTimeMillis() - p.getLong("last_check", 0) < interval) {
            p.getString("available", null)?.takeIf { it != BuildConfig.AURA_BUILD }?.let { _state.value = State.Available(it) }
            return
        }
        _state.value = State.Checking
        try {
            val latest = withContext(Dispatchers.IO) {
                runCatching { String(get(release + "aura-version.txt?t=" + System.currentTimeMillis()), Charsets.UTF_8).trim() }
                    .getOrNull()?.takeIf { it.matches(Regex("[0-9a-f]{12}")) }
            }
            p.edit().putLong("last_check", System.currentTimeMillis()).putString("available", latest).apply()
            _state.value = when {
                latest.isNullOrBlank() -> if (force) State.Failed("No se pudo revisar. Fijate la conexión.") else State.Idle
                latest != BuildConfig.AURA_BUILD -> State.Available(latest)
                else -> State.UpToDate
            }
        } finally {
            if (_state.value is State.Checking) _state.value = State.Idle
        }
    }

    fun hideBannerToday(context: Context) {
        prefs(context).edit().putString("hidden_day", LocalDate.now().toString()).apply()
        _bannerHidden.value = true
    }

    /** Baja el APK nuevo y, cuando termina, abre el instalador. */
    suspend fun downloadAndInstall(context: Context) {
        val current = _state.value
        if (current is State.Ready && current.file.exists()) return install(context, current.file)
        if (current is State.Downloading) return
        _state.value = State.Downloading(0, 0)
        val file = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
                val out = File(dir, "Aura.apk")
                val conn = open(release + "Aura.apk?t=" + System.currentTimeMillis())
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            done += n
                            _state.value = State.Downloading(done, total)
                        }
                    }
                }
                check(out.length() > 1_000_000) { "descarga incompleta" }
                out
            }.getOrNull()
        }
        if (file == null) {
            _state.value = State.Failed("No se pudo bajar la actualización. Probá de nuevo.")
            return
        }
        _state.value = State.Ready(file)
        install(context, file)
    }

    private fun install(context: Context, file: File) {
        // La primera vez Android pide permitir que Aura instale apps (un interruptor, una sola vez).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Aura")
        }

    private fun get(url: String): ByteArray = open(url).let { c ->
        try {
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }
}
