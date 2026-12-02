package app.aura.signature

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aura.core.signature.GalleryCollection
import app.aura.core.signature.GalleryWork
import app.aura.core.signature.Signature
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.remember
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.graphics.BitmapFactory
import app.aura.studio.wallpaper.WallpaperApplier
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.core.view.WindowCompat
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.SideEffect
import android.view.WindowManager
import android.view.Gravity
import android.os.Build
import androidx.compose.ui.window.DialogProperties
import app.aura.core.signature.SignatureWork
import app.aura.ui.theme.Aura
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.CancellationException
import app.aura.core.signature.SignatureSection

private fun GalleryWork.imageKey(section: SignatureSection, small: Boolean): String =
    base + (if (small) work.thumb else work.image) + if (section == SignatureSection.CLOCK) {
        ":clock:${work.preset().hashCode()}:${work.mask}"
    } else ""

enum class SignatureOpenAction { EDIT, APPLY, AMBIENT }

class SignatureViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SignatureRepository(app)

    private val _catalog = MutableStateFlow(repo.cached())
    val catalog: StateFlow<List<GalleryCollection>> = _catalog.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    init {
        // Fotos subidas con una clasificación anterior: se vuelven a agrupar y nombrar solas.
        viewModelScope.launch {
            _importing.value = true
            _message.value = "Ordenando tus fotos según su contenido…"
            try {
                if (repo.reclassifyIfNeeded()) {
                    _catalog.value = repo.cached()
                    _message.value = "Tus fotos se volvieron a ordenar según su contenido."
                } else {
                    _message.value = null
                }
            } finally {
                _importing.value = false
            }
        }
    }

    /** Sube fotos del teléfono: se agrupan y nombran según su contenido, sin repetir. */
    fun import(uris: List<Uri>) = viewModelScope.launch {
        if (uris.isEmpty() || _importing.value) return@launch
        _importing.value = true
        try {
            _message.value = "Reconociendo el contenido…"
            val r = repo.importImages(uris)
            _catalog.value = repo.cached()
            _message.value = buildList {
                when (r.added) {
                    0 -> {}
                    1 -> add("Se agregó 1 foto, ordenada según su contenido.")
                    else -> add("Se agregaron ${r.added} fotos, ordenadas según su contenido.")
                }
                if (r.repeated == 1) add("1 ya estaba y no se repitió.")
                if (r.repeated > 1) add("${r.repeated} ya estaban y no se repitieron.")
                if (r.failed > 0) add("${r.failed} no se pudieron leer.")
            }.joinToString(" ").ifBlank { "No se agregó ninguna foto." }
        } finally {
            _importing.value = false
        }
    }

    /** Borra una foto propia; una publicada se quita de la galería de este teléfono. */
    fun delete(gw: GalleryWork) {
        if (gw.base == Signature.LOCAL_BASE) repo.deleteMine(gw.work.id) else repo.hide(gw.work.id)
        _catalog.value = repo.cached()
    }

    /** Borra varias de una vez (las propias del teléfono; las publicadas se quitan de este teléfono). */
    fun deleteMany(works: List<GalleryWork>) {
        works.forEach { gw -> if (gw.base == Signature.LOCAL_BASE) repo.deleteMine(gw.work.id) else repo.hide(gw.work.id) }
        _catalog.value = repo.cached()
    }

    fun exportMine() = viewModelScope.launch {
        if (_importing.value) return@launch
        _importing.value = true
        _message.value = "Guardando tus fotos en la galería…"
        try {
            val n = repo.exportMine()
            _message.value = if (n == 0) "No se pudo guardar ninguna foto." else
                "Se guardaron $n fotos en Imágenes › Aura Signature (una carpeta por grupo). Pasá esa carpeta a la PC, " +
                    "adentro de la carpeta del gestor, y se publican solas."
        } finally {
            _importing.value = false
        }
    }

    fun deleteAllMine() {
        repo.deleteAllMine()
        _catalog.value = repo.cached()
        _message.value = "Se borraron todas tus fotos."
    }

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _opening = MutableStateFlow<String?>(null)
    /** Id de la obra que se está descargando para abrir en Studio. */
    val opening: StateFlow<String?> = _opening.asStateFlow()

    private val _favorites = MutableStateFlow(repo.favorites())
    val favorites = _favorites.asStateFlow()

    fun toggleFavorite(id: String) {
        val updated = _favorites.value.let { if (id in it) it - id else it + id }
        repo.saveFavorites(updated)
        _favorites.value = updated
    }

    val thumbs = mutableStateMapOf<String, ImageBitmap>()
    private val designSlots = Semaphore(2)
    private val requested = mutableSetOf<String>()
    private val designThumbOrder = ArrayDeque<String>()

    fun refresh() = viewModelScope.launch {
        if (_loading.value) return@launch
        _loading.value = true
        try {
            repo.refresh()
                .onSuccess { _catalog.value = it; _error.value = null }
                .onFailure {
                    _catalog.value = repo.cached()
                    _error.value = if (!repo.hasRemoteCache()) "No se pudo descargar la galería. Revisá la conexión." else null
                }
        } finally {
            _loading.value = false
        }
    }

    /** Imágenes del visor (las últimas pocas, para no llenar la memoria). */
    val previews = mutableStateMapOf<String, ImageBitmap>()
    private val previewOrder = ArrayDeque<String>()

    fun loadPreview(work: GalleryWork, section: SignatureSection) {
        val key = work.imageKey(section, small = false)
        if (previews.containsKey(key) || !requested.add("preview:" + key)) return
        viewModelScope.launch {
            try {
                val bmp = loadImage(work, section, small = false) ?: return@launch
                previews[key] = bmp.asImageBitmap()
                previewOrder.addLast(key)
                while (previewOrder.size > 4) previews.remove(previewOrder.removeFirst())
            } finally {
                requested.remove("preview:" + key)
            }
        }
    }

    fun loadThumb(work: GalleryWork, section: SignatureSection) {
        val key = work.imageKey(section, small = true)
        if (thumbs.containsKey(key) || !requested.add("thumb:" + key)) return
        viewModelScope.launch {
            try {
                val bmp = loadImage(work, section, small = true) ?: return@launch
                thumbs[key] = bmp.asImageBitmap()
                if (section == SignatureSection.CLOCK) {
                    designThumbOrder.addLast(key)
                    while (designThumbOrder.size > 36) thumbs.remove(designThumbOrder.removeFirst())
                }
            } finally {
                requested.remove("thumb:" + key)
            }
        }
    }

    private suspend fun loadImage(gw: GalleryWork, section: SignatureSection, small: Boolean): Bitmap? = try {
        if (section == SignatureSection.CLOCK) {
            designSlots.withPermit { repo.renderDesign(gw.base, gw.work, small) }
        } else if (small) repo.thumb(gw.base, gw.work) else repo.preview(gw.base, gw.work)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Descarga la obra completa y la entrega como Uri para crear un proyecto de Studio. */
    private val _note = MutableStateFlow<String?>(null)
    /** Aviso del visor (por ejemplo, «Fondo de bloqueo puesto»). */
    val note: StateFlow<String?> = _note.asStateFlow()

    /** Pone la obra (sin reloj) como fondo de inicio, de bloqueo o de los dos, recortada a la pantalla. */
    fun setAsWallpaper(base: String, w: SignatureWork, target: WallpaperApplier.Target) = viewModelScope.launch {
        if (_opening.value != null) return@launch
        _error.value = null
        _note.value = null
        _opening.value = w.id
        try {
            val f = repo.full(base, w)
            if (f == null) {
                _error.value = "No se pudo descargar «${w.title}»."
                return@launch
            }
            val ctx = getApplication<Application>()
            val screen = WallpaperApplier.screenSize(ctx)
            val bmp = withContext(Dispatchers.Default) { fitToScreen(f, screen.width, screen.height) }
            if (bmp == null) {
                _error.value = "No se pudo leer «${w.title}»."
                return@launch
            }
            val result = WallpaperApplier.applyStatic(ctx, bmp, target)
            if (result == WallpaperApplier.Result.NEEDS_SYSTEM_SETTER) ctx.startActivity(WallpaperApplier.systemSetterIntent(ctx, bmp))
            bmp.recycle()
            _note.value = when (result) {
                WallpaperApplier.Result.NEEDS_SYSTEM_SETTER -> "Elegí «Fondo de pantalla» y después «Pantalla de bloqueo»."
                WallpaperApplier.Result.HOME_ALSO_CHANGED -> "Tu teléfono la puso también en Inicio (no deja elegir solo el bloqueo desde otra app)."
                WallpaperApplier.Result.APPLIED -> when (target) {
                    WallpaperApplier.Target.HOME -> "Listo: «${w.title}» es tu fondo de inicio."
                    WallpaperApplier.Target.LOCK -> "Listo: «${w.title}» es tu fondo de bloqueo."
                    WallpaperApplier.Target.BOTH -> "Listo: «${w.title}» es tu fondo de inicio y de bloqueo."
                }
            }
        } catch (e: Exception) {
            _error.value = "No se pudo poner el fondo: ${e.message ?: "error desconocido"}"
        } finally {
            _opening.value = null
        }
    }

    /** Recorta la imagen al centro con la proporción de la pantalla y la lleva a su resolución exacta. */
    private fun fitToScreen(file: java.io.File, width: Int, height: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) sample *= 2
        val src = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = maxOf(width / src.width.toFloat(), height / src.height.toFloat())
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val m = android.graphics.Matrix().apply {
            postScale(scale, scale)
            postTranslate((width - src.width * scale) / 2f, (height - src.height * scale) / 2f)
        }
        android.graphics.Canvas(out).drawBitmap(src, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        return out
    }

    fun open(base: String, w: SignatureWork, section: SignatureSection, onReady: (Uri, java.io.File?) -> Unit) = viewModelScope.launch {
        if (_opening.value != null) return@launch
        _error.value = null
        _opening.value = w.id
        try {
            val f = repo.full(base, w) ?: error("Foto no disponible")
            val mask = repo.mask(base, w)
            if (section == SignatureSection.CLOCK) {
                check(w.mask == null || mask != null)
                repo.installFonts(base, w)
            }
            onReady(Uri.fromFile(f), mask)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _error.value = "No se pudo abrir «${w.title}». Volvé a intentar con conexión."
        } finally {
            _opening.value = null
        }
    }

}

/**
 * Aura Signature: galería de fondos pensados para el reloj. Junta las obras publicadas (se actualizan
 * solas mientras la pantalla está abierta) con las que la persona sube desde el teléfono. Tocar una obra
 * la abre como proyecto nuevo en Studio.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SignatureScreen(
    onUse: (Uri, SignatureWork, java.io.File?, String, SignatureSection, SignatureOpenAction) -> Unit,
    vm: SignatureViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, vm) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.refresh().join()
                delay(REFRESH_EVERY_MS)
            }
        }
    }
    val published by vm.catalog.collectAsStateWithLifecycle()
    // Lo nuevo primero: una fila «Nuevas» arriba con lo publicado en las últimas dos semanas.
    // Buscador: filtra por el nombre de la obra o de la colección (sin importar mayúsculas ni tildes).
    var query by rememberSaveable { mutableStateOf("") }
    // «Con reloj» abre primero cuando hay diseños publicados; si todavía no hay ninguno, «Solo fondo».
    var chosenSection by rememberSaveable { mutableStateOf<SignatureSection?>(null) }
    val hasDesigns = published.any { col -> col.items.any { SignatureSection.CLOCK.includes(it.work) } }
    val section = chosenSection ?: if (hasDesigns) SignatureSection.CLOCK else SignatureSection.PHOTO
    val catalog = remember(published, query, section) {
        val works = published.map { col -> col.copy(items = col.items.filter { section.includes(it.work) }) }
            .filter { it.items.isNotEmpty() }
        val all = listOfNotNull(Signature.newest(works, java.time.LocalDate.now())) + works
        fun plain(t: String) = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().trim()
        val q = plain(query)
        if (q.isBlank()) all
        else all.mapNotNull { col ->
            val inCol = plain(col.title).contains(q)
            val items = if (inCol) col.items else col.items.filter { plain(it.work.title).contains(q) }
            items.takeIf { it.isNotEmpty() }?.let { col.copy(items = it) }
        }
    }
    val loading by vm.loading.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val opening by vm.opening.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var previewKey by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDeleteAll by rememberSaveable { mutableStateOf(false) }
    // Selección múltiple: mantener apretada una obra para empezar; después cada toque suma o quita.
    var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
    var confirmDeleteSelected by rememberSaveable { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    fun toggle(key: String) { selected = if (key in selected) selected - key else selected + key }
    BackHandler(enabled = selecting) { selected = emptyList() }
    val hasMine = catalog.any { col -> col.items.any { it.base == Signature.LOCAL_BASE } }
    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text("¿Borrar todas tus fotos?") },
            text = { Text("Se borran del teléfono todas las fotos que subiste a Signature. Los proyectos de Studio no se tocan.") },
            confirmButton = { TextButton(onClick = { confirmDeleteAll = false; vm.deleteAllMine() }) { Text("Borrar todas") } },
            dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text("Cancelar") } },
        )
    }
    if (confirmDeleteSelected) {
        val chosen = catalog.flatMap { it.items }.distinctBy { it.base + it.work.id }.filter { it.base + it.work.id in selected }
        val mine = chosen.count { it.base == Signature.LOCAL_BASE }
        val published = chosen.size - mine
        AlertDialog(
            onDismissRequest = { confirmDeleteSelected = false },
            title = { Text(if (chosen.size == 1) "¿Borrar 1 obra?" else "¿Borrar ${chosen.size} obras?") },
            text = {
                Text(
                    listOfNotNull(
                        if (mine > 0) "Tus fotos se borran del teléfono." else null,
                        if (published > 0) "Las de la galería dejan de verse en este teléfono (para todos se quitan desde el gestor de la PC)." else null,
                        "Los proyectos de Studio no se tocan.",
                    ).joinToString(" "),
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDeleteSelected = false; vm.deleteMany(chosen); selected = emptyList() }) {
                    Text("Borrar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteSelected = false }) { Text("Cancelar") } },
        )
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        vm.import(uris)
    }
    // Lo que se ve (todas o solo favoritas), en orden: el visor pasa de una a la siguiente en este orden.
    val visible: List<GalleryWork> = catalog.flatMap { col -> if (favoritesOnly) col.items.filter { it.work.id in favorites } else col.items }.distinctBy { it.base + it.work.id }
    val startIndex = visible.indexOfFirst { it.base + it.work.id == previewKey }
    if (startIndex >= 0) {
        PhotoViewer(
            works = visible, start = startIndex, vm = vm, favorites = favorites, opening = opening, error = error, section = section,
            onClose = { previewKey = null },
            onUse = { gw, action ->
                vm.open(gw.base, gw.work, section) { uri, mask ->
                    previewKey = null
                    onUse(uri, gw.work, mask, gw.base, section, action)
                }
            },
            onDelete = { gw ->
                val i = visible.indexOf(gw)
                val next = visible.getOrNull(i + 1) ?: visible.getOrNull(i - 1)
                vm.delete(gw)
                previewKey = next?.let { it.base + it.work.id }
            },
        )
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = if (selecting) 96.dp else 24.dp)) {
        item {
            // Encabezado compacto: título, «Subir» y el menú ⋮ en una fila; abajo, el buscador.
            var menu by remember { mutableStateOf(false) }
            Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Signature", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    if (section == SignatureSection.PHOTO) Button(
                        enabled = !importing,
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.semantics { contentDescription = "Subir mis imágenes" },
                    ) { Text(if (importing) "Subiendo…" else "+ Subir") }
                    Box {
                        TextButton(onClick = { menu = true }) { Text("⋮", style = MaterialTheme.typography.titleLarge) }
                        androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(if (loading) "Actualizando…" else "Actualizar galería") },
                                enabled = !loading, onClick = { menu = false; vm.refresh() },
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(if (favoritesOnly) "Ver todas" else "Ver favoritos") },
                                onClick = { menu = false; favoritesOnly = !favoritesOnly },
                            )
                            if (hasMine) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Exportar mis fotos") }, enabled = !importing,
                                    onClick = { menu = false; vm.exportMine() },
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Borrar todas mis fotos", color = MaterialTheme.colorScheme.error) },
                                    onClick = { menu = false; confirmDeleteAll = true },
                                )
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SignatureSection.entries.forEach { choice ->
                        val select = { chosenSection = choice; previewKey = null; selected = emptyList() }
                        if (section == choice) Button(onClick = select, modifier = Modifier.weight(1f)) { Text(choice.label) }
                        else OutlinedButton(onClick = select, modifier = Modifier.weight(1f)) { Text(choice.label) }
                    }
                }
                androidx.compose.material3.OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Buscar por nombre") },
                    trailingIcon = { if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("✕") } },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, end = 8.dp),
                )
                if (favoritesOnly) Text("Mostrando solo favoritos", style = MaterialTheme.typography.bodySmall, color = Aura.tokens.accent, modifier = Modifier.padding(top = 6.dp))
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(top = 6.dp)) }
                if (query.isNotBlank() && catalog.isEmpty()) {
                    Text("No hay obras con «$query».", style = MaterialTheme.typography.bodyMedium, color = Aura.tokens.mutedText, modifier = Modifier.padding(top = 16.dp))
                }
            }
        }
        if (catalog.isEmpty() && query.isBlank()) {
            item {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (loading) CircularProgressIndicator(color = Aura.tokens.accent)
                    else if (section == SignatureSection.CLOCK) {
                        Text("Todavía no hay diseños publicados con reloj.", style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { chosenSection = SignatureSection.PHOTO }) { Text("Explorar Solo fondo") }
                    } else {
                        Text("Todavía no hay fotos en la galería.", style = MaterialTheme.typography.bodyMedium)
                    }
                    error?.let {
                        Spacer(Modifier.height(12.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { vm.refresh() }) { Text("Reintentar") }
                    }
                }
            }
            return@LazyColumn
        }
        if (favoritesOnly && catalog.none { col -> col.items.any { it.work.id in favorites } }) {
            item { Text("Todavía no guardaste favoritos.", Modifier.padding(20.dp)) }
        }
        catalog.forEach { col ->
            val works = if (favoritesOnly) col.items.filter { it.work.id in favorites } else col.items
            if (works.isEmpty()) return@forEach
            item(key = "col-" + col.id) {
                Column(Modifier.padding(top = 8.dp, bottom = 12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(col.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        if (selecting) {
                            val keys = works.map { it.base + it.work.id }
                            val all = keys.all { it in selected }
                            TextButton(onClick = { selected = if (all) selected - keys.toSet() else (selected + keys).distinct() }) {
                                Text(if (all) "Quitar todas" else "Elegir todas")
                            }
                        }
                    }
                    if (col.description.isNotBlank()) {
                        Text(col.description, style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(horizontal = 20.dp))
                    }
                    LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(works, key = { it.base + it.work.id }) { gw ->
                            val w = gw.work
                            val imageKey = gw.imageKey(section, small = true)
                            LaunchedEffect(imageKey) { vm.loadThumb(gw, section) }
                            val key = gw.base + w.id
                            val isSelected = key in selected
                            Column(
                                Modifier.width(150.dp).combinedClickable(
                                    enabled = opening == null,
                                    onClick = { if (selecting) toggle(key) else previewKey = key },
                                    onLongClick = { toggle(key) },
                                ),
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(w.width / w.height.toFloat()).clip(RoundedCornerShape(18.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .then(if (isSelected) Modifier.border(3.dp, Aura.tokens.accent, RoundedCornerShape(18.dp)) else Modifier),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    vm.thumbs[imageKey]?.let { Image(it, contentDescription = w.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                                        ?: CircularProgressIndicator(Modifier.padding(24.dp), color = Aura.tokens.accent, strokeWidth = 2.dp)
                                    if (opening == w.id) CircularProgressIndicator(color = Aura.tokens.accent)
                                    if (selecting) {
                                        Box(
                                            Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape)
                                                .background(if (isSelected) Aura.tokens.accent else Color.Black.copy(alpha = 0.35f))
                                                .border(2.dp, Color.White, CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) { if (isSelected) Text("✓", color = Color.White, style = MaterialTheme.typography.labelLarge) }
                                    }
                                }
                                Text(
                                    (if (w.id in favorites) "★ " else "") + w.title,
                                    style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(
                "Las obras se descargan al verlas y quedan guardadas en el teléfono. Tus fotos nunca salen del teléfono.",
                style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp)) }
            if (!selecting) {
                Text(
                    "Mantené apretada una obra para elegir varias y borrarlas juntas.",
                    style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        }
    }
    if (selecting) {
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
            shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant, shadowElevation = 6.dp,
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (selected.size == 1) "1 elegida" else "${selected.size} elegidas", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { selected = emptyList() }) { Text("Cancelar") }
                Button(onClick = { confirmDeleteSelected = true }) { Text("Borrar") }
            }
        }
    }
    }
}

/** Visor a pantalla completa: se desliza a los costados para pasar de una obra a otra. */
@Composable
private fun PhotoViewer(
    works: List<GalleryWork>, start: Int, vm: SignatureViewModel, favorites: Set<String>, opening: String?, error: String?,
    section: SignatureSection, onClose: () -> Unit, onUse: (GalleryWork, SignatureOpenAction) -> Unit, onDelete: (GalleryWork) -> Unit,
) {
    // Márgenes de las barras del sistema medidos en la pantalla (la ventana del diálogo no siempre los recibe:
    // en algunos Motorola con botones de navegación el visor quedaba corrido y los botones debajo de la barra).
    val density = LocalDensity.current
    val screenTop = WindowInsets.statusBars.getTop(density)
    val screenBottom = WindowInsets.navigationBars.getBottom(density)
    val direction = LocalLayoutDirection.current
    // Pantalla girada con los botones al costado o con recorte de cámara: margen a los lados.
    val sides = with(density) {
        WindowInsets.safeDrawing.getLeft(density, direction).toDp() to WindowInsets.safeDrawing.getRight(density, direction).toDp()
    }
    Dialog(onDismissRequest = { if (opening == null) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullScreenDialogWindow()
        val top = with(density) { maxOf(screenTop, WindowInsets.statusBars.getTop(density)).toDp() }
        val bottom = with(density) { maxOf(screenBottom, WindowInsets.navigationBars.getBottom(density)).toDp() }
        val pager = rememberPagerState(initialPage = start) { works.size }
        val note by vm.note.collectAsStateWithLifecycle()
        var askWallpaper by remember { mutableStateOf<GalleryWork?>(null) }
        // Un toque en la foto oculta o muestra los botones, para verla limpia.
        var controls by rememberSaveable { mutableStateOf(true) }
        askWallpaper?.let { gw ->
            AlertDialog(
                onDismissRequest = { askWallpaper = null },
                title = { Text("Usar «${gw.work.title}» de fondo") },
                text = { Text("La imagen sola, sin reloj, recortada a tu pantalla. «Con efecto de ambiente» la abre en Studio sin reloj para sumarle lluvia, nieve, niebla o luz según la hora.") },
                confirmButton = {
                    Column(horizontalAlignment = Alignment.End) {
                        TextButton(onClick = { askWallpaper = null; vm.setAsWallpaper(gw.base, gw.work, WallpaperApplier.Target.LOCK) }) { Text("Pantalla de bloqueo") }
                        TextButton(onClick = { askWallpaper = null; vm.setAsWallpaper(gw.base, gw.work, WallpaperApplier.Target.HOME) }) { Text("Pantalla de inicio") }
                        TextButton(onClick = { askWallpaper = null; vm.setAsWallpaper(gw.base, gw.work, WallpaperApplier.Target.BOTH) }) { Text("Las dos") }
                        TextButton(onClick = { askWallpaper = null; onUse(gw, SignatureOpenAction.AMBIENT) }) { Text("Con efecto de ambiente") }
                        TextButton(onClick = { askWallpaper = null }) { Text("Cancelar") }
                    }
                },
            )
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { works[it].base + works[it].work.id }) { page ->
                val gw = works[page]
                val previewKey = gw.imageKey(section, small = false)
                LaunchedEffect(previewKey) { vm.loadThumb(gw, section); vm.loadPreview(gw, section) }
                val img = vm.previews[previewKey] ?: vm.thumbs[gw.imageKey(section, small = true)]
                Box(
                    Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { controls = !controls },
                    contentAlignment = Alignment.Center,
                ) {
                    if (img != null) Image(img, contentDescription = gw.work.title, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    else CircularProgressIndicator(color = Aura.tokens.accent)
                }
            }
            val current = works.getOrNull(pager.currentPage)
            if (controls) TextButton(onClick = onClose, enabled = opening == null, modifier = Modifier.align(Alignment.TopEnd).padding(top = top, end = sides.second).padding(8.dp)) {
                Text("Cerrar", color = Color.White)
            }
            if (current != null && controls) {
                val w = current.work
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.6f))
                        // El visor se dibuja debajo de la barra de navegación: se deja su alto (y un mínimo) y un poco más,
                        // para que los botones no queden pegados a los de navegación.
                        .padding(bottom = maxOf(bottom, 24.dp) + 28.dp, start = sides.first, end = sides.second)
                        .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 10.dp),
                ) {
                    Text(w.title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2)
                    Text("${pager.currentPage + 1} de ${works.size} · deslizá para ver otra", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.75f))
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    note?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodySmall) }
                    val clock = section == SignatureSection.CLOCK
                    Button(enabled = opening == null, onClick = {
                        onUse(current, if (clock) SignatureOpenAction.APPLY else SignatureOpenAction.EDIT)
                    }, modifier = Modifier.fillMaxWidth()) {
                        if (opening == w.id) CircularProgressIndicator(Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                        else Text(if (clock) "Aplicar diseño" else "Diseñar en Studio")
                    }
                    OutlinedButton(enabled = opening == null, onClick = {
                        if (clock) onUse(current, SignatureOpenAction.EDIT) else askWallpaper = current
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (clock) "Editar en Studio" else "Aplicar solo foto")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { vm.toggleFavorite(w.id) }) {
                            Text(if (w.id in favorites) "★ Favorito" else "☆ Favorito", color = Color.White)
                        }
                        TextButton(enabled = opening == null, onClick = { onDelete(current) }) { Text("Borrar", color = Color.White) }
                    }
                }
            }
        }
    }
}

/** Cada cuánto se revisa si hay obras nuevas con la pantalla abierta (GitHub cachea ~5 min). */
private const val REFRESH_EVERY_MS = 5 * 60_000L

/** Hace que la ventana del diálogo ocupe toda la pantalla, también detrás de las barras y del recorte de la cámara. */
@Composable
private fun FullScreenDialogWindow() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    SideEffect {
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        window.setGravity(Gravity.TOP or Gravity.START)
        window.setDimAmount(0f)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }
}

/** La misma ventana a pantalla completa, para otras vistas (la vista previa de Studio). */
@Composable
fun FullScreenDialogWindowPublic() = FullScreenDialogWindow()
