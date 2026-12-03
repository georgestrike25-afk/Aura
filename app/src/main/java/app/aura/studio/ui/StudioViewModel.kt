package app.aura.studio.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.aura.aura
import app.aura.core.signature.SignatureDesign
import app.aura.core.studio.PaintStroke
import app.aura.core.studio.PaintTool
import app.aura.core.studio.ClockColoring
import app.aura.core.studio.ClockColors
import app.aura.core.studio.AutoDesign
import app.aura.core.studio.ArtisticClock
import app.aura.core.studio.ClockDesign
import app.aura.core.studio.ClockInformationLayouts
import app.aura.core.studio.editInformation
import app.aura.core.studio.informationStyle
import app.aura.core.studio.ClockInformationField
import app.aura.core.studio.ClockInformationMode
import app.aura.core.studio.ClockInformationSet
import app.aura.core.studio.selectedInformationMode
import app.aura.core.studio.Fusion
import app.aura.core.studio.EdgeSelection
import app.aura.core.studio.SubjectPick
import app.aura.core.studio.WallpaperRotation
import app.aura.core.studio.Harmony
import app.aura.core.studio.ImageTraits
import app.aura.core.studio.DigitSlot
import app.aura.core.studio.MagneticGuides
import android.graphics.BitmapFactory
import app.aura.studio.share.Incoming
import app.aura.signature.SignatureRepository
import app.aura.core.signature.Signature
import app.aura.core.signature.SignatureWork
import app.aura.core.studio.SignatureSource
import app.aura.core.studio.SharedDesign
import app.aura.core.studio.DesignShare
import app.aura.core.style.Alignment as TextAlignment
import app.aura.core.studio.History
import app.aura.core.studio.MaskRegion
import app.aura.core.studio.MaskStroke
import app.aura.core.studio.PhotoFrame
import app.aura.core.studio.StudioProject
import app.aura.studio.mask.MaskRenderer
import app.aura.studio.mask.SubjectSegmenter
import app.aura.studio.render.AtmospherePainter
import app.aura.core.studio.AtmosphereEffect
import app.aura.core.studio.PhotoLight
import app.aura.core.studio.ClockInformationStyle
import app.aura.studio.render.ClockExtrasBuilder
import app.aura.studio.render.ClockPainter
import app.aura.studio.render.StudioCompositor
import app.aura.studio.render.StudioFonts
import app.aura.studio.wallpaper.WallpaperApplier
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.decodeFromString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * Estado de Aura Studio: lista de proyectos y el proyecto abierto en el editor. El proyecto entero
 * (reloj, encuadre, máscara y trazos) vive en un único historial, así deshacer/rehacer cubre todo.
 */
class StudioViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.aura
    private val repo = app.studio
    private val compositor = StudioCompositor(ClockPainter(StudioFonts.resolver(application)))
    /**
     * Consultas del reloj desde la interfaz (dónde está, pincel, números): usan su propio pintor. El del
     * compositor dibuja en segundo plano y su Paint no se puede usar desde dos hilos a la vez (se cerraba la app).
     */
    private val queryPainter = ClockPainter(StudioFonts.resolver(application))
    private fun <T> query(block: ClockPainter.() -> T): T = synchronized(queryPainter) { queryPainter.block() }
    private val segmenter = SubjectSegmenter()
    private val renderLock = Mutex()

    val weather = app.weather.snapshot
    val projects = repo.projects
    val activeId = repo.activeId

    private val _history = MutableStateFlow<History<StudioProject>?>(null)
    val history: StateFlow<History<StudioProject>?> = _history.asStateFlow()

    private val _preview = MutableStateFlow<ImageBitmap?>(null)
    val preview: StateFlow<ImageBitmap?> = _preview.asStateFlow()

    private val _maskOverlay = MutableStateFlow<ImageBitmap?>(null)
    val maskOverlay: StateFlow<ImageBitmap?> = _maskOverlay.asStateFlow()

    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _now = MutableStateFlow(LocalDateTime.now())

    /** Relación de aspecto de la pantalla real: la vista previa y la exportación coinciden. */
    val screen = WallpaperApplier.screenSize(application)

    private var photo: Bitmap? = null
    private var previewPhoto: Bitmap? = null
    private var baseMask: Bitmap? = null
    private var mask: Bitmap? = null
    private var maskKey: Any? = null
    private var subjectCache: Bitmap? = null
    private var subjectKey: Any? = null
    private var gestureBase: StudioProject? = null
    @Volatile private var lastExtras: app.aura.studio.render.ClockExtras? = null
    private var savedVersion: StudioProject? = null

    val photoSize: Pair<Int, Int>? get() = photo?.let { it.width to it.height }
    val previewPhotoBitmap: ImageBitmap? get() = previewPhoto?.asImageBitmap()

    init {
        viewModelScope.launch { repo.refresh() }
        viewModelScope.launch {
            while (true) {
                val n = LocalDateTime.now()
                _now.value = n
                delay((60 - n.second) * 1000L + 50)
            }
        }
        viewModelScope.launch {
            combine(_history, _now) { h, _ -> h?.current }.collectLatest { p ->
                if (p != null) renderPreview(p)
            }
        }
    }

    val current: StudioProject? get() = _history.value?.current
    val hasUnsavedChanges: Boolean get() = current != null && current != savedVersion

    /** Diseños creados en esta sesión que todavía nadie guardó con ✓ (si se descartan, no quedan en Studio). */
    private val unsavedNew = mutableSetOf<String>()

    /** Al salir: ¿hay algo que preguntar? (cambios sin guardar o un diseño nuevo que nunca se guardó). */
    val needsSaving: Boolean get() = hasUnsavedChanges || current?.id in unsavedNew

    /** Salir sin guardar: vuelve a lo último guardado; un diseño nuevo nunca guardado se borra. */
    fun discard(onDone: () -> Unit) {
        val id = current?.id
        viewModelScope.launch {
            if (id != null && unsavedNew.remove(id)) {
                runCatching { repo.delete(id) }
            }
            onDone()
        }
    }

    // ---------------------------------------------------------------- compartir diseños

    /** Un diseño que llegó de otra persona, esperando «Abrir en Studio». */
    data class Received(val name: String, val preview: ImageBitmap?, val shared: SharedDesign?, val file: java.io.File?)

    private val _received = MutableStateFlow<Received?>(null)
    val received: StateFlow<Received?> = _received.asStateFlow()
    private val signatureRepo by lazy { SignatureRepository(getApplication()) }

    /** Código para compartir el diseño abierto (solo si salió de una obra de Signature). */
    fun shareCode(project: StudioProject? = current): Pair<SharedDesign, String>? {
        val p = project?.let(::withSource) ?: return null
        val shared = DesignShare.of(p) ?: return null
        return shared to DesignShare.encode(shared)
    }

    /**
     * Los diseños hechos desde Signature antes de que se guardara la obra de origen no la tienen: se busca la obra
     * publicada con el mismo título (es el nombre que recibe el diseño al crearlo) y se guarda.
     */
    private fun withSource(p: StudioProject): StudioProject {
        if (p.source != null) return p
        val match = runCatching { signatureRepo.cached() }.getOrDefault(emptyList())
            .flatMap { it.items }
            .firstOrNull { it.base != Signature.LOCAL_BASE && it.work.title.equals(p.name.removeSuffix(" (copia)").trim(), ignoreCase = true) }
            ?: return p
        val w = match.work
        val updated = p.copy(source = SignatureSource(match.base, w.id, w.title, w.image, w.thumb, w.mask))
        viewModelScope.launch { repo.save(updated) }
        return updated
    }

    /** Arma el archivo .aura del diseño abierto y devuelve su Uri para compartirlo. */
    fun exportShareFile(project: StudioProject? = current, onReady: (Uri) -> Unit) {
        val p = project ?: return
        viewModelScope.launch {
            _busy.value = "Preparando el archivo…"
            try {
                val ctx = getApplication<android.app.Application>()
                val safe = p.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifBlank { "Diseño" }.take(60)
                val dir = java.io.File(ctx.cacheDir, "shared").apply { deleteRecursively(); mkdirs() }
                val file = repo.exportArchive(p, java.io.File(dir, "$safe.aura"))
                onReady(androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudo preparar el archivo."
            } finally {
                _busy.value = null
            }
        }
    }

    /** Guarda el diseño como archivo .aura donde eligió la persona (para publicarlo en Signature desde la PC). */
    fun saveShareFile(project: StudioProject, target: Uri) {
        viewModelScope.launch {
            _busy.value = "Guardando el archivo…"
            try {
                val ctx = getApplication<android.app.Application>()
                val dir = java.io.File(ctx.cacheDir, "shared").apply { deleteRecursively(); mkdirs() }
                val file = repo.exportArchive(project, java.io.File(dir, "diseno.aura"))
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(target)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                        ?: error("No se pudo escribir")
                }
                _message.value = "Diseño guardado. Publicalo desde la PC con «Publicar diseño del celular (.aura)»."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudo guardar el archivo."
            } finally {
                _busy.value = null
            }
        }
    }

    /** Llegó algo (código, enlace, QR o archivo): se lee y se muestra la vista previa. */
    fun receive(item: Incoming) {
        viewModelScope.launch {
            try {
                when (item) {
                    is Incoming.Code -> {
                        val shared = DesignShare.decode(item.text)
                        if (shared?.source == null) {
                            _message.value = "Ese texto no tiene un diseño de Aura."
                            return@launch
                        }
                        val src = shared.source!!
                        val thumb = signatureRepo.thumb(src.base, SignatureWork(src.workId, src.title, src.image, src.thumb, src.mask))
                        _received.value = Received(shared.name, thumb?.asImageBitmap(), shared, null)
                    }
                    is Incoming.File -> {
                        val ctx = getApplication<android.app.Application>()
                        val copy = withContext(Dispatchers.IO) {
                            val f = java.io.File(ctx.cacheDir, "received.aura")
                            ctx.contentResolver.openInputStream(item.uri)?.use { input -> f.outputStream().use { input.copyTo(it) } } ?: error("sin datos")
                            f
                        }
                        val (name, thumb) = withContext(Dispatchers.IO) { peekArchive(copy) }
                        _received.value = Received(name ?: "Diseño compartido", thumb?.asImageBitmap(), null, copy)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudo leer el diseño recibido."
            }
        }
    }

    private fun peekArchive(file: java.io.File): Pair<String?, Bitmap?> {
        var name: String? = null
        var thumb: Bitmap? = null
        java.util.zip.ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                when (e.name) {
                    "project.json" -> name = runCatching {
                        kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<StudioProject>(zip.readBytes().decodeToString()).name
                    }.getOrNull()
                    "thumb.jpg" -> { val b = zip.readBytes(); thumb = BitmapFactory.decodeByteArray(b, 0, b.size) }
                }
            }
        }
        return name to thumb
    }

    fun dismissReceived() { _received.value = null }

    /** Si hay un diseño copiado (el mensaje de WhatsApp) que todavía no se ofreció, lo muestra solo. */
    fun checkClipboard(text: String?) {
        val code = text?.let { Regex("""AURA1:[A-Za-z0-9_-]+""").find(it)?.value } ?: return
        val prefs = getApplication<android.app.Application>().getSharedPreferences("studio_share", android.content.Context.MODE_PRIVATE)
        if (prefs.getString("last_clip", null) == code.takeLast(40)) return
        prefs.edit().putString("last_clip", code.takeLast(40)).apply()
        receive(Incoming.Code(code))
    }

    /** Aviso corto en pantalla. */
    fun notify(text: String) { _message.value = text }

    /** «Abrir en Studio»: crea el diseño en Tus diseños (marcado «Compartido») y lo abre. */
    fun acceptReceived(onCreated: (String) -> Unit) {
        val r = _received.value ?: return
        _received.value = null
        viewModelScope.launch {
            _busy.value = "Abriendo el diseño…"
            try {
                val project = if (r.file != null) {
                    repo.importArchive(r.file.inputStream())
                } else {
                    val shared = r.shared ?: return@launch
                    val src = shared.source ?: return@launch
                    val work = SignatureWork(src.workId, src.title, src.image, src.thumb, src.mask)
                    val image = signatureRepo.full(src.base, work) ?: error("sin imagen")
                    val mask = signatureRepo.mask(src.base, work)
                    val created = repo.create(Uri.fromFile(image), shared.name, shared.design, mask, src)
                    created.copy(frame = shared.frame, atmosphere = shared.atmosphere, shared = true).also { repo.save(it) }
                }
                onCreated(project.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudo abrir el diseño. Revisá la conexión e intentá de nuevo."
            } finally {
                _busy.value = null
            }
        }
    }

    // ---------------------------------------------------------------- proyectos

    fun createFromPhoto(uri: Uri, onCreated: (String) -> Unit) = createFromPhoto(uri, null, onCreated = onCreated)

    /** Pestaña con la que abre el editor la próxima vez (se usa una sola vez). */
    private var startTab: String? = null
    fun takeStartTab(): String? = startTab.also { startTab = null }

    fun createFromPhoto(
        uri: Uri, title: String?, design: ClockDesign? = null, mask: java.io.File? = null,
        source: SignatureSource? = null, clockless: Boolean = false,
        signaturePreset: SignatureDesign? = null, autoApply: Boolean = false, onError: (() -> Unit)? = null,
        onCreated: (String) -> Unit,
    ) {
        viewModelScope.launch {
            _busy.value = "Importando foto…"
            try {
                val name = title ?: ("Diseño " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("d/M HH:mm")))
                var project = repo.create(uri, name, design, mask, source, signaturePreset)
                if (clockless) {
                    // Foto sola con efecto de ambiente: sin reloj y con el ambiente prendido (polvo luminoso de arranque).
                    project = project.copy(
                        design = project.design.copy(showClock = false),
                        atmosphere = project.atmosphere.copy(
                            enabled = true,
                            effect = if (project.atmosphere.effect == AtmosphereEffect.NONE) AtmosphereEffect.DUST else project.atmosphere.effect,
                        ),
                    )
                    repo.save(project)
                    startTab = "ATMOSPHERE"
                }
                if (autoApply) repo.setActive(project.id) else unsavedNew += project.id
                onCreated(project.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudo abrir la imagen. Probá con otra foto."
                onError?.invoke()
            } finally {
                _busy.value = null
            }
        }
    }

    fun open(id: String, autoDesign: Boolean = false) {
        if (current?.id == id) return
        viewModelScope.launch {
            _busy.value = "Abriendo…"
            val project = try {
                val loaded = withSource(repo.load(id) ?: error("Diseño no disponible"))
                val ph = repo.photo(id) ?: error("Foto no disponible")
                renderLock.withLock {
                    releaseBitmaps()
                    photo = ph
                    previewPhoto = scaledCopy(ph, PREVIEW_PHOTO_SIDE)
                    baseMask = repo.baseMask(id)
                }
                savedVersion = loaded
                _history.value = History(loaded)
                loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudo abrir el diseño. Podés volver a intentar."
                return@launch
            } finally {
                _busy.value = null
            }
            // Primera vez: se intenta separar el sujeto automáticamente, sin intervención.
            if (!project.hasMask && !project.autoMask) {
                detectSubject(silent = true) { if (autoDesign) generateProposals() }
            } else if (autoDesign) generateProposals()
        }
    }

    fun duplicate(id: String) = viewModelScope.launch { repo.duplicate(id); _message.value = "Diseño duplicado" }

    fun delete(id: String) = viewModelScope.launch {
        if (current?.id == id) close()
        repo.delete(id)
    }

    fun close() {
        _history.value = null
        _proposals.value = emptyList()
        proposalRound = 0
        proposalSalt = System.nanoTime()
        _autoComposition.value = null
        _autoReading.value = null
        _autoSubjectSide.value = null
        _preview.value = null
        _maskOverlay.value = null
        gestureBase = null
        viewModelScope.launch { renderLock.withLock { releaseBitmaps() } }
    }

    fun save(onDone: (() -> Unit)? = null) {
        val p = current ?: return
        viewModelScope.launch {
            val updated = p.copy(updatedAt = System.currentTimeMillis())
            val thumb = renderAt(THUMB_WIDTH, (THUMB_WIDTH * screen.height / screen.width.toFloat()).roundToInt(), updated, preview = true)
            try {
                repo.save(updated, thumb)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudo guardar el diseño."
                return@launch
            } finally {
                thumb.recycle()
            }
            if (current?.id == p.id) {
                if (current == p) _history.value = _history.value?.replace(updated)
                savedVersion = updated
            }
            unsavedNew.remove(p.id)
            _message.value = "Diseño guardado"
            onDone?.invoke()
        }
    }

    // ---------------------------------------------------------------- edición

    /** Cambio en vivo (arrastre, deslizador): no crea un paso de historial hasta [commit]. */
    fun live(transform: (StudioProject) -> StudioProject) {
        val h = _history.value ?: return
        if (gestureBase == null) gestureBase = h.current
        _history.value = h.replace(transform(h.current))
    }

    fun commit() {
        val h = _history.value ?: return
        val base = gestureBase ?: return
        gestureBase = null
        _history.value = h.replace(base).push(h.current)
    }

    fun edit(transform: (StudioProject) -> StudioProject) {
        val h = _history.value ?: return
        gestureBase = null
        _history.value = h.push(transform(h.current))
    }

    fun design(transform: (ClockDesign) -> ClockDesign) = edit { it.copy(design = transform(it.design).normalized()) }
    fun designLive(transform: (ClockDesign) -> ClockDesign) = live { it.copy(design = transform(it.design).normalized()) }
    fun frameLive(transform: (PhotoFrame) -> PhotoFrame) = live { it.copy(frame = transform(it.frame).normalized()) }
    fun atmosphere(transform: (app.aura.core.studio.Atmosphere) -> app.aura.core.studio.Atmosphere) = edit { it.copy(atmosphere = transform(it.atmosphere).normalized()) }
    fun atmosphereLive(transform: (app.aura.core.studio.Atmosphere) -> app.aura.core.studio.Atmosphere) = live { it.copy(atmosphere = transform(it.atmosphere).normalized()) }

    /** Tamaño de la vista previa (px), para convertir gestos en coordenadas del lienzo. */
    val previewSize: Pair<Int, Int> get() = PREVIEW_WIDTH to (PREVIEW_WIDTH * screen.height / screen.width.toFloat()).roundToInt()

    /** Esquinas actuales del reloj en la vista previa (px), para los tiradores de «Deformar». */
    fun clockQuad(): FloatArray? {
        val p = current ?: return null
        val extras = lastExtras ?: return null
        val (w, h) = previewSize
        return query { quad(w, h, p.design, extras) }
    }

    /**
     * Deformaciones rápidas proporcionales al tamaño del reloj (no de la pantalla):
     * "left"/"right" = perspectiva lateral, "back" = se aleja hacia el fondo, "up" = se inclina hacia arriba.
     */
    fun warpPreset(kind: String) {
        val quad = clockQuadUnwarped() ?: return
        val (w, h) = previewSize
        val boxW = kotlin.math.hypot(quad[2] - quad[0], quad[3] - quad[1])
        val boxH = kotlin.math.hypot(quad[6] - quad[0], quad[7] - quad[1])
        val ay = boxH * 0.22f / h
        val ax = boxW * 0.10f / w
        val warp = when (kind) {
            "left" -> listOf(0f, ay, 0f, 0f, 0f, 0f, 0f, -ay)
            "right" -> listOf(0f, 0f, 0f, ay, 0f, -ay, 0f, 0f)
            "back" -> listOf(ax, 0f, -ax, 0f, 0f, 0f, 0f, 0f)
            else -> listOf(0f, 0f, 0f, 0f, -ax, 0f, ax, 0f)
        }
        design { it.copy(warp = warp) }
    }

    private fun clockQuadUnwarped(): FloatArray? {
        val p = current ?: return null
        val extras = lastExtras ?: return null
        val (w, h) = previewSize
        return query { quad(w, h, p.design.copy(warp = emptyList()), extras) }
    }

    /** Agranda (o achica) el reloj para que ocupe casi todo el ancho de la pantalla. */
    fun fillWidth() {
        val quad = clockQuad() ?: return
        val (w, _) = previewSize
        val xs = listOf(quad[0], quad[2], quad[4], quad[6])
        val span = (xs.max() - xs.min()).takeIf { it > 1f } ?: return
        val k = (w * 0.94f) / span
        design { it.copy(size = it.size * k, centerX = 0.5f) }
    }

    // ---------------------------------------------------------------- dígitos independientes

    private val _selection = MutableStateFlow<Set<DigitSlot>>(emptySet())
    /** Dígitos elegidos para editar; vacío = todos. */
    val selection: StateFlow<Set<DigitSlot>> = _selection.asStateFlow()

    /** Guías magnéticas activas durante un arrastre, en px de la vista previa: (vertical, posición). */
    private val _guides = MutableStateFlow<List<Pair<Boolean, Float>>>(emptyList())
    val guides: StateFlow<List<Pair<Boolean, Float>>> = _guides.asStateFlow()

    /** Desplazamientos «sin imán» acumulados durante el arrastre, para poder despegarse de una guía. */
    private var dragRaw: Map<DigitSlot, Pair<Float, Float>>? = null

    fun select(slots: Set<DigitSlot>) { _selection.value = slots }

    /** Los dígitos a los que se aplican los controles (la selección, o todos si no hay). */
    val targets: Set<DigitSlot> get() = _selection.value.ifEmpty { DigitSlot.entries.toSet() }

    fun artistic(transform: (ArtisticClock) -> ArtisticClock) = design { it.copy(artistic = transform(it.artistic)) }
    fun artisticLive(transform: (ArtisticClock) -> ArtisticClock) = designLive { it.copy(artistic = transform(it.artistic)) }

    /** Número que muestra ahora cada lugar (para las etiquetas del panel). */
    fun glyphs(): Map<DigitSlot, Char> = lastExtras?.let { current?.design?.artistic?.glyphs(it.hours, it.minutes) }.orEmpty()

    /** Caja de cada dígito en la vista previa (px). */
    fun digitBounds(): Map<DigitSlot, android.graphics.RectF> {
        val p = current ?: return emptyMap()
        val extras = lastExtras ?: return emptyMap()
        val (w, h) = previewSize
        return query { digitBounds(w, h, p.design, extras) }
    }

    /** Toque en la vista previa (fracciones 0–1): elige el dígito tocado o, si no hay ninguno, limpia la selección. */
    fun selectAt(fx: Float, fy: Float) {
        val (w, h) = previewSize
        val x = fx * w
        val y = fy * h
        val hit = digitBounds().entries
            .filter { (_, r) -> android.graphics.RectF(r).apply { inset(-12f, -12f) }.contains(x, y) }
            .minByOrNull { (_, r) -> kotlin.math.hypot(r.centerX() - x, r.centerY() - y) }?.key
        _selection.value = hit?.let { setOf(it) } ?: emptySet()
    }

    /**
     * Gesto sobre los dígitos elegidos: mover (fracciones del lienzo), escalar y girar. Con guías
     * magnéticas: el centro de la selección se pega al centro de la pantalla o a otros dígitos.
     */
    fun moveDigitsLive(dx: Float, dy: Float, zoom: Float, rotation: Float) {
        val p = current ?: return
        val slots = targets.filterNot { p.design.artistic.style(it).locked }.toSet()
        if (slots.isEmpty()) return
        val raw = (dragRaw ?: slots.associateWith { p.design.artistic.style(it).let { s -> s.offsetX to s.offsetY } })
            .mapValues { (_, o) -> (o.first + dx) to (o.second + dy) }
        dragRaw = raw
        val art = p.design.artistic
        val moved = art.copy(digits = art.digits + slots.associateWith { s ->
            art.style(s).let { st ->
                st.copy(
                    offsetX = raw.getValue(s).first, offsetY = raw.getValue(s).second,
                    scaleX = st.scaleX * zoom, scaleY = st.scaleY * zoom, rotation = st.rotation + rotation,
                ).normalized()
            }
        })
        val extras = lastExtras ?: return designLive { it.copy(artistic = moved) }
        val (w, h) = previewSize
        val bounds = query { digitBounds(w, h, p.design.copy(artistic = moved), extras) }
        val sel = slots.mapNotNull { bounds[it] }
        if (sel.isEmpty()) return designLive { it.copy(artistic = moved) }
        val box = android.graphics.RectF(sel.first()).apply { sel.drop(1).forEach { union(it) } }
        val others = bounds.filterKeys { it !in slots }.values
        val threshold = w * 0.018f
        val (sx, gx) = MagneticGuides.snap(box.centerX(), listOf(w / 2f) + others.map { it.centerX() }, threshold)
        val (sy, gy) = MagneticGuides.snap(box.centerY(), listOf(h / 2f) + others.map { it.centerY() } + others.map { it.bottom - (box.height() / 2f) }, threshold)
        val ddx = (sx - box.centerX()) / w
        val ddy = (sy - box.centerY()) / h
        _guides.value = listOfNotNull(gx?.let { true to it }, gy?.let { false to it })
        designLive { d ->
            d.copy(artistic = moved.copy(digits = moved.digits + slots.associateWith { s -> moved.style(s).copy(offsetX = raw.getValue(s).first + ddx, offsetY = raw.getValue(s).second + ddy).normalized() }))
        }
    }

    // ---------------------------------------------------------------- mover fecha y clima

    private val _infoSelection = MutableStateFlow<ClockInformationField?>(null)
    /** Dato de fecha y clima elegido en la vista previa (para moverlo y cambiar su tamaño con los dedos). */
    val infoSelection: StateFlow<ClockInformationField?> = _infoSelection.asStateFlow()
    private var infoDragRaw: Pair<Float, Float>? = null

    /** «Mover todo junto»: arrastrar y pellizcar mueve y agranda todos los datos a la vez (conservan su armado). */
    private val _infoTogether = MutableStateFlow(false)
    val infoTogether: StateFlow<Boolean> = _infoTogether.asStateFlow()
    private var infoGroupBase: Map<ClockInformationField, ClockInformationStyle>? = null
    private var infoGroupZoom = 1f

    fun setInfoTogether(on: Boolean) {
        _infoTogether.value = on
    }

    /** Caja de cada dato de fecha y clima en la vista previa (píxeles de previewSize). */
    fun infoBounds(): Map<ClockInformationField, android.graphics.RectF> {
        val p = current ?: return emptyMap()
        val extras = lastExtras ?: return emptyMap()
        val (w, h) = previewSize
        return query { informationBounds(w, h, p.design, extras) }
    }

    /** Toque en la vista previa: elige el dato tocado (fecha, ubicación, temperatura…) o limpia la elección. */
    fun selectInfoAt(fx: Float, fy: Float) {
        val (w, h) = previewSize
        val x = fx * w
        val y = fy * h
        _infoSelection.value = infoBounds().entries
            .filter { (_, r) -> android.graphics.RectF(r).apply { inset(-16f, -16f) }.contains(x, y) }
            .minByOrNull { (_, r) -> kotlin.math.hypot(r.centerX() - x, r.centerY() - y) }?.key
    }

    /** Arrastrar y pellizcar el dato elegido; se pega al centro horizontal y a la altura de los otros datos. */
    fun moveInfoLive(dx: Float, dy: Float, zoom: Float) {
        val p = current ?: return
        if (_infoTogether.value) {
            // Todo junto: cada dato se corre lo mismo y cambia de tamaño en la misma proporción.
            val base = infoGroupBase ?: infoBounds().keys.associateWith { p.design.informationStyle(it) }.also { infoGroupBase = it }
            if (base.isEmpty()) return
            val off = (infoDragRaw ?: (0f to 0f)).let { (it.first + dx) to (it.second + dy) }
            infoDragRaw = off
            infoGroupZoom = (infoGroupZoom * zoom).coerceIn(0.3f, 3f)
            designLive { d ->
                base.entries.fold(d) { acc, (f, st) ->
                    acc.editInformation(f, st.copy(
                        x = (st.x + off.first).coerceIn(0f, 1f), y = (st.y + off.second).coerceIn(0.03f, 0.99f),
                        size = (st.size * infoGroupZoom).coerceIn(0.015f, 0.10f),
                    ))
                }
            }
            return
        }
        val field = _infoSelection.value ?: return
        val style = p.design.informationStyle(field)
        val raw = (infoDragRaw ?: (style.x to style.y)).let { (it.first + dx) to (it.second + dy) }
        infoDragRaw = raw
        val others = infoBounds().filterKeys { it != field }.values
        val (w, h) = previewSize
        // Solo el texto centrado se pega al centro (en los alineados a un lado, x es su borde).
        val centered = style.alignment == TextAlignment.CENTER
        val (sx, gx) = if (centered) MagneticGuides.snap(raw.first * w, listOf(w / 2f), w * 0.02f) else raw.first * w to null
        val (sy, gy) = MagneticGuides.snap(raw.second * h, others.map { it.bottom - it.height() * 0.2f }, h * 0.008f)
        _guides.value = listOfNotNull(gx?.let { true to it }, gy?.let { false to it })
        designLive { d ->
            d.editInformation(field, style.copy(
                x = (sx / w).coerceIn(0f, 1f), y = (sy / h).coerceIn(0.03f, 0.99f),
                size = (style.size * zoom).coerceIn(0.015f, 0.10f),
            ))
        }
    }

    fun endInfoGesture() {
        infoDragRaw = null
        infoGroupBase = null
        infoGroupZoom = 1f
        _guides.value = emptyList()
        commit()
    }

    /** Fin de un gesto de dígitos: guarda el paso en el historial y oculta las guías. */
    fun endDigitGesture() {
        dragRaw = null
        _guides.value = emptyList()
        commit()
    }

    data class DesignPreview(val proposal: AutoDesign.Proposal, val image: ImageBitmap)

    private val _proposals = MutableStateFlow<List<DesignPreview>>(emptyList())
    val proposals = _proposals.asStateFlow()
    /** Cambia con cada tanda nueva (no al recolorear una propuesta): la pantalla vuelve a la primera. */
    private val _proposalBatch = MutableStateFlow(0)
    val proposalBatch = _proposalBatch.asStateFlow()
    /** Las propuestas tal como salieron (el «🎨 Color» se aplica siempre sobre estas). */
    private var proposalOriginals: List<AutoDesign.Proposal> = emptyList()
    private val _proposalColors = MutableStateFlow<Map<Int, ClockColoring>>(emptyMap())
    val proposalColors = _proposalColors.asStateFlow()
    /** Colores sacados de la foto para «🎨 Color». */
    private val _photoPalette = MutableStateFlow<List<Int>>(emptyList())
    val photoPalette = _photoPalette.asStateFlow()
    private var recolorJob: kotlinx.coroutines.Job? = null

    /** «🎨 Color»: la propuesta [index] con otros colores o material; se vuelve a dibujar al momento. */
    fun recolorProposal(index: Int, coloring: ClockColoring) {
        val project = current ?: return
        val original = proposalOriginals.getOrNull(index) ?: return
        _proposalColors.value = _proposalColors.value + (index to coloring)
        recolorJob?.cancel()
        recolorJob = viewModelScope.launch {
            val design = ClockColors.apply(original.design, coloring)
            val (w, h) = previewSize
            val image = renderAt(w / 2, h / 2, project.copy(design = design), preview = true, updateExtras = false)
            val list = _proposals.value
            if (current?.id == project.id && index < list.size && proposalOriginals.getOrNull(index) === original) {
                _proposals.value = list.toMutableList().also { it[index] = DesignPreview(original.copy(design = design), image.asImageBitmap()) }
            }
        }
    }

    /** «🎲 Otro al azar»: una combinación con los colores de la foto. */
    fun surpriseColors(index: Int) {
        val now = _proposalColors.value[index]
        recolorProposal(index, ClockColors.surprise(_photoPalette.value, kotlin.random.Random(System.nanoTime()), now))
    }
    private var proposalRound = 0
    /** Semilla de esta sesión de AutoDesign: cada vez que se abre, propuestas nuevas. */
    private var proposalSalt = System.nanoTime()
    /** Lo que se mostró hace poco, para no repetir fuentes ni estilos. */
    private val recentFonts = ArrayDeque<String>()
    private var recentStyles = emptySet<AutoDesign.Style>()

    /** Composición elegida a mano en AutoDesign (null = la que se lee de la foto). */
    private val _autoComposition = MutableStateFlow<AutoDesign.Composition?>(null)
    val autoComposition = _autoComposition.asStateFlow()
    /** «Con fecha y clima» en AutoDesign (si no, solo la hora). */
    private val _autoWithInfo = MutableStateFlow(false)
    val autoWithInfo = _autoWithInfo.asStateFlow()
    /** Lo que AutoDesign leyó de la foto (composición y lado libre); null si no hay sujeto. */
    private val _autoReading = MutableStateFlow<AutoDesign.Reading?>(null)
    val autoReading = _autoReading.asStateFlow()

    fun setAutoComposition(c: AutoDesign.Composition?) {
        if (_busy.value != null) return
        _autoComposition.value = c
        generateProposals()
    }

    /** Lado del sujeto indicado a mano en «Lateral» (−1 izquierda, 1 derecha; null = el que se lee de la foto). */
    private val _autoSubjectSide = MutableStateFlow<Int?>(null)
    val autoSubjectSide = _autoSubjectSide.asStateFlow()

    fun setAutoSubjectSide(side: Int) {
        if (_busy.value != null) return
        _autoSubjectSide.value = side
        generateProposals()
    }

    fun setAutoWithInfo(on: Boolean) {
        if (_busy.value != null || _autoWithInfo.value == on) return
        _autoWithInfo.value = on
        generateProposals()
    }

    fun suggestInformationLayout(projectId: String) {
        val p = current ?: return
        val arrangement = p.design.informationArrangement
        val auto = arrangement?.automatic ?: p.design.informationStyles.isEmpty()
        if (p.id == projectId && auto) applyInformationSet()
    }

    fun applyInformationSet(set: ClockInformationSet? = null) {
        val project = current ?: return
        if (_busy.value != null) return
        _busy.value = "Ubicando fecha y clima…"
        viewModelScope.launch {
            try {
                val arrangement = withContext(Dispatchers.Default) {
                    val snapshot = app.weather.cached()
                    val settings = app.settings.current()
                    val now = _now.value
                    val design = project.design
                    val (w, h) = previewSize
                    val painter = ClockPainter(StudioFonts.resolver(getApplication()))
                    val extras = ClockExtrasBuilder.build(getApplication(), design, settings, snapshot, now)
                    val obstacles = painter.informationObstacles(w, h, design, extras)
                    val texts = listOf(ClockInformationMode.FULL, ClockInformationMode.AMBIENT).flatMap { mode ->
                        ClockExtrasBuilder.build(getApplication(), design.copy(informationMode = mode), settings, snapshot, now).information
                    }.toMap().mapValues { it.value.length }
                    val analysisWidth = 96
                    val analysisHeight = (analysisWidth * h / w.toFloat()).roundToInt().coerceAtLeast(1)
                    val tint = AtmospherePainter.tintFor(project.atmosphere, now, snapshot)
                    val (pixels, subject) = renderLock.withLock { samplePhoto(project, analysisWidth, analysisHeight, tint) }
                    ClockInformationLayouts(analysisWidth, analysisHeight, pixels, subject, obstacles, texts)
                        .arrange(design.selectedInformationMode, set)
                }
                if (current == project) design { it.copy(informationArrangement = arrangement) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current?.id == project.id) _message.value = "No se pudo ubicar la fecha y el clima. Podés volver a intentar."
            } finally {
                _busy.value = null
            }
        }
    }

    fun generateProposals() {
        val project = current ?: return
        if (_busy.value != null) return
        val round = proposalRound++
        val reference = project.design.takeUnless { it == ClockDesign() }
            ?: projects.value.firstOrNull { it.id == activeId.value && it.id != project.id }?.design
            ?: projects.value.firstOrNull { it.id != project.id && it.design != ClockDesign() }?.design
        _busy.value = "Componiendo propuestas…"
        val themedFonts = StudioFonts.themedUserFonts(getApplication())
        viewModelScope.launch {
            try {
                val (w, h) = previewSize
                val analysisWidth = 72
                val analysisHeight = (analysisWidth * h / w.toFloat()).roundToInt()
                val designs = withContext(Dispatchers.Default) {
                    renderLock.withLock {
                        val (pixels, subject) = samplePhoto(project, analysisWidth, analysisHeight)
                        _autoReading.value = AutoDesign.read(subject, analysisWidth, analysisHeight)
                        _photoPalette.value = ClockColors.palette(pixels)
                        AutoDesign.propose(
                            pixels, analysisWidth, analysisHeight, subject, round, reference, themedFonts,
                            salt = proposalSalt, avoidFonts = recentFonts.toSet(), recentStyles = recentStyles,
                            count = 4, composition = _autoComposition.value, withInformation = _autoWithInfo.value,
                            subjectSide = _autoSubjectSide.value,
                        )
                    }
                }
                val previews = designs.map { proposal ->
                    val image = renderAt(w / 2, h / 2, project.copy(design = proposal.design), preview = true, updateExtras = false)
                    DesignPreview(proposal, image.asImageBitmap())
                }
                if (current?.id == project.id) {
                    recolorJob?.cancel()
                    proposalOriginals = designs
                    _proposalColors.value = emptyMap()
                    _proposals.value = previews
                    _proposalBatch.value++
                }
                designs.mapNotNull { it.design.customFont }.forEach { recentFonts.addLast(it) }
                while (recentFonts.size > 16) recentFonts.removeFirst()
                recentStyles = designs.mapNotNull { d -> AutoDesign.Style.entries.firstOrNull { it.title == d.title } }.toSet()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudieron componer las propuestas. Podés volver a intentar."
            } finally {
                _busy.value = null
            }
        }
    }

    fun chooseProposal(proposal: AutoDesign.Proposal) {
        design { proposal.design.copy(hourFormat = it.hourFormat, dateStyle = it.dateStyle) }
        _proposals.value = emptyList()
    }

    // ---------------------------------------------------------------- Aura Fusion

    private val _harmony = MutableStateFlow<Pair<ImageTraits, Harmony>?>(null)
    /** Análisis de la foto y propuesta de «Armonizar» (no se aplica sola). */
    val harmony: StateFlow<Pair<ImageTraits, Harmony>?> = _harmony.asStateFlow()

    /** Analiza la foto tal como está encuadrada y la zona donde está el reloj. */
    fun analyzePhoto() {
        val p = current ?: return
        val src = previewPhoto ?: return
        viewModelScope.launch(Dispatchers.Default) {
            val (pw, ph) = previewSize
            val w = 72
            val h = (w * ph / pw.toFloat()).roundToInt().coerceAtLeast(1)
            val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            compositor.drawPhoto(android.graphics.Canvas(small), w, h, src, p)
            val px = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
            small.recycle()
            val quad = clockQuad()
            val region = if (quad == null) floatArrayOf(0.2f, 0.2f, 0.8f, 0.4f) else {
                val xs = listOf(quad[0], quad[2], quad[4], quad[6])
                val ys = listOf(quad[1], quad[3], quad[5], quad[7])
                floatArrayOf((xs.min() / pw).coerceIn(0f, 1f), (ys.min() / ph).coerceIn(0f, 1f), (xs.max() / pw).coerceIn(0f, 1f), (ys.max() / ph).coerceIn(0f, 1f))
            }
            val traits = Fusion.analyze(px, w, h, region)
            _harmony.value = traits to Fusion.harmonize(traits)
        }
    }

    /**
     * Busca la luz de la foto (lo más luminoso: un zorro de brasas, una vela, el sol) y hace que el reloj se ilumine
     * desde ahí y con su color: reflejo y borde del lado de la luz, sombra del otro lado.
     */
    fun lightFromPhoto() {
        val p = current ?: return
        val src = previewPhoto ?: return
        viewModelScope.launch {
            val source = withContext(Dispatchers.Default) {
                val (pw, ph) = previewSize
                val w = 72
                val h = (w * ph / pw.toFloat()).roundToInt().coerceAtLeast(1)
                val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                renderLock.withLock { compositor.drawPhoto(android.graphics.Canvas(small), w, h, src, p) }
                val px = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
                small.recycle()
                PhotoLight.find(px, w, h)
            }
            if (source == null) {
                _message.value = "No encontré una luz que se destaque en la foto. Podés elegir la dirección y el color a mano."
                return@launch
            }
            val aspect = previewSize.let { it.second / it.first.toFloat() }
            design {
                it.copy(
                    lightAngle = PhotoLight.angleFrom(it.centerX, it.centerY, source, aspect),
                    lightColor = source.color, lightX = source.x, lightY = source.y,
                    lightGlow = it.lightGlow.takeIf { g -> g > 0 } ?: 35,
                    reflection = it.reflection.coerceAtLeast(30), bevel = it.bevel.coerceAtLeast(25),
                )
            }
        }
    }

    // ---------------------------------------------------------------- pincel sobre el reloj

    /** Cómo pinta el pincel ahora (herramienta, color, grosor en tamaños de letra, intensidad, suavidad). */
    data class Brush(
        val tool: PaintTool = PaintTool.LIGHT,
        val color: Int = android.graphics.Color.WHITE,
        val size: Float = 0.15f,
        val strength: Int = 50,
        val softness: Int = 70,
    )

    private val _brush = MutableStateFlow(Brush())
    val brush: StateFlow<Brush> = _brush.asStateFlow()

    /** Cuentagotas: el próximo toque en la vista previa toma ese color. */
    private val _picking = MutableStateFlow(false)
    val picking: StateFlow<Boolean> = _picking.asStateFlow()

    fun setBrush(transform: (Brush) -> Brush) { _brush.value = transform(_brush.value) }
    fun setPicking(on: Boolean) { _picking.value = on }

    private fun paintPoint(fx: Float, fy: Float): Pair<Float, Float>? {
        val p = current ?: return null
        val extras = lastExtras ?: return null
        val (w, h) = previewSize
        return query { toPaintSpace(w, h, p.design, extras, fx * w, fy * h) }
    }

    /** Radio del pincel en la vista previa (px de [previewSize]), para dibujar el círculo. */
    fun brushRadius(): Float {
        val p = current ?: return 0f
        val extras = lastExtras ?: return 0f
        val (w, h) = previewSize
        return query { paintScale(w, h, p.design, extras) } * _brush.value.size / 2f
    }

    /** Empieza un trazo donde se tocó (fracciones 0–1 de la vista previa). */
    fun beginStroke(fx: Float, fy: Float) {
        val (x, y) = paintPoint(fx, fy) ?: return
        val b = _brush.value
        val stroke = PaintStroke(b.tool, b.color, b.size, b.strength, b.softness, listOf(x, y))
        designLive { it.copy(paint = it.paint + stroke) }
    }

    /** Sigue el trazo; los puntos muy juntos no se guardan (el diseño queda liviano). */
    fun extendStroke(fx: Float, fy: Float) {
        val (x, y) = paintPoint(fx, fy) ?: return
        val last = current?.design?.paint?.lastOrNull() ?: return
        val pts = last.points
        if (pts.size >= 2) {
            val dx = x - pts[pts.size - 2]
            val dy = y - pts[pts.size - 1]
            if (dx * dx + dy * dy < (last.size * 0.12f).let { it * it }) return
        }
        designLive { d -> d.copy(paint = d.paint.dropLast(1) + last.copy(points = pts + listOf(x, y))) }
    }

    fun endStroke() = commit()

    fun undoStroke() = design { it.copy(paint = it.paint.dropLast(1)) }
    fun clearPaint() = design { it.copy(paint = emptyList()) }

    /** Cuentagotas: el color que se ve en ese punto de la vista previa pasa al pincel (modo Color). */
    fun pickColor(fx: Float, fy: Float) {
        _picking.value = false
        val bmp = _preview.value?.asAndroidBitmap() ?: return
        val x = (fx * bmp.width).roundToInt().coerceIn(0, bmp.width - 1)
        val y = (fy * bmp.height).roundToInt().coerceIn(0, bmp.height - 1)
        val c = runCatching { bmp.getPixel(x, y) }.getOrNull() ?: return
        _brush.value = _brush.value.copy(
            color = c or (0xFF shl 24),
            tool = if (_brush.value.tool == PaintTool.LIGHT) PaintTool.LIGHT else PaintTool.COLOR,
        )
    }

    /** «Poner luz a mano»: tocar o arrastrar sobre la vista previa mueve el ☀ (la luz) en vez del reloj. */
    private val _placingLight = MutableStateFlow(false)
    val placingLight: StateFlow<Boolean> = _placingLight.asStateFlow()

    fun setPlacingLight(on: Boolean) {
        _placingLight.value = on
    }

    /** Pone la luz en ([fx], [fy]) (fracciones de la pantalla): cada número se ilumina desde ahí. */
    fun placeLightLive(fx: Float, fy: Float) {
        val aspect = previewSize.let { it.second / it.first.toFloat() }
        designLive { d ->
            val x = fx.coerceIn(0f, 1f)
            val y = fy.coerceIn(0f, 1f)
            val source = PhotoLight.Source(x, y, d.lightColor, 1f)
            d.copy(
                lightX = x, lightY = y, lightAngle = PhotoLight.angleFrom(d.centerX, d.centerY, source, aspect),
                lightGlow = d.lightGlow.takeIf { it > 0 } ?: 35,
            )
        }
    }

    fun moveLightLive(dx: Float, dy: Float) {
        val d = current?.design ?: return
        val x = if (d.lightX >= 0f) d.lightX else 0.5f
        val y = if (d.lightY >= 0f) d.lightY else 0.25f
        placeLightLive(x + dx, y + dy)
    }

    /** Aplica la propuesta en un solo paso (se puede deshacer y seguir editando a mano). */
    fun applyHarmony() {
        val hm = _harmony.value?.second ?: return
        design {
            it.withMaterial(hm.material).copy(color = hm.color, accentColor = hm.accentColor, customFont = hm.fontId, lightAngle = hm.lightAngle)
        }
        _message.value = "Armonizado: ${hm.material.label}. Podés deshacerlo o seguir ajustando."
    }

    fun undo() { gestureBase = null; _history.value = _history.value?.undo() }
    fun redo() { gestureBase = null; _history.value = _history.value?.redo() }

    // ---------------------------------------------------------------- máscara

    fun detectSubject(silent: Boolean = false, onFinished: () -> Unit = {}) {
        val p = current ?: return
        if (_busy.value != null) return
        _busy.value = "Buscando el sujeto…"
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    renderLock.withLock {
                        val source = photo
                        if (source == null || current?.id != p.id) {
                            SubjectSegmenter.Result.Unavailable("El diseño se cerró")
                        } else {
                            segmenter.segment(source, p.mask.threshold)
                        }
                    }
                }
                if (current?.id != p.id) {
                    if (result is SubjectSegmenter.Result.Mask) result.alpha.recycle()
                    return@launch
                }
                when (result) {
                    is SubjectSegmenter.Result.Mask -> {
                        val sourceSize = photoSize
                        if (sourceSize == null) {
                            result.alpha.recycle()
                            return@launch
                        }
                        val (w, h) = MaskRenderer.workingSize(sourceSize.first, sourceSize.second)
                        val scaled = Bitmap.createScaledBitmap(result.alpha, w, h, true)
                        if (scaled !== result.alpha) result.alpha.recycle()
                        try {
                            repo.saveBaseMask(p.id, scaled)
                            renderLock.withLock {
                                if (current?.id == p.id) {
                                    baseMask?.recycle()
                                    baseMask = scaled
                                    maskKey = null
                                }
                            }
                            if (current?.id == p.id) {
                                edit { it.copy(autoMask = true, hasMask = true, strokes = emptyList()) }
                                if (!silent) _message.value = "Sujeto detectado. Podés retocarlo con el pincel."
                            }
                        } finally {
                            if (baseMask !== scaled) scaled.recycle()
                        }
                    }
                    is SubjectSegmenter.Result.Unavailable -> {
                        _history.value = _history.value?.let { it.replace(it.current.copy(autoMask = true)) }
                        if (!silent) _message.value = "La detección automática no está disponible en este dispositivo (necesita los servicios de Google). Marcá el sujeto con el pincel."
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!silent) _message.value = "No se pudo guardar la máscara."
            } finally {
                _busy.value = null
            }
            if (current?.id == p.id) onFinished()
        }
    }

    fun addStroke(stroke: MaskStroke) = edit { it.copy(strokes = it.strokes + stroke, hasMask = true) }

    /**
     * Selección inteligente (para agregar o, con un trazo de borrar, para quitar): recorta la foto alrededor del
     * trazo, busca el objeto con el modelo de sujetos (ML Kit, en el teléfono) a buena resolución y se queda con lo
     * que tocó el dedo. Si el modelo no ve nada ahí, ajusta a los bordes de color y textura del recorte ampliado.
     */
    fun refineStroke(stroke: MaskStroke) {
        val project = current ?: return
        if (_busy.value != null) return
        viewModelScope.launch {
            _busy.value = if (stroke.erase) "Buscando qué quitar…" else "Buscando el objeto…"
            try {
                val selection = withContext(Dispatchers.Default) {
                    val crop = renderLock.withLock {
                        val source = photo ?: return@withLock null
                        cropAround(source, stroke, baseMask)
                    } ?: return@withContext null
                    val picked = try {
                        pickWithModel(crop, stroke.erase)
                    } finally {
                        crop.bitmap.recycle()
                    }
                    picked?.let { SubjectPick.toRegion(it, crop.w, crop.h, crop.left, crop.top, crop.gridW, crop.gridH) }
                        ?: renderLock.withLock { photo?.let { edgeSelection(it, stroke, baseMask) } }
                }
                if (current == project) addStroke(stroke.copy(selection = selection))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current == project) addStroke(stroke)
            } finally {
                _busy.value = null
            }
        }
    }

    /** Recorte de la foto alrededor del trazo, en la grilla de trabajo de la máscara (lado mayor ≤ 1600). */
    private class Crop(
        val bitmap: Bitmap, val left: Int, val top: Int, val w: Int, val h: Int, val gridW: Int, val gridH: Int,
        val seeds: BooleanArray, val subject: IntArray?,
    )

    private fun cropAround(source: Bitmap, stroke: MaskStroke, base: Bitmap?): Crop? {
        val (gw, gh) = MaskRenderer.workingSize(source.width, source.height)
        val xs = stroke.points.filterIndexed { i, _ -> i % 2 == 0 }
        val ys = stroke.points.filterIndexed { i, _ -> i % 2 == 1 }
        if (xs.isEmpty()) return null
        val r = stroke.radius * maxOf(gw, gh)
        val bx0 = xs.min() * gw - r
        val bx1 = xs.max() * gw + r
        val by0 = ys.min() * gh - r
        val by1 = ys.max() * gh + r
        // Margen amplio: el objeto suele ser bastante más grande que el trazo.
        // (El respaldo por bordes toma el contorno del recorte como fondo: tiene que quedar fuera del objeto.)
        val margin = maxOf(maxOf(bx1 - bx0, by1 - by0) * 1.2f, minOf(gw, gh) * 0.33f)
        val left = (bx0 - margin).roundToInt().coerceIn(0, gw - 1)
        val top = (by0 - margin).roundToInt().coerceIn(0, gh - 1)
        val right = (bx1 + margin).roundToInt().coerceIn(left + 1, gw)
        val bottom = (by1 + margin).roundToInt().coerceIn(top + 1, gh)
        val w = right - left
        val h = bottom - top
        if (w < 8 || h < 8) return null
        val kx = source.width / gw.toFloat()
        val ky = source.height / gh.toFloat()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawBitmap(
            source,
            Rect((left * kx).roundToInt(), (top * ky).roundToInt(), (right * kx).roundToInt(), (bottom * ky).roundToInt()),
            Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG),
        )
        // Trazo y máscara automática en el mismo recorte (otra capa, para no tocar la foto).
        val layer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val lc = Canvas(layer)
            lc.translate(-left.toFloat(), -top.toFloat())
            MaskRenderer.drawStroke(lc, stroke.copy(erase = false, selection = null), gw, gh)
            val px = IntArray(w * h).also { layer.getPixels(it, 0, w, 0, 0, w, h) }
            val seeds = BooleanArray(px.size) { (px[it] ushr 24) >= 140 }
            val subject = base?.let { m ->
                layer.eraseColor(Color.TRANSPARENT)
                val c2 = Canvas(layer)
                c2.drawBitmap(
                    m,
                    Rect((left * m.width / gw.toFloat()).roundToInt(), (top * m.height / gh.toFloat()).roundToInt(),
                        (right * m.width / gw.toFloat()).roundToInt(), (bottom * m.height / gh.toFloat()).roundToInt()),
                    Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG),
                )
                IntArray(w * h).also { layer.getPixels(it, 0, w, 0, 0, w, h); for (i in it.indices) it[i] = it[i] ushr 24 }
            }
            return Crop(bmp, left, top, w, h, gw, gh, seeds, subject)
        } finally {
            layer.recycle()
        }
    }

    /** El modelo de sujetos sobre el recorte; para quitar, se busca lo que NO es sujeto bajo el dedo. */
    private suspend fun pickWithModel(crop: Crop, erase: Boolean): BooleanArray? {
        val result = SubjectSegmenter().segment(crop.bitmap, 0.5f) as? SubjectSegmenter.Result.Mask ?: return null
        val alpha = try {
            val scaled = Bitmap.createScaledBitmap(result.alpha, crop.w, crop.h, true)
            try {
                val bytes = ByteArray(scaled.rowBytes * scaled.height)
                scaled.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(bytes))
                IntArray(crop.w * crop.h) { i ->
                    val v = bytes[(i / crop.w) * scaled.rowBytes + i % crop.w].toInt() and 0xFF
                    if (erase) 255 - v else v
                }
            } finally {
                if (scaled !== result.alpha) scaled.recycle()
            }
        } finally {
            result.alpha.recycle()
        }
        return SubjectPick.touched(alpha, crop.seeds, crop.w, crop.h)
    }

    /**
     * Respaldo sin modelo: bordes de color y textura sobre la foto entera (necesita ver el fondo alrededor del
     * objeto), a 900 px de lado mayor, el doble de detalle que la versión anterior.
     */
    private fun edgeSelection(source: Bitmap, stroke: MaskStroke, base: Bitmap?): MaskRegion? {
        val k = minOf(1f, 900f / maxOf(source.width, source.height))
        val w = (source.width * k).roundToInt().coerceAtLeast(1)
        val h = (source.height * k).roundToInt().coerceAtLeast(1)
        val buffer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(buffer)
            val rect = Rect(0, 0, w, h)
            val filter = Paint(Paint.FILTER_BITMAP_FLAG)
            fun read(): IntArray = IntArray(w * h).also { buffer.getPixels(it, 0, w, 0, 0, w, h) }
            canvas.drawBitmap(source, null, rect, filter)
            val pixels = read()
            buffer.eraseColor(Color.TRANSPARENT)
            MaskRenderer.drawStroke(canvas, stroke.copy(erase = false, selection = null), w, h)
            val seedPixels = read()
            val seeds = BooleanArray(seedPixels.size) { (seedPixels[it] ushr 24) >= 140 }
            val subject = base?.let {
                buffer.eraseColor(Color.TRANSPARENT)
                canvas.drawBitmap(it, null, rect, filter)
                read().apply { for (i in indices) this[i] = this[i] ushr 24 }
            }
            return EdgeSelection.refine(pixels, seeds, w, h, subject)
        } finally {
            buffer.recycle()
        }
    }

    fun clearMask() {
        val p = current ?: return
        viewModelScope.launch {
            repo.saveBaseMask(p.id, null)
            renderLock.withLock { baseMask?.recycle(); baseMask = null; maskKey = null }
            edit { it.copy(strokes = emptyList(), hasMask = false, autoMask = true) }
        }
    }

    // ---------------------------------------------------------------- exportar / aplicar

    fun applyStatic(target: WallpaperApplier.Target) = withExport("Aplicando fondo…") { bmp ->
        val ctx = getApplication<android.app.Application>()
        _message.value = when (WallpaperApplier.applyStatic(ctx, bmp, target)) {
            WallpaperApplier.Result.APPLIED -> "Fondo aplicado. La hora queda fija en la imagen; para la hora en tiempo real usá el fondo animado."
            WallpaperApplier.Result.NEEDS_SYSTEM_SETTER -> {
                ctx.startActivity(WallpaperApplier.systemSetterIntent(ctx, bmp))
                "Elegí «Fondo de pantalla» y después «Pantalla de bloqueo»."
            }
            WallpaperApplier.Result.HOME_ALSO_CHANGED -> "Tu teléfono la puso también en Inicio. Para elegir solo el bloqueo usá «Galería › Usar como fondo»."
        }
    }

    fun saveToGallery() = withExport("Exportando…") { bmp ->
        val ok = WallpaperApplier.saveToGallery(getApplication(), bmp, "Aura-" + System.currentTimeMillis())
        _message.value = if (ok) "Guardado en Imágenes › Aura (${bmp.width}×${bmp.height})" else "No se pudo guardar la imagen"
    }

    /** Guarda, marca el diseño como activo y devuelve el intent del selector de fondos animados. */
    fun prepareLive(onReady: (Intent) -> Unit) {
        val p = current ?: return
        save {
            viewModelScope.launch {
                repo.setActive(p.id)
                onReady(WallpaperApplier.liveWallpaperIntent(getApplication()))
            }
        }
    }

    fun setActive(id: String) = viewModelScope.launch { repo.setActive(id); _message.value = "Diseño activo para el fondo animado" }

    // ---------------------------------------------------------------- modo aleatorio

    private val _rotation = MutableStateFlow(repo.rotationMode())
    /** Modo aleatorio del fondo animado: cambia entre tus diseños cada día, según la hora o cada hora. */
    val rotation: StateFlow<WallpaperRotation.Mode> = _rotation.asStateFlow()

    fun setRotation(mode: WallpaperRotation.Mode) {
        repo.setRotationMode(mode)
        _rotation.value = mode
        _message.value = when (mode) {
            WallpaperRotation.Mode.OFF -> "Modo aleatorio apagado: el fondo muestra el diseño activo."
            WallpaperRotation.Mode.DAILY -> "Cada día, un diseño distinto en el fondo."
            WallpaperRotation.Mode.TIME_OF_DAY -> "A la mañana, a la tarde y a la noche, un diseño que va con ese momento."
            WallpaperRotation.Mode.HOURLY -> "Cada hora, un diseño distinto en el fondo."
        }
    }

    /** ¿El fondo animado de Aura está puesto en el teléfono? (el modo aleatorio lo necesita). */
    fun liveWallpaperActive(): Boolean = WallpaperApplier.isLiveWallpaperActive(getApplication())

    fun liveWallpaperIntent(): Intent = WallpaperApplier.liveWallpaperIntent(getApplication())

    fun consumeMessage() { _message.value = null }

    private val _fullPreview = MutableStateFlow<ImageBitmap?>(null)
    /** Vista previa a pantalla completa (resolución real) mientras se edita; null = cerrada. */
    val fullPreview: StateFlow<ImageBitmap?> = _fullPreview.asStateFlow()

    fun openFullPreview() {
        val p = current ?: return
        viewModelScope.launch {
            _busy.value = "Preparando la vista previa…"
            try {
                _fullPreview.value = renderAt(screen.width, screen.height, p, preview = false).asImageBitmap()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudo mostrar la vista previa."
            } finally {
                _busy.value = null
            }
        }
    }

    fun closeFullPreview() { _fullPreview.value = null }

    private fun withExport(label: String, block: suspend (Bitmap) -> Unit) {
        val p = current ?: return
        viewModelScope.launch {
            _busy.value = label
            try {
                val bmp = renderAt(screen.width, screen.height, p, preview = false)
                block(bmp)
                bmp.recycle()
            } catch (e: Exception) {
                _message.value = "Error: ${e.message}"
            } finally {
                _busy.value = null
            }
        }
    }

    // ---------------------------------------------------------------- render

    private suspend fun renderPreview(p: StudioProject) {
        // Mientras se arrastra o se mueve un control: más liviana (más fluida); al soltar, nítida.
        val w = if (gestureBase != null) PREVIEW_WIDTH * 3 / 5 else PREVIEW_WIDTH
        val h = (w * screen.height / screen.width.toFloat()).roundToInt()
        val bmp = renderAt(w, h, p, preview = true)
        _preview.value = bmp.asImageBitmap()
        updateMaskOverlay(p)
    }

    private suspend fun renderAt(w: Int, h: Int, p: StudioProject, preview: Boolean, updateExtras: Boolean = true): Bitmap = withContext(Dispatchers.Default) {
        renderLock.withLock {
            val src = (if (preview) previewPhoto else photo) ?: photo ?: error("Sin foto")
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val m = currentMask(p)
            val key = listOf(w, h, preview, p.frame, p.mask, p.design.anyBehindSubject(), p.hasMask, p.strokes, baseMask)
            val subject = if (preview && key == subjectKey && subjectCache != null) {
                subjectCache
            } else {
                compositor.subjectLayer(w, h, src, m, p).also {
                    if (preview) {
                        subjectCache?.recycle()
                        subjectCache = it
                        subjectKey = key
                    }
                }
            }
            val snapshot = app.weather.cached()
            val extras = ClockExtrasBuilder.build(getApplication(), p.design, app.settings.current(), snapshot, _now.value)
            if (updateExtras) lastExtras = extras
            val tint = AtmospherePainter.tintFor(p.atmosphere, _now.value, snapshot)
            // En la vista previa las partículas las anima el editor por encima; al exportar quedan quietas.
            val resolved = p.atmosphere.resolved(snapshot?.data?.current)
            compositor.render(out, src, m, p.copy(atmosphere = resolved), extras, subject, tint = tint, particlesAt = if (preview) null else 0f)
            if (!preview) subject?.recycle()
            out
        }
    }

    /** Muestra de la foto y de su máscara en las mismas coordenadas que el fondo. Requiere renderLock. */
    private fun samplePhoto(project: StudioProject, width: Int, height: Int, tint: Int = 0): Pair<IntArray, IntArray?> {
        val src = checkNotNull(previewPhoto)
        val sample = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(sample)
            compositor.drawPhoto(canvas, width, height, src, project)
            AtmospherePainter.drawTint(canvas, tint)
            fun read() = IntArray(width * height).also { sample.getPixels(it, 0, width, 0, 0, width, height) }
            val pixels = read()
            val subject = currentMask(project)?.let { mask ->
                sample.eraseColor(Color.TRANSPARENT)
                val matrix = compositor.photoMatrix(width, height, src, project).apply {
                    preScale(src.width / mask.width.toFloat(), src.height / mask.height.toFloat())
                }
                canvas.drawBitmap(mask, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
                read().also { alpha ->
                    if (project.mask.inverted) for (i in alpha.indices) alpha[i] = alpha[i].inv()
                }
            }
            return pixels to subject
        } finally {
            sample.recycle()
        }
    }

    private fun currentMask(p: StudioProject): Bitmap? {
        if (!p.hasMask) return null
        val ph = photo ?: return null
        val key = p.strokes to baseMask
        if (key != maskKey || mask == null) {
            val (w, h) = MaskRenderer.workingSize(ph.width, ph.height)
            mask?.recycle()
            mask = MaskRenderer.render(baseMask, p.strokes, w, h)
            maskKey = key
        }
        return mask
    }

    /** Sujeto teñido de rojo translúcido para el editor de máscara. */
    private suspend fun updateMaskOverlay(p: StudioProject) = withContext(Dispatchers.Default) {
        renderLock.withLock {
            val m = currentMask(p)
            if (m == null) {
                _maskOverlay.value = null
                return@withLock
            }
            val out = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            if (p.mask.inverted) {
                c.drawColor(OVERLAY)
                c.drawBitmap(m, 0f, 0f, Paint().apply { xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
            } else {
                c.drawBitmap(m, 0f, 0f, Paint().apply { colorFilter = PorterDuffColorFilter(OVERLAY, PorterDuff.Mode.SRC_IN); color = OVERLAY })
            }
            _maskOverlay.value = out.asImageBitmap()
        }
    }

    private fun scaledCopy(src: Bitmap, maxSide: Int): Bitmap {
        val k = minOf(1f, maxSide / maxOf(src.width, src.height).toFloat())
        return if (k >= 1f) src else Bitmap.createScaledBitmap(src, (src.width * k).roundToInt().coerceAtLeast(1), (src.height * k).roundToInt().coerceAtLeast(1), true)
    }

    private fun releaseBitmaps() {
        subjectCache?.recycle(); subjectCache = null; subjectKey = null
        mask?.recycle(); mask = null; maskKey = null
        if (previewPhoto !== photo) previewPhoto?.recycle()
        previewPhoto = null
        baseMask?.recycle(); baseMask = null
        photo?.recycle(); photo = null
    }

    override fun onCleared() {
        // A canceled render can still be returning from native Canvas code.
        // Wait for its lock off the main thread before recycling its input.
        CoroutineScope(Dispatchers.Default).launch {
            renderLock.withLock { releaseBitmaps() }
        }
    }

    companion object {
        private const val PREVIEW_WIDTH = 720
        private const val PREVIEW_PHOTO_SIDE = 1800
        private const val THUMB_WIDTH = 360
        private val OVERLAY = Color.argb(150, 229, 128, 107)
    }
}
