package app.aura.studio.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aura.R
import app.aura.aura
import app.aura.core.studio.StudioProject
import androidx.compose.material3.OutlinedButton
import app.aura.ui.components.ScreenHeader
import app.aura.ui.components.SectionTitle
import app.aura.ui.theme.Aura
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun StudioHomeScreen(viewModel: StudioViewModel, onOpen: (String) -> Unit, onAutoDesign: (String) -> Unit) {
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val activeId by viewModel.activeId.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(message) {
        message?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
            viewModel.consumeMessage()
        }
    }
    // Selector oficial de fotos: sin permisos de almacenamiento, solo la imagen elegida.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.createFromPhoto(uri, onAutoDesign)
    }
    val ratio = viewModel.screen.width / viewModel.screen.height.toFloat()
    ClipboardShareEffect(viewModel)

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 150.dp), // celular: 2 columnas; acostado o tablet: más y más chicas
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                ScreenHeader("Aura Studio")
                Text("Fondos con reloj 3D, hechos con tus fotos. Todo se procesa en el teléfono.", style = MaterialTheme.typography.bodyMedium, color = Aura.tokens.mutedText)
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    enabled = busy == null,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Aura.tokens.accent, contentColor = Aura.tokens.onAccent),
                ) {
                    if (busy != null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Aura.tokens.onAccent)
                    else Icon(painterResource(R.drawable.ic_ui_add), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(busy ?: "Diseñar desde una foto")
                }
                var receiving by remember { mutableStateOf(false) }
                if (receiving) ReceiveDesignDialog(viewModel) { receiving = false }
                OutlinedButton(
                    onClick = { receiving = true }, enabled = busy == null,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_ui_qr), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Recibir diseño")
                }
                if (projects.size >= 2) RotationCard(viewModel)
                if (projects.isNotEmpty()) SectionTitle("Tus diseños")
            }
        }
        if (projects.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "Elegí una foto: Aura detecta el sujeto principal para que quede delante del reloj, y podés ajustar todo después.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Aura.tokens.mutedText,
                    modifier = Modifier.padding(top = 20.dp),
                )
            }
        }
        items(projects, key = { it.id }) { p ->
            ProjectTile(p, active = p.id == activeId, ratio = ratio, viewModel = viewModel, onOpen = { onOpen(p.id) })
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ProjectTile(p: StudioProject, active: Boolean, ratio: Float, viewModel: StudioViewModel, onOpen: () -> Unit) {
    val context = LocalContext.current
    var thumb by remember(p.id, p.updatedAt) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(p.id, p.updatedAt) {
        thumb = withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(context.aura.studio.thumbFile(p.id).path)?.asImageBitmap()
        }
    }
    var menu by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    if (sharing) ShareDesignDialog(viewModel, p) { sharing = false }
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (active) Modifier.border(2.dp, Aura.tokens.accent, shape) else Modifier)
            .clickable(onClick = onOpen),
    ) {
        thumb?.let { Image(it, contentDescription = p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        // Compartir a la vista en cada diseño (antes solo estaba dentro del editor).
        Surface(
            color = Color(0x88000000), shape = androidx.compose.foundation.shape.CircleShape,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(36.dp).clickable { sharing = true },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_ui_share), contentDescription = "Compartir «${p.name}»", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        if (p.shared) {
            Surface(color = Color(0x99000000), shape = RoundedCornerShape(10.dp), modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                Text("Compartido", color = Aura.tokens.accent, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }
        }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000))))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(p.name, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.weight(1f))
            if (active) {
                Surface(color = Aura.tokens.accent, shape = RoundedCornerShape(6.dp)) {
                    Text("Activo", color = Aura.tokens.onAccent, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                }
            }
            Box {
                Text("⋮", color = Color.White, modifier = Modifier.clickable { menu = true }.padding(horizontal = 8.dp))
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Abrir") }, onClick = { menu = false; onOpen() })
                    DropdownMenuItem(text = { Text("Compartir") }, onClick = { menu = false; sharing = true })
                    DropdownMenuItem(text = { Text("Duplicar") }, onClick = { menu = false; viewModel.duplicate(p.id) })
                    DropdownMenuItem(text = { Text("Usar en el fondo animado") }, onClick = { menu = false; viewModel.setActive(p.id) })
                    DropdownMenuItem(text = { Text("Eliminar") }, onClick = { menu = false; viewModel.delete(p.id) })
                }
            }
        }
    }
}

/** Modo aleatorio: el fondo animado va cambiando entre tus diseños. */
@Composable
private fun RotationCard(viewModel: StudioViewModel) {
    val mode by viewModel.rotation.collectAsStateWithLifecycle()
    var liveActive by remember { mutableStateOf(viewModel.liveWallpaperActive()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        liveActive = viewModel.liveWallpaperActive()
    }
    // Una sola fila compacta: «Modo aleatorio · Apagado ▾»; las opciones se abren al tocarla.
    var open by remember { mutableStateOf(false) }
    Spacer(Modifier.height(10.dp))
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .clickable { open = true }.padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Modo aleatorio", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Box {
                Text("${mode.label}  ▾", style = MaterialTheme.typography.labelLarge, color = Aura.tokens.accent)
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    app.aura.core.studio.WallpaperRotation.Mode.entries.forEach { m ->
                        DropdownMenuItem(
                            text = { Text((if (m == mode) "✓ " else "") + m.label) },
                            onClick = { open = false; viewModel.setRotation(m) },
                        )
                    }
                }
            }
        }
        if (mode != app.aura.core.studio.WallpaperRotation.Mode.OFF && !liveActive) {
            androidx.compose.material3.TextButton(
                onClick = { runCatching { launcher.launch(viewModel.liveWallpaperIntent()) } },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            ) { Text("Funciona con el fondo animado · Ponerlo") }
        }
    }
}
