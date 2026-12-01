package app.aura.update

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.aura.ui.theme.Aura
import kotlinx.coroutines.launch
import java.util.Locale

private fun mb(bytes: Long) = String.format(Locale("es", "AR"), "%.1f", bytes / 1_048_576.0)

/** Aviso de abajo: «Hay una versión nueva de Aura» → bajar → instalador de Android. */
@Composable
fun UpdateBanner(modifier: Modifier = Modifier) {
    if (!AppUpdater.enabled) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by AppUpdater.state.collectAsStateWithLifecycle()
    val hidden by AppUpdater.bannerHidden.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { AppUpdater.check(context) }
    }
    val show = when (state) {
        is AppUpdater.State.Available -> !hidden
        is AppUpdater.State.Downloading, is AppUpdater.State.Ready -> true
        else -> false
    }
    if (!show) return
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, Aura.tokens.accent.copy(alpha = 0.35f)), shadowElevation = 8.dp,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            when (val s = state) {
                is AppUpdater.State.Downloading -> {
                    Text("Bajando la versión nueva…", style = MaterialTheme.typography.titleSmall)
                    if (s.total > 0) {
                        LinearProgressIndicator(progress = { s.done / s.total.toFloat() }, color = Aura.tokens.accent, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        Text("${mb(s.done)} de ${mb(s.total)} MB", style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText)
                    } else {
                        LinearProgressIndicator(color = Aura.tokens.accent, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    }
                }
                is AppUpdater.State.Ready -> {
                    Text("La versión nueva está lista", style = MaterialTheme.typography.titleSmall)
                    Text("Si Android te pidió permiso para instalar, activalo y volvé a tocar Instalar.",
                        style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(top = 3.dp, bottom = 8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = { scope.launch { AppUpdater.downloadAndInstall(context) } },
                            colors = ButtonDefaults.buttonColors(containerColor = Aura.tokens.accent, contentColor = Aura.tokens.onAccent)) { Text("Instalar") }
                    }
                }
                else -> {
                    Text("Hay una versión nueva de Aura", style = MaterialTheme.typography.titleSmall)
                    Text("Tus diseños y ajustes no se tocan.", style = MaterialTheme.typography.bodySmall,
                        color = Aura.tokens.mutedText, modifier = Modifier.padding(top = 3.dp, bottom = 8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { AppUpdater.hideBannerToday(context) }) { Text("Después") }
                        Button(onClick = { scope.launch { AppUpdater.downloadAndInstall(context) } },
                            colors = ButtonDefaults.buttonColors(containerColor = Aura.tokens.accent, contentColor = Aura.tokens.onAccent)) { Text("Actualizar") }
                    }
                }
            }
        }
    }
}

/** Fila de Ajustes: versión instalada y «Buscar actualizaciones». */
@Composable
fun UpdateSettingsRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by AppUpdater.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth()) {
        Text("Versión de Aura", style = MaterialTheme.typography.bodyLarge)
        val status = when (val s = state) {
            is AppUpdater.State.Checking -> "Buscando…"
            is AppUpdater.State.UpToDate -> "Estás al día"
            is AppUpdater.State.Available -> "Hay una versión nueva"
            is AppUpdater.State.Downloading -> "Bajando…"
            is AppUpdater.State.Ready -> "Lista para instalar"
            is AppUpdater.State.Failed -> s.message
            else -> if (AppUpdater.enabled) "" else "Versión de prueba (no se actualiza sola)"
        }
        val channel = if (AppUpdater.isTestChannel) " · Canal de prueba" else ""
        Text("Compilación ${AppUpdater.installedBuild}$channel" + if (status.isNotEmpty()) " · $status" else "",
            style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        if (AppUpdater.enabled) {
            val available = state is AppUpdater.State.Available || state is AppUpdater.State.Ready
            Button(
                onClick = { scope.launch { if (available) AppUpdater.downloadAndInstall(context) else AppUpdater.check(context, force = true) } },
                enabled = state !is AppUpdater.State.Checking && state !is AppUpdater.State.Downloading,
                colors = ButtonDefaults.buttonColors(containerColor = Aura.tokens.accent, contentColor = Aura.tokens.onAccent),
            ) { Text(if (available) "Actualizar" else "Buscar actualizaciones") }
        }
    }
}
