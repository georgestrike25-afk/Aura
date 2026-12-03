package app.aura.studio.ui

import android.content.ActivityNotFoundException
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aura.R
import app.aura.core.studio.ClockInformationMode
import app.aura.core.studio.ClockInformationStyle
import app.aura.core.studio.ClockInformationSet
import app.aura.core.studio.editInformation
import app.aura.core.studio.selectedInformationMode
import app.aura.core.studio.fields
import app.aura.core.studio.informationStyle
import app.aura.core.studio.ClockMaterial
import app.aura.core.studio.StudioProject
import app.aura.core.style.Brand
import app.aura.core.style.FontChoice
import app.aura.core.studio.ClockLayout
import app.aura.core.time.DateStyle
import app.aura.core.time.HourFormat
import app.aura.studio.wallpaper.WallpaperApplier
import app.aura.ui.components.ColorSwatches
import app.aura.ui.components.LabeledRow
import app.aura.ui.components.Segmented
import app.aura.ui.theme.Aura
import kotlin.math.roundToInt

private enum class EditorTab(val label: String) {
    FRAME("Encuadre"), CLOCK("Fuente y color"), INFORMATION("Fecha y clima"), DIGITS("Cada número"), ADJUST("Tamaño y lugar"), PAINT("🖌 Pincel"),
    WARP("Deformar"), LIGHT("Luz y sombra"), EFFECTS("Material"), ATMOSPHERE("Ambiente"), DEPTH("Sujeto"), EXPORT("Listo"),
}

/** Menú en cinco grupos (lo más usado a mano); cada grupo con sus secciones. */
private enum class EditorGroup(val label: String, val tabs: List<EditorTab>) {
    PHOTO("Foto", listOf(EditorTab.FRAME, EditorTab.DEPTH, EditorTab.ATMOSPHERE)),
    CLOCK("Reloj", listOf(EditorTab.CLOCK, EditorTab.ADJUST, EditorTab.DIGITS, EditorTab.PAINT)),
    STYLE("Estilo", listOf(EditorTab.LIGHT, EditorTab.EFFECTS, EditorTab.WARP)),
    INFORMATION("Fecha y clima", listOf(EditorTab.INFORMATION)),
    DONE("Listo", listOf(EditorTab.EXPORT));

    companion object {
        fun of(tab: EditorTab) = entries.first { tab in it.tabs }
    }
}

@Composable
fun StudioEditorScreen(viewModel: StudioViewModel, projectId: String, autoDesign: Boolean, onBack: () -> Unit, onEditMask: () -> Unit) {
    LaunchedEffect(projectId) { viewModel.open(projectId, autoDesign) }
    val history by viewModel.history.collectAsStateWithLifecycle()
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val weather by viewModel.weather.collectAsStateWithLifecycle(initialValue = null)
    val proposals by viewModel.proposals.collectAsStateWithLifecycle()
    var advanced by rememberSaveable(projectId) { mutableStateOf(!autoDesign) }
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(EditorTab.CLOCK) }
    var panelOpen by rememberSaveable { mutableStateOf(true) }
    val placingLight by viewModel.placingLight.collectAsStateWithLifecycle()
    LaunchedEffect(projectId) {
        viewModel.takeStartTab()?.let { name -> EditorTab.entries.firstOrNull { it.name == name }?.let { tab = it } }
    }
    var area by remember { mutableStateOf(IntSize.Zero) }
    val context = LocalContext.current

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }
    // Solo se guarda con ✓. Al salir con cambios (o con un diseño nuevo sin guardar) se pregunta.
    var confirmLeave by remember { mutableStateOf(false) }
    val leave = {
        if (viewModel.needsSaving) confirmLeave = true else onBack()
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("¿Guardar el diseño?") },
            text = { Text("Si salís sin guardar, se pierden los cambios. Un diseño nuevo sin guardar no queda en Studio.") },
            confirmButton = {
                TextButton(onClick = { confirmLeave = false; viewModel.save { onBack() } }) { Text("Guardar") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmLeave = false }) { Text("Seguir editando") }
                    TextButton(onClick = { confirmLeave = false; viewModel.discard { onBack() } }) { Text("Descartar") }
                }
            },
        )
    }
    BackHandler(onBack = leave)
    FullScreenPreview(viewModel)

    val project = history?.current
    if (!advanced) {
        AutoDesignScreen(
            viewModel, projectId, autoDesign, busy, proposals, project, snackbar, leave,
            onApply = { proposal ->
                viewModel.chooseProposal(proposal)
                advanced = true
                tab = EditorTab.EXPORT
                viewModel.prepareLive { intent -> openLivePicker(context, intent, viewModel) }
            },
            onEdit = { proposal ->
                viewModel.chooseProposal(proposal)
                advanced = true
            },
            onAdvanced = { advanced = true },
        )
        return
    }
    // Mouse y teclado (BlueStacks, tablets con teclado): Alt + rueda = zoom de la vista, espacio + arrastrar = mover
    // la vista, flechas = mover el reloj, + / − = tamaño, Ctrl+Z / Ctrl+Y / Ctrl+S.
    var viewZoom by remember { mutableStateOf(1f) }
    var brushAt by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    var viewPan by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var spaceHeld by remember { mutableStateOf(false) }
    var altHeld by remember { mutableStateOf(false) }
    var handAt by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    var grabbing by remember { mutableStateOf(false) }
    val keyFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { keyFocus.requestFocus() } }
    var keyNudging by remember { mutableStateOf(false) }
    fun onKey(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val down = event.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
        val k = event.key
        if (k == androidx.compose.ui.input.key.Key.Spacebar) { spaceHeld = down; if (!down) grabbing = false; return true }
        if (k == androidx.compose.ui.input.key.Key.AltLeft || k == androidx.compose.ui.input.key.Key.AltRight) { altHeld = down; return false }
        if (!down) {
            if (keyNudging) { keyNudging = false; viewModel.commit() }
            return false
        }
        val step = if (event.isShiftPressed) 0.025f else 0.005f
        fun nudge(dx: Float, dy: Float) {
            keyNudging = true
            viewModel.designLive { it.copy(centerX = (it.centerX + dx).coerceIn(0f, 1f), centerY = (it.centerY + dy).coerceIn(0f, 1f)) }
        }
        when {
            event.isCtrlPressed && k == androidx.compose.ui.input.key.Key.Z -> viewModel.undo()
            event.isCtrlPressed && k == androidx.compose.ui.input.key.Key.Y -> viewModel.redo()
            event.isCtrlPressed && k == androidx.compose.ui.input.key.Key.S -> viewModel.save()
            k == androidx.compose.ui.input.key.Key.DirectionLeft -> nudge(-step, 0f)
            k == androidx.compose.ui.input.key.Key.DirectionRight -> nudge(step, 0f)
            k == androidx.compose.ui.input.key.Key.DirectionUp -> nudge(0f, -step)
            k == androidx.compose.ui.input.key.Key.DirectionDown -> nudge(0f, step)
            k == androidx.compose.ui.input.key.Key.Plus || k == androidx.compose.ui.input.key.Key.Equals || k == androidx.compose.ui.input.key.Key.NumPadAdd -> {
                keyNudging = true; viewModel.designLive { it.copy(size = it.size * 1.04f) }
            }
            k == androidx.compose.ui.input.key.Key.Minus || k == androidx.compose.ui.input.key.Key.NumPadSubtract -> {
                keyNudging = true; viewModel.designLive { it.copy(size = it.size / 1.04f) }
            }
            k == androidx.compose.ui.input.key.Key.Zero -> { viewZoom = 1f; viewPan = androidx.compose.ui.geometry.Offset.Zero }
            else -> return false
        }
        return true
    }
    Box(
        Modifier.fillMaxSize()
            .onKeyEvent { onKey(it) }
            .focusRequester(keyFocus).focusable(),
    ) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = leave) { Icon(painterResource(R.drawable.ic_ui_back), contentDescription = "Volver") }
                // El nombre va en la barra (así la foto que se edita gana alto).
                Text(
                    project?.name ?: "Editor", style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = viewModel::openFullPreview, enabled = busy == null) {
                    Icon(painterResource(R.drawable.ic_ui_preview), contentDescription = "Vista previa en pantalla completa")
                }
                var sharing by remember { mutableStateOf(false) }
                if (sharing) ShareDesignDialog(viewModel) { sharing = false }
                IconButton(onClick = { sharing = true }) { Icon(painterResource(R.drawable.ic_ui_share), contentDescription = "Compartir diseño", tint = Aura.tokens.accent) }
                IconButton(onClick = viewModel::undo, enabled = history?.canUndo == true) { Icon(painterResource(R.drawable.ic_ui_undo), contentDescription = "Deshacer") }
                IconButton(onClick = viewModel::redo, enabled = history?.canRedo == true) { Icon(painterResource(R.drawable.ic_ui_redo), contentDescription = "Rehacer") }
                IconButton(onClick = { viewModel.save() }) { Icon(painterResource(R.drawable.ic_ui_check), contentDescription = "Guardar", tint = Aura.tokens.accent) }
            }
            // Vista previa (en vertical arriba; en horizontal a la izquierda, a todo lo alto).
            val previewArea: @Composable (Modifier) -> Unit = { outer ->
            Box(
                outer.padding(horizontal = 8.dp, vertical = 4.dp).clipToBounds()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                // Tocar la foto le devuelve el teclado al editor (flechas = mover el reloj).
                                if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Press) runCatching { keyFocus.requestFocus() }
                                when (event.type) {
                                    androidx.compose.ui.input.pointer.PointerEventType.Move,
                                    androidx.compose.ui.input.pointer.PointerEventType.Enter,
                                    androidx.compose.ui.input.pointer.PointerEventType.Press -> handAt = event.changes.firstOrNull()?.position
                                    androidx.compose.ui.input.pointer.PointerEventType.Exit -> handAt = null
                                    else -> {}
                                }
                                if (spaceHeld && event.type == androidx.compose.ui.input.pointer.PointerEventType.Press) grabbing = true
                                if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Release) grabbing = false
                                // Zoom de la vista con Alt + rueda.
                                if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Scroll &&
                                    (altHeld || event.keyboardModifiers.isAltPressed)) {
                                    val dy = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                    val before = viewZoom
                                    viewZoom = (viewZoom * if (dy < 0) 1.15f else 1f / 1.15f).coerceIn(1f, 6f)
                                    viewPan = if (viewZoom <= 1f) androidx.compose.ui.geometry.Offset.Zero else viewPan * (viewZoom / before)
                                    event.changes.forEach { it.consume() }
                                } else if (spaceHeld && event.type == androidx.compose.ui.input.pointer.PointerEventType.Move) {
                                    // Espacio apretado: arrastrar mueve la vista ampliada (no el reloj).
                                    event.changes.forEach { c ->
                                        if (c.pressed) { viewPan += c.position - c.previousPosition; c.consume() }
                                    }
                                } else if (spaceHeld) {
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val ratio = viewModel.screen.width / viewModel.screen.height.toFloat()
                Box(
                    Modifier
                        .aspectRatio(ratio)
                        .graphicsLayer { scaleX = viewZoom; scaleY = viewZoom; translationX = viewPan.x; translationY = viewPan.y }
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.Black)
                        .onSizeChanged { area = it }
                        .then(if (tab == EditorTab.WARP) Modifier.cornerDrag(viewModel, area) else Modifier)
                        .then(if (tab == EditorTab.PAINT) Modifier.paintGesture(viewModel, area) { brushAt = it } else Modifier)
                        .transformGesture(
                            key = listOf(tab, placingLight),
                            onTransform = { pan, zoom, rotation ->
                                if (area.width == 0 || tab == EditorTab.WARP) return@transformGesture
                                when (tab) {
                                    EditorTab.DIGITS -> if (project?.design?.artistic?.enabled == true) {
                                        viewModel.moveDigitsLive(pan.x / area.width, pan.y / area.height, zoom, rotation)
                                    }
                                    EditorTab.INFORMATION -> viewModel.moveInfoLive(pan.x / area.width, pan.y / area.height, zoom)
                                    EditorTab.LIGHT -> if (placingLight) viewModel.moveLightLive(pan.x / area.width, pan.y / area.height)
                                        else viewModel.designLive { it.copy(size = it.size * zoom, centerX = it.centerX + pan.x / area.width, centerY = it.centerY + pan.y / area.height) }
                                    EditorTab.FRAME -> viewModel.frameLive {
                                        it.copy(zoom = it.zoom * zoom, offsetX = it.offsetX + pan.x / area.width, offsetY = it.offsetY + pan.y / area.height)
                                    }
                                    else -> viewModel.designLive {
                                        it.copy(
                                            size = it.size * zoom,
                                            centerX = it.centerX + pan.x / area.width,
                                            centerY = it.centerY + pan.y / area.height,
                                            // Giro con dos dedos (solo en Ajuste, para no girar sin querer).
                                            rotation = if (tab == EditorTab.ADJUST) it.rotation + rotation else it.rotation,
                                        )
                                    }
                                }
                            },
                            onEnd = {
                                when (tab) {
                                    EditorTab.DIGITS -> viewModel.endDigitGesture()
                                    EditorTab.INFORMATION -> viewModel.endInfoGesture()
                                    else -> viewModel.commit()
                                }
                            },
                            enabled = tab != EditorTab.WARP && tab != EditorTab.PAINT,
                            onTap = when (tab) {
                                EditorTab.DIGITS -> { off -> if (area.width > 0) viewModel.selectAt(off.x / area.width, off.y / area.height) }
                                EditorTab.INFORMATION -> { off -> if (area.width > 0) viewModel.selectInfoAt(off.x / area.width, off.y / area.height) }
                                EditorTab.LIGHT -> if (placingLight) { off -> if (area.width > 0) { viewModel.placeLightLive(off.x / area.width, off.y / area.height); viewModel.commit() } } else null
                                else -> null
                            },
                        ),
                ) {
                    preview?.let { Image(it, contentDescription = "Vista previa del fondo", modifier = Modifier.fillMaxSize()) }
                    if (tab == EditorTab.WARP && preview != null) WarpHandles(viewModel, area)
                    // Pincel: el círculo muestra el tamaño real del trazo (sigue al dedo o al mouse).
                    if (tab == EditorTab.PAINT && preview != null && area.width > 0) brushAt?.let { at ->
                        val r = viewModel.brushRadius() * area.width / viewModel.previewSize.first
                        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                            val rr = r.coerceAtLeast(3f)
                            drawCircle(Color.Black.copy(alpha = 0.6f), rr + 1.5f, at, style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                            drawCircle(Color.White, rr, at, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
                        }
                    }
                    if (tab == EditorTab.DIGITS && preview != null && project?.design?.artistic?.enabled == true) DigitOverlay(viewModel, area)
                    if (tab == EditorTab.INFORMATION && preview != null) InfoOverlay(viewModel, area)
                    // La luz: un ☀ donde está (se arrastra con «Poner luz a mano»).
                    val design = project?.design
                    if (tab == EditorTab.LIGHT && preview != null && design != null && design.lightX >= 0f && area.width > 0) {
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        Text(
                            "☀", color = Color(design.lightColor), style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.offset {
                                androidx.compose.ui.unit.IntOffset(
                                    (design.lightX * area.width - with(density) { 14.dp.toPx() }).roundToInt(),
                                    (design.lightY * area.height - with(density) { 18.dp.toPx() }).roundToInt(),
                                )
                            }.background(Color.Black.copy(alpha = 0.35f), androidx.compose.foundation.shape.CircleShape).padding(2.dp),
                        )
                    }
                    if (preview != null && project != null) {
                        val atmosphere = project.atmosphere.resolved(weather?.data?.current)
                        if (atmosphere.active) AtmosphereOverlay(atmosphere, area)
                    }
                    if (preview == null || busy != null) {
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Aura.tokens.accent)
                            busy?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
                        }
                    }
                    // La ayuda de cada pestaña se ve una sola vez: se va sola a los 5 s o al tocarla y no vuelve.
                    val hints = remember { context.getSharedPreferences("studio_hints", android.content.Context.MODE_PRIVATE) }
                    var hintVisible by remember(tab) { mutableStateOf(!hints.getBoolean(tab.name, false)) }
                    fun hideHint() { hintVisible = false; hints.edit().putBoolean(tab.name, true).apply() }
                    LaunchedEffect(tab, hintVisible) { if (hintVisible) { kotlinx.coroutines.delay(5_000); hideHint() } }
                    if (hintVisible) Surface(
                        color = Color(0x88000000), shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp).clickable { hideHint() },
                    ) {
                        Text(
                            when (tab) {
                                EditorTab.FRAME -> "Arrastrá y pellizcá para encuadrar la foto"
                                EditorTab.ADJUST -> "Dos dedos: mover, escalar y girar el reloj"
                                EditorTab.INFORMATION -> "Tocá un dato para elegirlo; arrastralo o pellizcá para cambiar su tamaño"
                                EditorTab.WARP -> "Arrastrá las esquinas doradas para deformar los números"
                                EditorTab.DIGITS -> "Tocá un número para elegirlo; arrastrá, pellizcá o girá con dos dedos"
                                EditorTab.PAINT -> "Pintá con el dedo sobre los números: luz, sombra o color"
                                else -> "Arrastrá y pellizcá para mover y escalar el reloj"
                            },
                            color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                // Manito: abierta con espacio apretado, cerrada mientras se arrastra la vista ampliada.
                handAt?.takeIf { spaceHeld }?.let { at ->
                    Text(
                        if (grabbing) "✊" else "✋", fontSize = androidx.compose.ui.unit.TextUnit(30f, androidx.compose.ui.unit.TextUnitType.Sp),
                        modifier = Modifier.align(Alignment.TopStart).offset {
                            androidx.compose.ui.unit.IntOffset((at.x - 18.dp.toPx()).toInt(), (at.y - 20.dp.toPx()).toInt())
                        },
                    )
                }
            }

            }
            // Menú y controles (en vertical abajo; en horizontal a la derecha, siempre abiertos).
            val controlsArea: @Composable ColumnScope.(Boolean) -> Unit = { wide ->
            val group = EditorGroup.of(tab)
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    EditorGroup.entries.forEach { g ->
                        val on = g == group
                        Text(
                            g.label,
                            color = if (on) Aura.tokens.onAccent else Aura.tokens.mutedText,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            style = MaterialTheme.typography.labelLarge, maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(16.dp))
                                .background(if (on) Aura.tokens.accent else Color.Transparent)
                                .clickable { tab = if (g == group) tab else g.tabs.first(); panelOpen = true }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
                // Ocultar los controles: la foto ocupa casi toda la pantalla.
                if (!wide) TextButton(onClick = { panelOpen = !panelOpen }) { Text(if (panelOpen) "▾" else "▴") }
            }
            if ((panelOpen || wide) && group.tabs.size > 1) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.tabs.forEach { t ->
                        FilterChip(
                            selected = t == tab, onClick = { tab = t }, label = { Text(t.label) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Aura.tokens.accent.copy(alpha = 0.25f)),
                        )
                    }
                }
            }

            if (panelOpen || wide) Column(
                (if (wide) Modifier.weight(1f) else Modifier.height(230.dp))
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                if (project != null) {
                    if (tab == EditorTab.CLOCK) {
                        TextButton(enabled = busy == null, onClick = {
                            viewModel.generateProposals()
                            advanced = false
                        }) { Text("Aura AutoDesign") }
                    }
                    when (tab) {
                        EditorTab.FRAME -> FramePanel(viewModel, project)
                        EditorTab.CLOCK -> ClockPanel(viewModel, project)
                        EditorTab.INFORMATION -> InformationPanel(viewModel, project, busy == null)
                        EditorTab.DIGITS -> DigitsPanel(viewModel, project)
                        EditorTab.ADJUST -> AdjustPanel(viewModel, project)
                        EditorTab.WARP -> WarpPanel(viewModel, project)
                        EditorTab.LIGHT -> LightPanel(viewModel, project)
                        EditorTab.PAINT -> PaintPanel(viewModel, project)
                        EditorTab.EFFECTS -> EffectsPanel(viewModel, project)
                        EditorTab.ATMOSPHERE -> AtmospherePanel(viewModel, project)
                        EditorTab.DEPTH -> DepthPanel(viewModel, project, onEditMask)
                        EditorTab.EXPORT -> ExportPanel(viewModel, onLive = { intent -> openLivePicker(context, intent, viewModel) })
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            }

            // Horizontal (BlueStacks, tablet): foto a la izquierda y controles a la derecha.
            val configuration = androidx.compose.ui.platform.LocalConfiguration.current
            if (configuration.screenWidthDp > configuration.screenHeightDp) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    previewArea(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(440.dp).fillMaxHeight().windowInsetsPadding(WindowInsets.navigationBars)) { controlsArea(true) }
                }
            } else {
                previewArea(Modifier.weight(1f).fillMaxWidth())
                controlsArea(false)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp))
    }
}

@Composable
internal fun StudioSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String,
    onChange: (Float) -> Unit, onDone: () -> Unit, default: Float? = null,
) {
    // Doble toque (o doble clic): vuelve al valor de fábrica o, si no tiene, al que tenía al abrir el panel.
    val initial = remember(label) { value }
    val reset = (default ?: initial).coerceIn(range.start, range.endInclusive)
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val doubleTap = Modifier.pointerInput(label, reset) {
        var lastUp = 0L
        var lastAt = androidx.compose.ui.geometry.Offset.Zero
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            runCatching { focus.requestFocus() }
            var up: androidx.compose.ui.input.pointer.PointerInputChange? = null
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) { up = change; break }
            }
            val u = up ?: return@awaitEachGesture
            val quick = u.uptimeMillis - lastUp < 350 && (u.position - lastAt).getDistance() < 48.dp.toPx()
            if (quick && u.uptimeMillis - down.uptimeMillis < 300) {
                onChange(reset)
                onDone()
                lastUp = 0L
            } else {
                lastUp = u.uptimeMillis
                lastAt = u.position
            }
        }
    }
    Column(
        Modifier.fillMaxWidth().focusRequester(focus).focusable().then(doubleTap).onPreviewKeyEvent { e ->
            // Flechas del teclado: de a 1 % del recorrido (con Mayús, de a 10 %).
            if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val step = (range.endInclusive - range.start) / if (e.isShiftPressed) 10f else 100f
            val delta = when (e.key) {
                androidx.compose.ui.input.key.Key.DirectionRight, androidx.compose.ui.input.key.Key.DirectionUp -> step
                androidx.compose.ui.input.key.Key.DirectionLeft, androidx.compose.ui.input.key.Key.DirectionDown -> -step
                else -> return@onPreviewKeyEvent false
            }
            onChange((value + delta).coerceIn(range.start, range.endInclusive))
            onDone()
            true
        },
    ) {
        LabeledRow(label) { Text(display, style = MaterialTheme.typography.titleSmall) }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range, onValueChangeFinished = onDone)
    }
}

@Composable
internal fun <T> Chips(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (v, label) ->
            FilterChip(
                selected = v == selected, onClick = { onSelect(v) }, label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Aura.tokens.accent.copy(alpha = 0.25f)),
            )
        }
    }
}

private val ELEMENT_NOTES = mapOf(
    ClockMaterial.AQUA to "Agua con reflejos ondulados y zonas translúcidas.",
    ClockMaterial.IGNIS to "Llamas ascendentes, brasas y base incandescente.",
    ClockMaterial.VENTUS to "Corrientes de aire y filamentos de niebla.",
    ClockMaterial.LUX to "Haces dorados de luz difusa.",
    ClockMaterial.TERRA to "Fibras de madera, poros y musgo entre las vetas.",
    ClockMaterial.AETHER to "Nebulosa con capas de polvo y estrellas.",
    ClockMaterial.GLACIUS to "Hielo facetado con escarcha y fisuras internas.",
    ClockMaterial.KINTSUGI to "Cerámica esmaltada con uniones doradas.",
)

internal val INKS = listOf(Brand.WHITE, Brand.MIST, Brand.SOLAR, 0xFFFF7A59.toInt(), 0xFF7FD6FF.toInt(), Brand.PETROL, Brand.NIGHT)

@Composable
private fun ColumnScope.FramePanel(vm: StudioViewModel, p: StudioProject) {
    StudioSlider("Zoom", p.frame.zoom, 1f..5f, "%.1f×".format(p.frame.zoom), { v -> vm.frameLive { it.copy(zoom = v) } }, vm::commit)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.edit { it.copy(frame = it.frame.copy(offsetX = 0f, offsetY = 0f)) } }) { Text("Centrar foto") }
        OutlinedButton(onClick = { vm.edit { it.copy(frame = app.aura.core.studio.PhotoFrame()) } }) { Text("Restablecer") }
    }
    Text(
        "La foto siempre cubre toda la pantalla (${vm.screen.width}×${vm.screen.height}); el original no se modifica.",
        style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun ColumnScope.ClockPanel(vm: StudioViewModel, p: StudioProject) {
    val d = p.design
    LabeledRow("Mostrar reloj, fecha y clima", supporting = "Apagado: solo la foto con el efecto de ambiente") {
        Switch(p.design.showClock, { v -> vm.design { it.copy(showClock = v) } })
    }
    if (!d.showClock) return
    FontPicker(selected = d.customFont, onPick = { id -> vm.design { it.copy(customFont = id) } })
    Text("Fuentes del sistema", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
    Chips(
        listOf(
            FontChoice.THIN to "Fina", FontChoice.LIGHT to "Ligera", FontChoice.REGULAR to "Normal", FontChoice.MEDIUM to "Media",
            FontChoice.BLACK to "Negra", FontChoice.CONDENSED to "Estrecha", FontChoice.SERIF to "Serif", FontChoice.MONO to "Mono",
        ),
        if (d.customFont == null) d.font else null,
    ) { f -> vm.design { it.copy(font = f!!, customFont = null) } }
    Text("Orientación", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))
    Segmented(
        listOf(ClockLayout.HORIZONTAL to "Horizontal  09:50", ClockLayout.VERTICAL to "Vertical  09 / 50"),
        d.layout, { l -> vm.design { it.copy(layout = l) } },
    )
    if (d.layout == ClockLayout.HORIZONTAL) {
        LabeledRow("Dos puntos", supporting = "Apagado: 09 50") { Switch(d.showColon, { v -> vm.design { it.copy(showColon = v) } }) }
    }
    LabeledRow("Horas en negrita") { Switch(d.boldHours, { v -> vm.design { it.copy(boldHours = v) } }) }
    // Un color, horas y minutos de distinto color, o degradé (también desde «🎨 Color» de AutoDesign).
    val colorMode = when {
        d.gradientColor != null -> 2
        d.minutesColor != null -> 1
        else -> 0
    }
    app.aura.ui.components.Segmented(
        listOf(0 to "Un color", 1 to "Combinado", 2 to "Degradé"), colorMode,
        { m ->
            vm.design {
                when (m) {
                    1 -> it.copy(minutesColor = it.gradientColor ?: Brand.SOLAR, gradientColor = null)
                    2 -> it.copy(gradientColor = it.minutesColor ?: Brand.SOLAR, minutesColor = null)
                    else -> it.copy(minutesColor = null, gradientColor = null)
                }
            }
        },
        Modifier.padding(vertical = 4.dp),
    )
    Text(if (colorMode == 1) "Horas" else if (colorMode == 2) "Desde" else "Color", style = MaterialTheme.typography.bodyMedium)
    PaletteSwatches(INKS.map { Color(it) }, Color(d.color), { c -> vm.design { it.copy(color = c.toArgb()) } }, Modifier.padding(vertical = 8.dp))
    if (colorMode == 1) {
        Text("Minutos", style = MaterialTheme.typography.bodyMedium)
        PaletteSwatches(INKS.map { Color(it) }, Color(d.minutesColor ?: d.color), { c -> vm.design { it.copy(minutesColor = c.toArgb()) } }, Modifier.padding(vertical = 8.dp))
    }
    if (colorMode == 2) {
        Text("Hasta", style = MaterialTheme.typography.bodyMedium)
        PaletteSwatches(INKS.map { Color(it) }, Color(d.gradientColor ?: d.color), { c -> vm.design { it.copy(gradientColor = c.toArgb()) } }, Modifier.padding(vertical = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Dirección", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 4.dp))
            app.aura.core.studio.ClockColors.ANGLES.forEach { (angle, arrow) ->
                FilterChip(selected = d.gradientAngle == angle, onClick = { vm.design { it.copy(gradientAngle = angle) } }, label = { Text(arrow) })
            }
        }
    }
    StudioSlider("Tamaño", d.size, 0.10f..0.50f, "${(d.size * 100).roundToInt()} %", { v -> vm.designLive { it.copy(size = v) } }, vm::commit)
    StudioSlider("Espaciado", d.letterSpacing, -0.10f..0.40f, "%.2f".format(d.letterSpacing), { v -> vm.designLive { it.copy(letterSpacing = v) } }, vm::commit)
    StudioSlider("Opacidad", d.opacity.toFloat(), 0f..100f, "${d.opacity} %", { v -> vm.designLive { it.copy(opacity = v.roundToInt()) } }, vm::commit)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.design { it.copy(centerX = 0.5f) } }) { Text("Centrar") }
        OutlinedButton(onClick = { vm.design { it.copy(centerX = 0.5f, centerY = 0.28f) } }) { Text("Arriba") }
        OutlinedButton(onClick = { vm.design { it.copy(centerX = 0.5f, centerY = 0.5f) } }) { Text("Medio") }
    }
    Segmented(listOf(HourFormat.SYSTEM to "Como la app", HourFormat.H12 to "12 h", HourFormat.H24 to "24 h"), d.hourFormat, { f -> vm.design { it.copy(hourFormat = f) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.InformationPanel(vm: StudioViewModel, project: StudioProject, ready: Boolean) {
    val d = project.design
    val mode = d.selectedInformationMode
    val arrangement = d.informationArrangement
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ClockInformationMode.entries.forEach { choice ->
            FilterChip(
                selected = mode == choice,
                enabled = ready,
                onClick = {
                    vm.design { it.copy(informationMode = choice.takeUnless { it == ClockInformationMode.ORIGINAL }) }
                    // Ubicar solo al elegir un modo con datos (abrir la pestaña no cambia el diseño).
                    if (choice != ClockInformationMode.PURE && choice != ClockInformationMode.ORIGINAL) vm.suggestInformationLayout(project.id)
                },
                label = { Text(choice.label) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Aura.tokens.accent.copy(alpha = 0.25f)),
            )
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            arrangement?.set?.description ?: "Conjuntos",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(enabled = ready, onClick = { vm.applyInformationSet() }) {
            Text(if (arrangement?.automatic == true) "Recalcular" else "Automático")
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ClockInformationSet.entries.forEachIndexed { index, set ->
            FilterChip(
                selected = arrangement?.set == set,
                enabled = ready,
                onClick = { vm.applyInformationSet(set) },
                label = { Text((index + 1).toString()) },
                modifier = Modifier.semantics { contentDescription = set.label },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Aura.tokens.accent.copy(alpha = 0.25f)),
            )
        }
    }
    if (mode == ClockInformationMode.PURE) {
        Text("Solo el reloj", style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText)
    } else if (mode == ClockInformationMode.ORIGINAL && arrangement == null) {
        Text("Para mover cada dato por separado elegí Esencial, Ambiental o Completo (o un conjunto).", style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText)
    } else {
        Text("Tocá un dato en la vista previa y arrastralo adonde quieras.", style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText)
    }
    if (mode != ClockInformationMode.PURE) {
        LabeledRow("Con el estilo del reloj", supporting = "Mismo material, luz, colores, reflejo y sombra que los números grandes") {
            Switch(d.informationLikeClock, { v -> vm.design { it.copy(informationLikeClock = v) } })
        }
        val together by vm.infoTogether.collectAsStateWithLifecycle()
        LabeledRow("Mover todo junto", supporting = "Arrastrá para reubicar la fecha y el clima completos; pellizcá para agrandarlos") {
            Switch(together, { vm.setInfoTogether(it) })
        }
    }
    val fields = mode.fields().filter { mode != ClockInformationMode.ORIGINAL || arrangement != null }
    // Colores de la foto (Aura Fusion): al dato elegido en la vista previa o, si no hay ninguno, a todos.
    val harmony by vm.harmony.collectAsStateWithLifecycle()
    val chosenInfo by vm.infoSelection.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (harmony == null) vm.analyzePhoto() }
    val photoPalette = harmony?.first?.palette.orEmpty().map { Color(it) }
    if (fields.isNotEmpty()) {
        val target = chosenInfo?.takeIf { it in fields }
        Text(
            if (target != null) "Colores de la foto para «${target.label}»" else "Colores de la foto (para todos los datos; tocá uno en la vista previa para cambiar solo ese)",
            style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(top = 6.dp),
        )
        if (photoPalette.isEmpty()) {
            Text("Analizando la foto…", style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText)
        } else {
            val current = Color((target ?: fields.first()).let { d.informationStyle(it).color } ?: d.color)
            ColorSwatches(photoPalette, current, { color ->
                vm.design { design ->
                    (target?.let(::listOf) ?: fields).fold(design) { acc, f -> acc.editInformation(f, acc.informationStyle(f).copy(color = color.toArgb())) }
                }
            }, Modifier.padding(vertical = 6.dp))
        }
    }
    fields.forEach { field ->
        val style = d.informationStyle(field)
        var expanded by rememberSaveable(field) { mutableStateOf(false) }
        fun change(live: Boolean = false, transform: (ClockInformationStyle) -> ClockInformationStyle) {
            val update: (app.aura.core.studio.ClockDesign) -> app.aura.core.studio.ClockDesign = {
                it.editInformation(field, transform(it.informationStyle(field)))
            }
            if (live) vm.designLive(update) else vm.design(update)
        }
        TextButton(onClick = { expanded = !expanded }) { Text(field.label) }
        if (expanded) {
            LabeledRow("Visible") { Switch(style.visible, { value -> change { it.copy(visible = value) } }) }
            FontPicker(selected = style.fontId, onPick = { font -> change { it.copy(fontId = font) } })
            if (photoPalette.isNotEmpty()) {
                Text("De la foto", style = MaterialTheme.typography.labelMedium, color = Aura.tokens.mutedText)
                ColorSwatches(photoPalette, Color(style.color ?: d.color), { color -> change { it.copy(color = color.toArgb()) } }, Modifier.padding(vertical = 4.dp))
                Text("Tintas", style = MaterialTheme.typography.labelMedium, color = Aura.tokens.mutedText)
            }
            PaletteSwatches(INKS.map { Color(it) }, Color(style.color ?: d.color),
                { color -> change { it.copy(color = color.toArgb()) } }, Modifier.padding(vertical = 8.dp))
            StudioSlider("Horizontal", style.x, 0f..1f, "${(style.x * 100).roundToInt()} %", { v -> change(true) { it.copy(x = v) } }, vm::commit)
            StudioSlider("Vertical", style.y, 0f..1f, "${(style.y * 100).roundToInt()} %", { v -> change(true) { it.copy(y = v) } }, vm::commit)
            StudioSlider("Tamaño", style.size, 0.015f..0.10f, "${(style.size * 100).roundToInt()} %", { v -> change(true) { it.copy(size = v) } }, vm::commit)
            StudioSlider("Opacidad", style.opacity.toFloat(), 0f..100f, "${style.opacity} %", { v -> change(true) { it.copy(opacity = v.roundToInt()) } }, vm::commit)
        }
    }
    if (mode == ClockInformationMode.ORIGINAL) {
        LabeledRow("Fecha") { Switch(d.showDate, { v -> vm.design { it.copy(showDate = v) } }) }
        if (d.showDate) {
            Segmented(
                listOf(DateStyle.TEXT to "Palabras", DateStyle.NUMERIC to "dd/mm/aaaa", DateStyle.WEEKDAY_NUMERIC to "Día + nº"),
                d.dateStyle, { f -> vm.design { it.copy(dateStyle = f) } }, Modifier.padding(bottom = 6.dp),
            )
        }
        LabeledRow("Clima de Aura", supporting = "Temperatura y ciudad de la última actualización") { Switch(d.showWeather, { v -> vm.design { it.copy(showWeather = v) } }) }
    }
}

@Composable
private fun ColumnScope.AdjustPanel(vm: StudioViewModel, p: StudioProject) {
    val d = p.design
    StudioSlider("Ancho", d.stretchX, 0.5f..2.5f, "${(d.stretchX * 100).roundToInt()} %", { v -> vm.designLive { it.copy(stretchX = v) } }, vm::commit)
    StudioSlider("Alto", d.stretchY, 0.5f..2.5f, "${(d.stretchY * 100).roundToInt()} %", { v -> vm.designLive { it.copy(stretchY = v) } }, vm::commit)
    StudioSlider("Tamaño", d.size, 0.10f..0.50f, "${(d.size * 100).roundToInt()} %", { v -> vm.designLive { it.copy(size = v) } }, vm::commit)
    StudioSlider("Separar desde el centro", d.spread, 0f..1f, "${(d.spread * 100).roundToInt()} %", { v -> vm.designLive { it.copy(spread = v) } }, vm::commit)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
        OutlinedButton(onClick = vm::fillWidth) { Text("Llenar el ancho") }
        OutlinedButton(onClick = { vm.design { it.copy(spread = 1f) } }) { Text("Hasta los bordes") }
    }
    StudioSlider("Rotación", d.rotation, -45f..45f, "${"%.1f".format(d.rotation)}°", { v -> vm.designLive { it.copy(rotation = v) } }, vm::commit)
    StudioSlider("Posición horizontal", d.centerX, 0f..1f, "${"%.1f".format(d.centerX * 100)} %", { v -> vm.designLive { it.copy(centerX = v) } }, vm::commit)
    StudioSlider("Posición vertical", d.centerY, 0f..1f, "${"%.1f".format(d.centerY * 100)} %", { v -> vm.designLive { it.copy(centerY = v) } }, vm::commit)
    Text("Ajuste fino", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
    val n = app.aura.core.studio.ClockDesign.NUDGE
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
        OutlinedButton(onClick = { vm.design { it.copy(centerX = it.centerX - n) } }) { Text("←") }
        OutlinedButton(onClick = { vm.design { it.copy(centerY = it.centerY - n) } }) { Text("↑") }
        OutlinedButton(onClick = { vm.design { it.copy(centerY = it.centerY + n) } }) { Text("↓") }
        OutlinedButton(onClick = { vm.design { it.copy(centerX = it.centerX + n) } }) { Text("→") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { vm.design { it.copy(rotation = it.rotation - 0.5f) } }) { Text("↺ 0,5°") }
        OutlinedButton(onClick = { vm.design { it.copy(rotation = it.rotation + 0.5f) } }) { Text("↻ 0,5°") }
        TextButton(onClick = { vm.design { it.copy(rotation = 0f, stretchX = 1f, stretchY = 1f) } }) { Text("Restablecer forma") }
    }
    Text(
        "Usá estos controles para encajar los números exactamente en la foto: cada flecha mueve un 0,25 % de la pantalla.",
        style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText,
    )
}

@Composable
private fun ColumnScope.WarpPanel(vm: StudioViewModel, p: StudioProject) {
    val d = p.design
    Text(
        "Arrastrá cualquiera de las 4 esquinas doradas sobre la vista previa: así podés darle perspectiva, inclinarlo o " +
            "apoyarlo sobre algo de la foto. El camaleón y los efectos siguen la deformación.",
        style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText,
    )
    Text("Perspectiva rápida", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        OutlinedButton(onClick = { vm.warpPreset("left") }) { Text("◁ Izquierda") }
        OutlinedButton(onClick = { vm.warpPreset("right") }) { Text("Derecha ▷") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.warpPreset("back") }) { Text("Al fondo") }
        OutlinedButton(onClick = { vm.warpPreset("up") }) { Text("Hacia arriba") }
    }
    TextButton(onClick = { vm.design { it.copy(warp = emptyList()) } }, enabled = d.warp.isNotEmpty()) { Text("Quitar deformación") }
}

@Composable
private fun ColumnScope.LightPanel(vm: StudioViewModel, p: StudioProject) {
    val d = p.design
    val placing by vm.placingLight.collectAsStateWithLifecycle()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
        Button(
            onClick = { vm.lightFromPhoto() },
            colors = ButtonDefaults.buttonColors(containerColor = Aura.tokens.accent, contentColor = Aura.tokens.onAccent),
        ) { Text("Tomar de la foto") }
        OutlinedButton(onClick = { vm.setPlacingLight(!placing) }) { Text(if (placing) "Listo" else "Poner luz a mano") }
    }
    if (placing) {
        Text("Tocá o arrastrá el ☀ sobre la foto hasta donde está la luz.", style = MaterialTheme.typography.bodySmall, color = Aura.tokens.accent)
    } else if (d.lightX >= 0f) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "La luz sale de un punto de la foto: cada número se ilumina de su lado.",
                style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { vm.design { it.copy(lightX = -1f, lightY = -1f) } }) { Text("Quitar") }
        }
    }
    Text("Color de la luz", style = MaterialTheme.typography.bodyMedium)
    val harmony by vm.harmony.collectAsStateWithLifecycle()
    val lightChoices = (listOf(Color.White, Color(0xFFFFB061), Color(0xFFFF7A3D), Color(0xFFFFD98A), Color(0xFF9CC8FF), Color(0xFFC9A2FF)) +
        harmony?.first?.palette.orEmpty().map { Color(it) }).distinct()
    PaletteSwatches(lightChoices, Color(d.lightColor), { c -> vm.design { it.copy(lightColor = c.toArgb()) } }, Modifier.padding(vertical = 6.dp))
    StudioSlider("Intensidad de la luz", d.lightGlow.toFloat(), 0f..100f, "${d.lightGlow}", { v -> vm.designLive { it.copy(lightGlow = v.roundToInt()) } }, vm::commit)
    StudioSlider("Sombra sobre la foto", d.castShadow.toFloat(), 0f..100f, "${d.castShadow}", { v -> vm.designLive { it.copy(castShadow = v.roundToInt()) } }, vm::commit)
    if (d.castShadow > 0) {
        StudioSlider("Largo de la sombra", d.castLength.toFloat(), 0f..100f, "${d.castLength}", { v -> vm.designLive { it.copy(castLength = v.roundToInt()) } }, vm::commit)
    }
    StudioSlider(
        "Dirección de la luz", d.lightAngle.toFloat(), 0f..359f, "${d.lightAngle}°",
        // Moverla a mano deja de usar el punto de la foto.
        { v -> vm.designLive { it.copy(lightAngle = v.roundToInt(), lightX = -1f, lightY = -1f) } }, vm::commit,
    )
}

@Composable
private fun ColumnScope.EffectsPanel(vm: StudioViewModel, p: StudioProject) {
    val d = p.design
    FusionSection(vm)
    Text("Materiales", style = MaterialTheme.typography.bodyMedium)
    Chips(ClockMaterial.entries.filterNot { it.isElement }.map { it to it.label }, d.material) { m -> vm.design { it.withMaterial(m) } }
    Text("Aura Elements", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
    Chips(ClockMaterial.entries.filter { it.isElement }.map { it to it.label }, d.material) { m -> vm.design { it.withMaterial(m) } }
    if (d.material.isElement) {
        Text(ELEMENT_NOTES[d.material].orEmpty(), style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText)
        StudioSlider("Intensidad del material", d.elementIntensity.toFloat(), 0f..100f, "${d.elementIntensity} %", { v -> vm.designLive { it.copy(elementIntensity = v.roundToInt()) } }, vm::commit)
        StudioSlider("Transparencia", (100 - d.opacity).toFloat(), 0f..90f, "${100 - d.opacity} %", { v -> vm.designLive { it.copy(opacity = 100 - v.roundToInt()) } }, vm::commit)
    }
    StudioSlider("Textura", d.textureScale.toFloat(), 0f..100f, if (d.textureScale < 34) "Fina" else if (d.textureScale < 67) "Media" else "Grande", { v -> vm.designLive { it.copy(textureScale = v.roundToInt()) } }, vm::commit)
    LabeledRow("Camaleón", supporting = "Los números toman los colores de la foto que tienen detrás") {
        Switch(d.chameleon > 0, { v -> vm.design { it.copy(chameleon = if (v) 85 else 0) } })
    }
    if (d.chameleon > 0) {
        StudioSlider("Mimetización", d.chameleon.toFloat(), 1f..100f, "${d.chameleon} %", { v -> vm.designLive { it.copy(chameleon = v.roundToInt()) } }, vm::commit)
        StudioSlider(
            "Aclarar / oscurecer", d.chameleonLift.toFloat(), -100f..100f,
            if (d.chameleonLift > 0) "+${d.chameleonLift}" else "${d.chameleonLift}",
            { v -> vm.designLive { it.copy(chameleonLift = v.roundToInt()) } }, vm::commit,
        )
    }
    if (d.material == ClockMaterial.METAL || d.material == ClockMaterial.NEON || d.material == ClockMaterial.STONE) {
        Text(if (d.material == ClockMaterial.NEON) "Color del neón" else "Tinte", style = MaterialTheme.typography.bodyMedium)
        PaletteSwatches(INKS.map { Color(it) }, Color(d.accentColor), { c -> vm.design { it.copy(accentColor = c.toArgb()) } }, Modifier.padding(vertical = 8.dp))
    }
    StudioSlider("Sombra", d.shadow.toFloat(), 0f..100f, "${d.shadow}", { v -> vm.designLive { it.copy(shadow = v.roundToInt()) } }, vm::commit)
    StudioSlider("Profundidad (relieve)", d.depth.toFloat(), 0f..100f, "${d.depth}", { v -> vm.designLive { it.copy(depth = v.roundToInt()) } }, vm::commit)
    StudioSlider("Bisel", d.bevel.toFloat(), 0f..100f, "${d.bevel}", { v -> vm.designLive { it.copy(bevel = v.roundToInt()) } }, vm::commit)
    StudioSlider("Reflejo", d.reflection.toFloat(), 0f..100f, "${d.reflection}", { v -> vm.designLive { it.copy(reflection = v.roundToInt()) } }, vm::commit)
    StudioSlider("Brillo", d.glow.toFloat(), 0f..100f, "${d.glow}", { v -> vm.designLive { it.copy(glow = v.roundToInt()) } }, vm::commit)
}

@Composable
private fun ColumnScope.DepthPanel(vm: StudioViewModel, p: StudioProject, onEditMask: () -> Unit) {
    LayersSection(vm, p, onEditMask)
    LabeledRow("Sujeto delante del reloj", supporting = if (p.hasMask) "Máscara lista" else "Todavía no hay máscara") {
        Switch(p.design.behindSubject, { v -> vm.design { it.copy(behindSubject = v) } }, enabled = p.hasMask)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        Button(
            onClick = { vm.detectSubject() },
            colors = ButtonDefaults.buttonColors(containerColor = Aura.tokens.accent, contentColor = Aura.tokens.onAccent),
        ) {
            Icon(painterResource(R.drawable.ic_ui_auto), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Detectar sujeto")
        }
        OutlinedButton(onClick = onEditMask) {
            Icon(painterResource(R.drawable.ic_ui_brush), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Editar a mano")
        }
    }
    StudioSlider("Suavizado de bordes", p.mask.feather.toFloat(), 0f..30f, "${p.mask.feather}", { v -> vm.live { it.copy(mask = it.mask.copy(feather = v.roundToInt())) } }, vm::commit)
    StudioSlider(
        "Borde del sujeto", p.mask.grow.toFloat(), -20f..20f,
        when { p.mask.grow > 0 -> "Expandir +${p.mask.grow}"; p.mask.grow < 0 -> "Contraer ${p.mask.grow}"; else -> "Exacto" },
        { v -> vm.live { it.copy(mask = it.mask.copy(grow = v.roundToInt())) } }, vm::commit,
    )
    LabeledRow("Invertir máscara") { Switch(p.mask.inverted, { v -> vm.edit { it.copy(mask = it.mask.copy(inverted = v)) } }) }
    if (p.hasMask) TextButton(onClick = vm::clearMask) { Text("Quitar máscara") }
    Text(
        "La detección usa ML Kit en el teléfono: la foto no se sube a ningún servidor. Si no está disponible, pintá el sujeto con el pincel.",
        style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText,
    )
}

@Composable
private fun ColumnScope.ExportPanel(vm: StudioViewModel, onLive: (android.content.Intent) -> Unit) {
    val context = LocalContext.current
    val liveActive = remember { WallpaperApplier.isLiveWallpaperActive(context) }
    var sharing by remember { mutableStateOf(false) }
    if (sharing) ShareDesignDialog(vm) { sharing = false }
    OutlinedButton(onClick = { sharing = true }, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Icon(painterResource(R.drawable.ic_ui_share), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
        Text("Compartir este diseño")
    }
    Text(
        if (liveActive) "✓ El fondo animado de Aura está activo: la hora avanza sola." else "Ahora no está activo el fondo animado de Aura.",
        style = MaterialTheme.typography.bodySmall,
        color = if (liveActive) Aura.tokens.accent else Aura.tokens.mutedText,
        modifier = Modifier.padding(bottom = 8.dp),
    )
    Button(
        onClick = { vm.prepareLive(onLive) },
        modifier = Modifier.fillMaxWidth().height(52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Aura.tokens.accent, contentColor = Aura.tokens.onAccent),
    ) { Text("Fondo animado · hora en tiempo real") }
    Text("Fondo estático (la hora queda fija en la imagen)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.applyStatic(WallpaperApplier.Target.HOME) }) { Text("Inicio") }
        OutlinedButton(onClick = { vm.applyStatic(WallpaperApplier.Target.LOCK) }) { Text("Bloqueo") }
        OutlinedButton(onClick = { vm.applyStatic(WallpaperApplier.Target.BOTH) }) { Text("Ambas") }
    }
    OutlinedButton(onClick = vm::saveToGallery, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Icon(painterResource(R.drawable.ic_ui_image), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
        Text("Guardar en Galería (${vm.screen.width}×${vm.screen.height})")
    }
    Text(
        "El fondo animado redibuja el reloj una vez por minuto y se detiene cuando no se ve. En Samsung, la pantalla de bloqueo " +
            "puede no admitir fondos animados de otras apps: usá «Bloqueo» para una imagen estática.",
        style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(top = 10.dp),
    )
}


/** Tiradores dorados en las 4 esquinas del reloj (modo «Deformar»). */
@Composable
private fun WarpHandles(vm: StudioViewModel, area: IntSize) {
    val history by vm.history.collectAsStateWithLifecycle()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val quad = remember(history?.current?.design, preview) { vm.clockQuad() } ?: return
    val (pw, _) = vm.previewSize
    val k = if (pw > 0) area.width / pw.toFloat() else 1f
    val accent = Aura.tokens.accent
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(quad[0] * k, quad[1] * k)
            for (i in 1 until 4) lineTo(quad[i * 2] * k, quad[i * 2 + 1] * k)
            close()
        }
        drawPath(path, accent.copy(alpha = 0.8f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
        for (i in 0 until 4) {
            val c = androidx.compose.ui.geometry.Offset(quad[i * 2] * k, quad[i * 2 + 1] * k)
            drawCircle(Color.Black.copy(alpha = 0.35f), radius = 13.dp.toPx(), center = c)
            drawCircle(accent, radius = 10.dp.toPx(), center = c)
        }
    }
}

/** Arrastre de la esquina más cercana al dedo; un paso de deshacer por gesto. */
private fun Modifier.cornerDrag(vm: StudioViewModel, area: IntSize): Modifier = pointerInput(area) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val quad = vm.clockQuad() ?: return@awaitEachGesture
        val (pw, ph) = vm.previewSize
        val k = if (pw > 0) area.width / pw.toFloat() else 1f
        val corner = (0 until 4).minByOrNull { i ->
            val dx = quad[i * 2] * k - down.position.x
            val dy = quad[i * 2 + 1] * k - down.position.y
            dx * dx + dy * dy
        } ?: return@awaitEachGesture
        do {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull() ?: break
            val delta = change.positionChange()
            if (delta != androidx.compose.ui.geometry.Offset.Zero && area.width > 0) {
                vm.designLive {
                    it.copy(warp = app.aura.core.studio.ClockDesign.movedCorner(it.warp, corner, delta.x / area.width, delta.y / area.height))
                }
                change.consume()
            }
        } while (event.changes.any { it.pressed })
        vm.commit()
    }
}

/**
 * «🎨 Color» de AutoDesign: el mismo diseño con otro color (uno solo, horas y minutos de distinto color o un
 * degradé) y, si se quiere, otro material. Siempre se aplica sobre la propuesta original.
 */
@Composable
private fun ProposalColorPanel(
    vm: StudioViewModel, index: Int, coloring: app.aura.core.studio.ClockColoring, photo: List<Int>,
    onClose: () -> Unit, modifier: Modifier = Modifier,
) {
    val set = { c: app.aura.core.studio.ClockColoring -> vm.recolorProposal(index, c) }
    // En Combinado y Degradé, cuál de los dos colores se está eligiendo.
    var slot by remember(index) { mutableStateOf(0) }
    // «Volver al original» y «Listo» quedan fijos abajo; lo de arriba se desplaza si no entra.
    Column(
        modifier.clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Color.Gray.copy(alpha = 0.6f)))
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Color del reloj", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.surpriseColors(index) }) { Text("🎲 Otro al azar", color = Aura.tokens.accent) }
        }
        app.aura.ui.components.Segmented(
            app.aura.core.studio.ColorMode.entries.map { it to it.label }, coloring.mode,
            { mode ->
                // Al salir de «Original» se arranca con colores de la foto.
                val seeded = if (coloring.mode == app.aura.core.studio.ColorMode.ORIGINAL) coloring.copy(
                    first = photo.getOrNull(0) ?: app.aura.core.studio.ClockColors.CLASSICS[0],
                    second = photo.getOrNull(1) ?: app.aura.core.studio.ClockColors.CLASSICS[2],
                ) else coloring
                slot = 0
                set(seeded.copy(mode = mode))
            },
            Modifier.padding(vertical = 6.dp),
        )
        val mode = coloring.mode
        if (mode == app.aura.core.studio.ColorMode.ORIGINAL) {
            Text(
                "Así salió la propuesta. Elegí «Un color», «Combinado» o «Degradé» para cambiarle el color; el diseño queda igual.",
                style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(vertical = 6.dp),
            )
        } else {
            if (mode != app.aura.core.studio.ColorMode.SINGLE) {
                val names = if (mode == app.aura.core.studio.ColorMode.COMBINED) "Horas" to "Minutos" else "Desde" to "Hasta"
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(0 to names.first, 1 to names.second).forEach { (i, name) ->
                        val c = if (i == 0) coloring.first else coloring.second
                        Row(
                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                                .border(1.5.dp, if (slot == i) Aura.tokens.accent else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable { slot = i }.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(24.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(c)).border(1.dp, Color.White.copy(alpha = 0.25f), androidx.compose.foundation.shape.CircleShape))
                            Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
            val chosen = if (mode == app.aura.core.studio.ColorMode.SINGLE || slot == 0) coloring.first else coloring.second
            val pick = { c: Int -> set(if (mode == app.aura.core.studio.ColorMode.SINGLE || slot == 0) coloring.copy(first = c) else coloring.copy(second = c)) }
            if (photo.isNotEmpty()) {
                PanelLabel("DE LA FOTO")
                SwatchRow(photo, chosen, pick)
            }
            PanelLabel("CLÁSICOS")
            SwatchRow(app.aura.core.studio.ClockColors.CLASSICS, chosen, pick)
            if (mode == app.aura.core.studio.ColorMode.GRADIENT) {
                PanelLabel("DIRECCIÓN")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    app.aura.core.studio.ClockColors.ANGLES.forEach { (angle, arrow) ->
                        FilterChip(
                            selected = coloring.angle == angle, onClick = { set(coloring.copy(angle = angle)) }, label = { Text(arrow) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Aura.tokens.accent.copy(alpha = 0.25f)),
                        )
                    }
                }
            }
        }
        PanelLabel("MATERIAL")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = coloring.material == null, onClick = { set(coloring.copy(material = null)) }, label = { Text("Como está") },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Aura.tokens.accent.copy(alpha = 0.25f)),
            )
            app.aura.core.studio.ClockColors.MATERIALS.forEach { m ->
                FilterChip(
                    selected = coloring.material == m, onClick = { set(coloring.copy(material = m)) }, label = { Text(m.label) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Aura.tokens.accent.copy(alpha = 0.25f)),
                )
            }
        }
    }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { slot = 0; set(app.aura.core.studio.ClockColoring()) }, modifier = Modifier.weight(1f)) { Text("Volver al original") }
            Button(
                onClick = onClose, modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Aura.tokens.accent, contentColor = Aura.tokens.onAccent),
            ) { Text("Listo", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun PanelLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = Aura.tokens.mutedText,
        modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
    )
}

/** Fila de colores redondos; el elegido lleva un aro dorado. */
@Composable
private fun SwatchRow(colors: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        colors.forEach { c ->
            val on = c == selected
            Box(
                Modifier.size(38.dp).border(2.dp, if (on) Aura.tokens.accent else Color.Transparent, androidx.compose.foundation.shape.CircleShape)
                    .padding(4.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(c))
                    .border(1.dp, Color.White.copy(alpha = 0.25f), androidx.compose.foundation.shape.CircleShape)
                    .clickable { onPick(c) }
                    .semantics { contentDescription = "Color #" + Integer.toHexString(c).takeLast(6).uppercase() },
            )
        }
    }
}

/** Vista previa a pantalla completa, a la resolución real, tal como va a quedar el fondo. Se cierra tocándola. */
@Composable
private fun FullScreenPreview(vm: StudioViewModel) {
    val image by vm.fullPreview.collectAsStateWithLifecycle()
    val img = image ?: return
    androidx.compose.ui.window.Dialog(
        onDismissRequest = vm::closeFullPreview,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        app.aura.signature.FullScreenDialogWindowPublic()
        Box(
            Modifier.fillMaxSize().background(Color.Black).clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null, onClick = vm::closeFullPreview,
            ),
        ) {
            Image(img, contentDescription = "Vista previa en pantalla completa", contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxSize())
            Surface(color = Color(0x88000000), shape = RoundedCornerShape(10.dp), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)) {
                Text("Tocá para volver a editar", color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }
    }
}

/**
 * Abre el selector del fondo animado de Aura. Algunos teléfonos no tienen el selector directo: se prueba con la lista
 * de fondos animados y después con los ajustes de fondo. Nunca se pone un fondo fijo en su lugar sin avisar
 * (antes se ponía uno en Inicio y parecía que el fondo de bloqueo «se copiaba» a la pantalla de inicio).
 */
private fun openLivePicker(context: android.content.Context, intent: android.content.Intent, vm: StudioViewModel) {
    val tries = listOf(
        intent,
        android.content.Intent(android.app.WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER),
        android.content.Intent(android.content.Intent.ACTION_SET_WALLPAPER),
    )
    val opened = tries.any { i ->
        try { context.startActivity(i); true } catch (e: ActivityNotFoundException) { false }
    }
    if (!opened) vm.notify("Tu teléfono no deja elegir fondos animados desde otra app: buscá «Aura» en Ajustes › Fondo de pantalla.")
}


/**
 * Aura AutoDesign: lee la composición de la foto (se puede cambiar a mano), propone 4 diseños dentro de esa
 * composición, con solo la hora o con fecha y clima, y se ven de a uno, grandes, deslizando a los costados.
 * El que está a la vista es el que se aplica o se edita.
 */
@Composable
private fun AutoDesignScreen(
    viewModel: StudioViewModel, projectId: String, autoDesign: Boolean, busy: String?,
    proposals: List<StudioViewModel.DesignPreview>, project: StudioProject?, snackbar: SnackbarHostState,
    leave: () -> Unit, onApply: (app.aura.core.studio.AutoDesign.Proposal) -> Unit,
    onEdit: (app.aura.core.studio.AutoDesign.Proposal) -> Unit, onAdvanced: () -> Unit,
) {
    val reading by viewModel.autoReading.collectAsStateWithLifecycle()
    val chosen by viewModel.autoComposition.collectAsStateWithLifecycle()
    val withInfo by viewModel.autoWithInfo.collectAsStateWithLifecycle()
    val manualSide by viewModel.autoSubjectSide.collectAsStateWithLifecycle()
    val composition = chosen ?: reading?.composition
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        // Encabezado compacto: volver, título y un resumen plegable con las opciones (así la propuesta se ve grande).
        var options by rememberSaveable { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = leave) { Icon(painterResource(R.drawable.ic_ui_back), contentDescription = "Volver") }
            Text("AutoDesign", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            val side = manualSide ?: reading?.let { -it.freeSide }
            val summary = listOfNotNull(
                composition?.chip ?: "Elegí composición",
                side?.takeIf { composition == app.aura.core.studio.AutoDesign.Composition.SIDE }?.let { if (it < 0) "sujeto a la izq." else "sujeto a la der." },
                if (withInfo) "con fecha" else "solo hora",
            ).joinToString(" · ")
            TextButton(onClick = { options = !options }) { Text(summary + if (options) "  ▴" else "  ▾", maxLines = 1) }
        }
        if (options) {
            Text(
                composition?.let { app.aura.core.studio.AutoDesign.explain(it, reading, manualSide) }
                    ?: app.aura.core.studio.AutoDesign.explain(app.aura.core.studio.AutoDesign.Composition.CENTER, null),
                style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, maxLines = 2,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                app.aura.core.studio.AutoDesign.Composition.entries.forEach { c ->
                    FilterChip(
                        selected = c == composition, enabled = busy == null,
                        onClick = { viewModel.setAutoComposition(if (c == reading?.composition) null else c) },
                        label = { Text(c.chip) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Aura.tokens.accent.copy(alpha = 0.25f)),
                    )
                }
            }
            // «Lateral»: se puede indicar de qué lado está el sujeto (si no se detectó, o para cambiarlo).
            if (composition == app.aura.core.studio.AutoDesign.Composition.SIDE) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("El sujeto está a la", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 10.dp))
                    app.aura.ui.components.Segmented(
                        listOf(-1 to "Izquierda", 1 to "Derecha"), manualSide ?: reading?.let { -it.freeSide },
                        { viewModel.setAutoSubjectSide(it ?: return@Segmented) }, Modifier.weight(1f), enabled = busy == null,
                    )
                }
            }
            app.aura.ui.components.Segmented(
                listOf(false to "Solo la hora", true to "Con fecha y clima"), withInfo, { viewModel.setAutoWithInfo(it) },
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), enabled = busy == null,
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                proposals.isNotEmpty() -> ProposalPager(viewModel, proposals, busy, onApply, onEdit, onAdvanced)
                busy != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(busy, Modifier.padding(top = 8.dp))
                }
                project?.id == projectId -> OutlinedButton(onClick = viewModel::generateProposals) { Text("Crear propuestas") }
                else -> OutlinedButton(onClick = { viewModel.open(projectId, autoDesign) }) { Text("Volver a intentar") }
            }
        }
        if (proposals.isNotEmpty() && project?.hasMask == false) {
            Text(
                "Para ubicar el reloj según el sujeto: Avanzado → Foto → Sujeto → «Detectar sujeto».",
                style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        SnackbarHost(snackbar)
    }
}

@Composable
private fun ProposalPager(
    viewModel: StudioViewModel, proposals: List<StudioViewModel.DesignPreview>, busy: String?,
    onApply: (app.aura.core.studio.AutoDesign.Proposal) -> Unit, onEdit: (app.aura.core.studio.AutoDesign.Proposal) -> Unit,
    onAdvanced: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        val pager = androidx.compose.foundation.pager.rememberPagerState { proposals.size }
        val batch by viewModel.proposalBatch.collectAsStateWithLifecycle()
        val colorings by viewModel.proposalColors.collectAsStateWithLifecycle()
        val photoPalette by viewModel.photoPalette.collectAsStateWithLifecycle()
        // «🎨 Color»: panel para cambiarle el color y el material a la propuesta que se ve.
        var colorOpen by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(batch) { colorOpen = false }
        // Tocar la propuesta la muestra a pantalla completa, como quedaría de fondo.
        // A pantalla completa se pasa de una propuesta a otra deslizando a los costados; al cerrar, AutoDesign
        // queda en la última que se vio.
        var fullView by remember { mutableStateOf<Int?>(null) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        fullView?.let { start ->
            val fullPager = androidx.compose.foundation.pager.rememberPagerState(initialPage = start) { proposals.size }
            val close = {
                val page = fullPager.currentPage
                fullView = null
                scope.launch { pager.scrollToPage(page) }
                Unit
            }
            androidx.compose.ui.window.Dialog(
                onDismissRequest = close,
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            ) {
                app.aura.signature.FullScreenDialogWindowPublic()
                Box(Modifier.fillMaxSize().background(Color.Black).semantics { contentDescription = "Vista previa de la propuesta" }) {
                    androidx.compose.foundation.pager.HorizontalPager(fullPager, Modifier.fillMaxSize()) { page ->
                        Image(
                            proposals[page].image, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().clickable { close() },
                        )
                    }
                    // Tanda nueva sin salir de la pantalla completa: vuelve a la primera.
                    LaunchedEffect(batch) { if (batch > 0) fullPager.scrollToPage(0) }
                    // «Sorpréndeme» discreto: vidrio oscuro y borde dorado finito, para no tapar la vista previa.
                    Text(
                        if (busy != null) "Componiendo…" else "✦ Sorpréndeme",
                        color = Aura.tokens.accent, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelLarge.copy(
                            shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 6f),
                        ),
                        modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(bottom = 58.dp).clip(RoundedCornerShape(20.dp))
                            .background(Color.Black.copy(alpha = 0.32f))
                            .border(1.dp, Aura.tokens.accent.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                            .clickable(enabled = busy == null) { viewModel.generateProposals() }
                            .padding(horizontal = 18.dp, vertical = 8.dp)
                            .semantics { contentDescription = "Sorpréndeme" },
                    )
                    Text(
                        "${fullPager.currentPage + 1} de ${proposals.size}",
                        color = Color.White, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(bottom = 16.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.45f))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
        }
        // Tanda nueva: vuelve a la primera (recolorear una propuesta no la cambia de lugar).
        LaunchedEffect(batch) { pager.scrollToPage(0) }
        // Se desliza hacia arriba y abajo; solo se mueven las imágenes (se asoman la anterior y la siguiente).
        val pagerView: @Composable (Modifier) -> Unit = { mod ->
            androidx.compose.foundation.pager.VerticalPager(
                pager, mod,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = if (colorOpen) 6.dp else 14.dp), pageSpacing = 10.dp,
            ) { page ->
                val choice = proposals[page]
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(Modifier.aspectRatio(viewModel.screen.width / viewModel.screen.height.toFloat(), matchHeightConstraintsFirst = true)) {
                        Image(
                            choice.image, contentDescription = choice.proposal.title,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).clickable { fullView = page },
                        )
                        val on = colorOpen && page == pager.currentPage
                        Text(
                            "🎨 Color", color = if (on) Aura.tokens.accent else Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).clip(RoundedCornerShape(18.dp))
                                .background(Color.Black.copy(alpha = 0.45f))
                                .border(1.dp, if (on) Aura.tokens.accent else Color.White.copy(alpha = 0.3f), RoundedCornerShape(18.dp))
                                .clickable(enabled = busy == null) {
                                    if (page != pager.currentPage) scope.launch { pager.animateScrollToPage(page) }
                                    colorOpen = !on
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .semantics { contentDescription = "Color del reloj" },
                        )
                    }
                }
            }
        }
        val current = proposals.getOrNull(pager.currentPage) ?: proposals.first()
        val wide = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
        if (colorOpen) {
            val panel: @Composable (Modifier) -> Unit = { mod ->
                ProposalColorPanel(
                    viewModel, pager.currentPage, colorings[pager.currentPage] ?: app.aura.core.studio.ClockColoring(),
                    photoPalette, onClose = { colorOpen = false }, modifier = mod,
                )
            }
            // En horizontal (BlueStacks, tablets) el panel va a la derecha; en vertical, abajo.
            if (wide) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    pagerView(Modifier.weight(1f).fillMaxHeight())
                    panel(Modifier.width(440.dp).fillMaxHeight())
                }
            } else {
                pagerView(Modifier.weight(1f).fillMaxWidth())
                panel(Modifier.fillMaxWidth().heightIn(max = 460.dp))
            }
            return@Column
        }
        pagerView(Modifier.weight(1f).fillMaxWidth())
        val fontLabel = current.proposal.design.customFont?.let { id -> app.aura.studio.render.StudioFonts.all.firstOrNull { it.id == id }?.label }
        // Una sola línea: qué propuesta es y cuál de las 4 (deslizando hacia arriba se ven las otras).
        Text(
            listOfNotNull(current.proposal.title, fontLabel).joinToString(" · ") + "   ${pager.currentPage + 1} de ${proposals.size} ↕",
            style = MaterialTheme.typography.titleSmall, maxLines = 1,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 2.dp),
        )
        // Arriba: «Sorpréndeme» (dorado, trae otra tanda todas las veces que se quiera) y «Editar»;
        // abajo: «Aplicar» y «Avanzado».
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                enabled = busy == null, onClick = viewModel::generateProposals, modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Aura.tokens.accent, contentColor = Aura.tokens.onAccent),
            ) { Text(if (busy != null) "Componiendo…" else "✦ Sorpréndeme", fontWeight = FontWeight.SemiBold) }
            OutlinedButton(enabled = busy == null, onClick = { onEdit(current.proposal) }, modifier = Modifier.weight(1f)) { Text("Editar") }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = busy == null, onClick = { onApply(current.proposal) }, modifier = Modifier.weight(1f)) { Text("Aplicar") }
            OutlinedButton(enabled = busy == null, onClick = onAdvanced, modifier = Modifier.weight(1f)) { Text("Avanzado") }
        }
    }
}


/** Pincel: un dedo (o el mouse) pinta; el cuentagotas toma el color del punto tocado. */
private fun Modifier.paintGesture(vm: StudioViewModel, area: IntSize, onCursor: (androidx.compose.ui.geometry.Offset?) -> Unit): Modifier =
    pointerInput(area) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull() ?: continue
                if (area.width == 0 || area.height == 0) continue
                when (event.type) {
                    androidx.compose.ui.input.pointer.PointerEventType.Move,
                    androidx.compose.ui.input.pointer.PointerEventType.Enter -> if (!change.pressed) onCursor(change.position)
                    androidx.compose.ui.input.pointer.PointerEventType.Exit -> onCursor(null)
                    androidx.compose.ui.input.pointer.PointerEventType.Press -> {
                        // Más de un dedo o botón derecho/medio: no pinta (se usa para mover la vista).
                        if (event.changes.size > 1 || event.buttons.isSecondaryPressed || event.buttons.isTertiaryPressed) continue
                        val fx = change.position.x / area.width
                        val fy = change.position.y / area.height
                        change.consume()
                        onCursor(change.position)
                        if (vm.picking.value) {
                            vm.pickColor(fx, fy)
                            continue
                        }
                        vm.beginStroke(fx, fy)
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == change.id } ?: break
                            if (!c.pressed) break
                            c.consume()
                            onCursor(c.position)
                            vm.extendStroke(c.position.x / area.width, c.position.y / area.height)
                        }
                        vm.endStroke()
                        if (change.type == androidx.compose.ui.input.pointer.PointerType.Touch) onCursor(null)
                    }
                    else -> Unit
                }
            }
        }
    }

@Composable
private fun ColumnScope.PaintPanel(vm: StudioViewModel, p: StudioProject) {
    val brush by vm.brush.collectAsStateWithLifecycle()
    val picking by vm.picking.collectAsStateWithLifecycle()
    Text(
        "Pintá sobre los números: lo pintado queda solo dentro del reloj y lo acompaña si lo movés.",
        style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(top = 4.dp),
    )
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        app.aura.core.studio.PaintTool.entries.forEach { t ->
            FilterChip(
                selected = brush.tool == t,
                onClick = {
                    vm.setBrush { b ->
                        // La luz empieza blanca; el color conserva el último elegido.
                        val color = if (t == app.aura.core.studio.PaintTool.LIGHT && b.tool != t) android.graphics.Color.WHITE else b.color
                        b.copy(tool = t, color = color)
                    }
                },
                label = { Text(t.label) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Aura.tokens.accent.copy(alpha = 0.25f)),
            )
        }
    }
    if (brush.tool == app.aura.core.studio.PaintTool.LIGHT || brush.tool == app.aura.core.studio.PaintTool.COLOR) {
        Text(if (brush.tool == app.aura.core.studio.PaintTool.LIGHT) "Color de la luz" else "Color", style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
            val choices = (if (brush.tool == app.aura.core.studio.PaintTool.LIGHT) listOf(Color.White, Color(0xFFFFD98A), Color(0xFFFFB061), Color(0xFF9CC8FF))
                else INKS.map { Color(it) }).let { if (Color(brush.color) in it) it else listOf(Color(brush.color)) + it }
            PaletteSwatches(choices, Color(brush.color), { c -> vm.setBrush { it.copy(color = c.toArgb()) } })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { vm.setPicking(!picking) },
                colors = if (picking) ButtonDefaults.outlinedButtonColors(containerColor = Aura.tokens.accent.copy(alpha = 0.25f)) else ButtonDefaults.outlinedButtonColors(),
            ) { Text(if (picking) "💧 Tocá la foto…" else "💧 Cuentagotas") }
        }
    }
    StudioSlider("Tamaño", brush.size, 0.02f..0.8f, "${(brush.size * 100).roundToInt()}", { v -> vm.setBrush { it.copy(size = v) } }, {}, default = 0.15f)
    StudioSlider("Intensidad", brush.strength.toFloat(), 0f..100f, "${brush.strength} %", { v -> vm.setBrush { it.copy(strength = v.roundToInt()) } }, {}, default = 50f)
    StudioSlider("Suavidad", brush.softness.toFloat(), 0f..100f, "${brush.softness} %", { v -> vm.setBrush { it.copy(softness = v.roundToInt()) } }, {}, default = 70f)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
        OutlinedButton(onClick = { vm.undoStroke() }, enabled = p.design.paint.isNotEmpty()) { Text("Deshacer trazo") }
        TextButton(onClick = { vm.clearPaint() }, enabled = p.design.paint.isNotEmpty()) { Text("Borrar todo lo pintado") }
    }
}

/** Paleta completa: tono (barra de colores) y luz/saturación (cuadro), con el color elegido a la vista. */
@Composable
internal fun ColorPickerDialog(initial: Color, onDismiss: () -> Unit, onPick: (Color) -> Unit) {
    val start = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toArgb(), it) } }
    var hue by remember { mutableStateOf(start[0]) }
    var sat by remember { mutableStateOf(start[1]) }
    var value by remember { mutableStateOf(start[2]) }
    val chosen = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Paleta de colores") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Cuadro: a la derecha más saturado, arriba más claro.
                androidx.compose.foundation.Canvas(
                    Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            fun set(o: androidx.compose.ui.geometry.Offset) {
                                sat = (o.x / size.width).coerceIn(0f, 1f)
                                value = 1f - (o.y / size.height).coerceIn(0f, 1f)
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                set(down.position)
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!c.pressed) break
                                    c.consume()
                                    set(c.position)
                                }
                            }
                        },
                ) {
                    val pure = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                    drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.White, pure)))
                    drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val at = androidx.compose.ui.geometry.Offset(sat * size.width, (1f - value) * size.height)
                    drawCircle(Color.Black, 11f, at, style = androidx.compose.ui.graphics.drawscope.Stroke(4f))
                    drawCircle(Color.White, 11f, at, style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
                }
                // Barra de tonos.
                androidx.compose.foundation.Canvas(
                    Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(14.dp))
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                hue = (down.position.x / size.width).coerceIn(0f, 1f) * 360f
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!c.pressed) break
                                    c.consume()
                                    hue = (c.position.x / size.width).coerceIn(0f, 1f) * 360f
                                }
                            }
                        },
                ) {
                    drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(
                        (0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) },
                    ))
                    val x = hue / 360f * size.width
                    drawLine(Color.White, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), 4f)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape).background(chosen))
                    Text("#%06X".format(chosen.toArgb() and 0xFFFFFF), style = MaterialTheme.typography.titleMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(chosen) }) { Text("Elegir") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/**
 * Colores rápidos + «🎨» al final, que abre la paleta completa para elegir cualquier color. Si el color
 * elegido no está entre los rápidos, aparece primero (marcado).
 */
@Composable
internal fun PaletteSwatches(colors: List<Color>, selected: Color, onSelect: (Color) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val shown = if (selected == Color.Transparent || selected in colors) colors else listOf(selected) + colors
    Row(modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ColorSwatches(shown, selected, onSelect)
        Box(
            Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .background(androidx.compose.ui.graphics.Brush.sweepGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 0.85f, 1f))) }))
                .clickable { open = true }
                .semantics { contentDescription = "Paleta de colores" },
            contentAlignment = Alignment.Center,
        ) { Text("+", color = Color.White, fontWeight = FontWeight.Bold) }
    }
    if (open) ColorPickerDialog(if (selected == Color.Transparent) Color.White else selected, onDismiss = { open = false }) { c -> onSelect(c); open = false }
}
