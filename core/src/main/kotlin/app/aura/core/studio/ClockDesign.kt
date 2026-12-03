package app.aura.core.studio

import app.aura.core.style.Brand
import app.aura.core.style.FontChoice
import app.aura.core.time.DateStyle
import app.aura.core.time.HourFormat
import kotlinx.serialization.Serializable

/** Acabado del reloj 3D de Aura Studio. */
@Serializable
enum class ClockMaterial(val label: String, val isElement: Boolean = false) {
    MINIMAL("Mínimo"), METAL("Metal"), GLASS("Vidrio"), NEON("Neón"), STONE("Piedra"),

    // Aura Elements: materiales paramétricos (texturas generadas en el teléfono, sin imágenes).
    AQUA("Aqua", true), IGNIS("Ignis", true), VENTUS("Ventus", true), LUX("Lux", true),
    TERRA("Terra", true), AETHER("Aether", true), GLACIUS("Glacius", true), KINTSUGI("Kintsugi", true),
}

/** Horizontal: «09:50» en una línea. Vertical: las horas arriba y los minutos abajo, sin los dos puntos. */
@Serializable
enum class ClockLayout { HORIZONTAL, VERTICAL }

/**
 * Diseño editable del reloj de un fondo. Todo es paramétrico (no hay imágenes prediseñadas): el
 * mismo valor se dibuja en la vista previa, en la exportación y en el fondo animado.
 * Posiciones y tamaños son fracciones del lienzo, así el diseño sirve para cualquier resolución.
 */
@Serializable
data class ClockDesign(
    /** Apagado: el fondo es solo la foto (con el ambiente), sin hora, fecha ni clima. */
    val showClock: Boolean = true,
    val font: FontChoice = FontChoice.THIN,
    /** Fuente para números incluida en Aura (id de recurso, p. ej. "clock_bebas"); null = fuente del sistema [font]. */
    val customFont: String? = null,
    val boldHours: Boolean = true,
    val layout: ClockLayout = ClockLayout.HORIZONTAL,
    /** Dos puntos entre horas y minutos (solo en horizontal); false = «09 50». */
    val showColon: Boolean = true,
    /** Dígitos independientes (Aura Studio artístico). */
    val artistic: ArtisticClock = ArtisticClock(),
    /** Intensidad de los materiales Elements (0–100). */
    val elementIntensity: Int = 70,
    /** Escala de la textura de los materiales Elements (0 = fina, 100 = grande). */
    val textureScale: Int = 50,
    val color: Int = Brand.WHITE,
    /** Degradé: color final de la cara (desde [color] hasta este); null = un solo color. */
    val gradientColor: Int? = null,
    /** Dirección del degradé en grados (90 = de arriba hacia abajo, 0 = de izquierda a derecha). */
    val gradientAngle: Int = 90,
    /** Combinado: color propio de los minutos (las horas van con [color]); null = el mismo color. */
    val minutesColor: Int? = null,
    /** Tinte del metal, brillo del neón y vetas de la piedra. */
    val accentColor: Int = Brand.SOLAR,
    /** 0–100. */
    val opacity: Int = 100,
    /** Espaciado entre letras en em (−0,10 a 0,40). */
    val letterSpacing: Float = 0f,
    /** Altura de las cifras como fracción del ancho del lienzo (0,10–0,50). */
    val size: Float = 0.28f,
    /** Centro del reloj, fracciones del lienzo (0–1). */
    val centerX: Float = 0.5f,
    val centerY: Float = 0.30f,
    /** Estiramiento independiente a lo ancho y a lo alto (0,5–2,5). */
    val stretchX: Float = 1f,
    val stretchY: Float = 1f,
    /** Giro del reloj en grados (−45 a 45), para alinearlo con la foto. */
    val rotation: Float = 0f,
    /**
     * Separación desde el centro (0–1): las horas se alejan hacia el borde izquierdo y los minutos
     * hacia el derecho (en vertical, hacia arriba y hacia abajo); los dos puntos quedan en el medio.
     * 1 = cada grupo llega a su borde de la pantalla.
     */
    val spread: Float = 0f,
    /**
     * Deformación libre por esquinas: desplazamiento de las 4 esquinas del reloj (arriba-izq.,
     * arriba-der., abajo-der., abajo-izq.) en fracciones de la pantalla, como pares x,y. Vacía = sin deformar.
     */
    val warp: List<Float> = emptyList(),
    val material: ClockMaterial = ClockMaterial.METAL,
    /** Dirección desde la que llega la luz, en grados (0 = derecha, 90 = abajo; 225 = arriba a la izquierda). */
    val lightAngle: Int = 225,
    /** Color de la luz: tiñe el reflejo, el borde iluminado y el baño de luz (blanco = luz neutra). */
    val lightColor: Int = Brand.WHITE,
    /**
     * Punto de la pantalla de donde sale la luz (fracciones; −1 = sin punto, se usa [lightAngle]). Con punto,
     * cada número se ilumina del lado que lo mira y su sombra cae del otro lado.
     */
    val lightX: Float = -1f,
    val lightY: Float = -1f,
    /** 0–100: cuánto se nota el baño de luz de color sobre los números, más fuerte cerca de la luz. */
    val lightGlow: Int = 0,
    /** 0–100: sombra que el reloj proyecta sobre la foto, del lado contrario a la luz (lo integra a la escena). */
    val castShadow: Int = 0,
    /** 0–100: qué tan larga es esa sombra (luz baja = sombra larga). */
    val castLength: Int = 40,
    /** Intensidades 0–100. */
    val shadow: Int = 55,
    val depth: Int = 40,
    val bevel: Int = 45,
    val reflection: Int = 35,
    val glow: Int = 0,
    /**
     * Modo camaleón (0–100): la cara de los números toma la foto que tienen detrás, así se
     * mimetizan con el paisaje dondequiera que se muevan. 0 = desactivado.
     */
    val chameleon: Int = 0,
    /** Aclara (+) u oscurece (−) el camuflaje para que los números se distingan (−100 a 100). */
    val chameleonLift: Int = 25,
    val showDate: Boolean = true,
    val dateStyle: DateStyle = DateStyle.TEXT,
    val showWeather: Boolean = true,
    val informationMode: ClockInformationMode? = null,
    /** Fecha y clima con el mismo acabado que el reloj grande: material, luz (dirección y color), reflejo, borde y sombra. */
    val informationLikeClock: Boolean = false,
    val informationStyles: Map<ClockInformationField, ClockInformationStyle> = emptyMap(),
    val informationArrangement: ClockInformationArrangement? = null,
    val hourFormat: HourFormat = HourFormat.SYSTEM,
    /** Con máscara de profundidad: el sujeto de la foto queda delante del reloj. */
    val behindSubject: Boolean = true,
    /** Pincel: luces, sombras y color pintados a mano sobre los números (solo se ven sobre el reloj). */
    val paint: List<PaintStroke> = emptyList(),
) {
    /** ¿Alguna parte del reloj va detrás del sujeto? (decide si hace falta la capa del sujeto). */
    fun anyBehindSubject(): Boolean =
        if (!artistic.enabled) behindSubject else behindSubject || DigitSlot.entries.any { artistic.isBehind(it, behindSubject) }

    fun normalized(): ClockDesign = copy(
        elementIntensity = elementIntensity.coerceIn(0, 100),
        textureScale = textureScale.coerceIn(0, 100),
        opacity = opacity.coerceIn(0, 100),
        letterSpacing = letterSpacing.coerceIn(MIN_SPACING, MAX_SPACING),
        size = size.coerceIn(MIN_SIZE, MAX_SIZE),
        centerX = centerX.coerceIn(0f, 1f),
        centerY = centerY.coerceIn(0f, 1f),
        stretchX = stretchX.coerceIn(MIN_STRETCH, MAX_STRETCH),
        stretchY = stretchY.coerceIn(MIN_STRETCH, MAX_STRETCH),
        rotation = rotation.coerceIn(-MAX_ROTATION, MAX_ROTATION),
        spread = spread.coerceIn(0f, 1f),
        warp = if (warp.size == 8 && warp.any { it != 0f }) warp.map { it.coerceIn(-1f, 1f) } else emptyList(),
        lightAngle = Math.floorMod(lightAngle, 360),
        gradientAngle = Math.floorMod(gradientAngle, 360),
        lightX = if (lightX < 0f || lightY < 0f) -1f else lightX.coerceIn(0f, 1f),
        lightY = if (lightX < 0f || lightY < 0f) -1f else lightY.coerceIn(0f, 1f),
        lightGlow = lightGlow.coerceIn(0, 100),
        castShadow = castShadow.coerceIn(0, 100),
        castLength = castLength.coerceIn(0, 100),
        shadow = shadow.coerceIn(0, 100),
        depth = depth.coerceIn(0, 100),
        bevel = bevel.coerceIn(0, 100),
        reflection = reflection.coerceIn(0, 100),
        glow = glow.coerceIn(0, 100),
        chameleon = chameleon.coerceIn(0, 100),
        chameleonLift = chameleonLift.coerceIn(-100, 100),
        paint = paint.takeLast(MAX_STROKES).map { it.normalized() }.filter { it.points.size >= 2 },
    )

    /** Cambia el acabado con valores de partida coherentes, conservando posición, tipografía y colores. */
    fun withMaterial(m: ClockMaterial): ClockDesign = when (m) {
        ClockMaterial.MINIMAL -> copy(material = m, shadow = 30, depth = 0, bevel = 0, reflection = 0, glow = 0)
        ClockMaterial.METAL -> copy(material = m, shadow = 55, depth = 40, bevel = 45, reflection = 35, glow = 0)
        ClockMaterial.GLASS -> copy(material = m, shadow = 35, depth = 10, bevel = 60, reflection = 60, glow = 0)
        ClockMaterial.NEON -> copy(material = m, shadow = 0, depth = 0, bevel = 10, reflection = 0, glow = 70)
        ClockMaterial.STONE -> copy(material = m, shadow = 65, depth = 60, bevel = 35, reflection = 0, glow = 0)
        ClockMaterial.AQUA -> copy(material = m, shadow = 27, depth = 7, bevel = 36, reflection = 31, glow = 8)
        ClockMaterial.IGNIS -> copy(material = m, shadow = 17, depth = 12, bevel = 12, reflection = 0, glow = 35)
        ClockMaterial.VENTUS -> copy(material = m, shadow = 10, depth = 0, bevel = 0, reflection = 0, glow = 16)
        ClockMaterial.LUX -> copy(material = m, shadow = 0, depth = 0, bevel = 0, reflection = 0, glow = 55)
        ClockMaterial.TERRA -> copy(material = m, shadow = 60, depth = 55, bevel = 35, reflection = 0, glow = 0)
        ClockMaterial.AETHER -> copy(material = m, shadow = 20, depth = 10, bevel = 14, reflection = 6, glow = 29)
        ClockMaterial.GLACIUS -> copy(material = m, shadow = 35, depth = 25, bevel = 42, reflection = 34, glow = 10)
        ClockMaterial.KINTSUGI -> copy(material = m, shadow = 50, depth = 35, bevel = 30, reflection = 19, glow = 0)
    }

    companion object {
        const val MIN_SIZE = 0.10f
        const val MAX_SIZE = 0.50f
        const val MIN_SPACING = -0.10f
        const val MAX_SPACING = 0.40f
        const val MIN_STRETCH = 0.5f
        const val MAX_STRETCH = 2.5f
        const val MAX_ROTATION = 45f

        /** Desplazamiento de una esquina de la deformación (índice 0–3), creando la lista si hace falta. */
        fun movedCorner(warp: List<Float>, corner: Int, dx: Float, dy: Float): List<Float> {
            val w = if (warp.size == 8) warp.toMutableList() else MutableList(8) { 0f }
            w[corner * 2] += dx
            w[corner * 2 + 1] += dy
            return w
        }

        /** Perspectiva rápida: un lado más chico que el otro (sentido −1 izquierda, 1 derecha). */
        fun perspective(side: Int, amount: Float = 0.06f): List<Float> = if (side < 0) {
            listOf(0f, amount, 0f, 0f, 0f, 0f, 0f, -amount)
        } else {
            listOf(0f, 0f, 0f, amount, 0f, -amount, 0f, 0f)
        }

        /** Paso del ajuste fino de posición: 0,25 % del lienzo (≈3 px en un S24+). */
        const val NUDGE = 0.0025f
    }
}

/**
 * Encuadre de la foto: escala adicional sobre el ajuste «cubrir» y desplazamiento en fracciones del
 * lienzo. Con los valores por defecto la foto llena el lienzo centrada.
 */
@Serializable
data class PhotoFrame(val zoom: Float = 1f, val offsetX: Float = 0f, val offsetY: Float = 0f) {
    fun normalized() = copy(zoom = zoom.coerceIn(1f, 5f))
}

/** Transformación final foto → lienzo: escala uniforme y traslación en píxeles. */
data class Placement(val scale: Float, val dx: Float, val dy: Float)

object Framing {
    fun place(imageW: Int, imageH: Int, canvasW: Int, canvasH: Int, frame: PhotoFrame): Placement {
        require(imageW > 0 && imageH > 0 && canvasW > 0 && canvasH > 0)
        val f = frame.normalized()
        val cover = maxOf(canvasW.toFloat() / imageW, canvasH.toFloat() / imageH)
        val scale = cover * f.zoom
        val w = imageW * scale
        val h = imageH * scale
        // Desplazamiento limitado para que la foto nunca deje huecos.
        // coerceAtLeast: por redondeo, w puede quedar apenas por debajo del lienzo (−0,00003 px) y el rango se
        // daba vuelta: la app se cerraba al tomar la luz de la foto.
        val maxX = ((w - canvasW) / 2f).coerceAtLeast(0f)
        val maxY = ((h - canvasH) / 2f).coerceAtLeast(0f)
        val ox = (f.offsetX * canvasW).coerceIn(-maxX, maxX)
        val oy = (f.offsetY * canvasH).coerceIn(-maxY, maxY)
        return Placement(scale, (canvasW - w) / 2f + ox, (canvasH - h) / 2f + oy)
    }
}

/** Ajustes de la máscara de profundidad. */
@Serializable
data class MaskSettings(
    val inverted: Boolean = false,
    /** Suavizado de bordes en milésimas del ancho del lienzo (0–30). */
    val feather: Int = 4,
    /** Umbral de confianza para la máscara automática (0,2–0,8). */
    val threshold: Float = 0.5f,
    /** Expandir (+) o contraer (−) el borde del sujeto, en milésimas del ancho (−20 a 20). */
    val grow: Int = 0,
)

/** Trazo de pincel o borrador en coordenadas normalizadas de la foto (0–1). */
@Serializable
data class MaskStroke(
    val points: List<Float>,
    /** Radio como fracción del lado mayor de la foto. */
    val radius: Float,
    val erase: Boolean,
    val selection: MaskRegion? = null,
)

/** Tramos [fila, inicio, fin exclusivo] en la grilla original de la selección asistida. */
@Serializable
data class MaskRegion(val width: Int, val height: Int, val runs: List<Int>)

@Serializable
data class StudioProject(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val design: ClockDesign = ClockDesign(),
    val frame: PhotoFrame = PhotoFrame(),
    val mask: MaskSettings = MaskSettings(),
    /** El sujeto se obtuvo automáticamente (antes de retoques manuales). */
    val autoMask: Boolean = false,
    val strokes: List<MaskStroke> = emptyList(),
    val hasMask: Boolean = false,
    /** Aura Atmosphere: lluvia, nieve, viento, polvo luminoso, niebla o cenizas, y luz según la hora. */
    val atmosphere: Atmosphere = Atmosphere(),
    /** Obra de Signature de la que salió (para compartirlo con un código). */
    val source: SignatureSource? = null,
    /** Llegó de otra persona (QR, código o archivo .aura). */
    val shared: Boolean = false,
)

object ClockText {
    /** Horas y «:mm» por separado, para poder destacar las horas. */
    fun parts(hour: Int, minute: Int, is24: Boolean): Pair<String, String> {
        val h = if (is24) "%02d".format(hour) else (if (hour % 12 == 0) 12 else hour % 12).toString()
        return h to ":%02d".format(minute)
    }
}

/** Herramientas del pincel del reloj. */
@Serializable
enum class PaintTool(val label: String) { LIGHT("☀ Luz"), SHADOW("🌑 Sombra"), COLOR("🎨 Color"), ERASE("⌫ Borrar") }

/**
 * Un trazo del pincel, en el espacio del reloj: x,y relativos al centro del reloj y medidos en «tamaños de
 * letra». Así lo pintado acompaña al reloj si se mueve, se agranda, se gira o se estira.
 */
@Serializable
data class PaintStroke(
    val tool: PaintTool,
    val color: Int = -1,
    /** Grosor, en tamaños de letra (0,02–0,8). */
    val size: Float = 0.15f,
    /** 0–100: cuánto se nota. */
    val strength: Int = 50,
    /** 0–100: bordes difuminados. */
    val softness: Int = 70,
    /** Pares x,y. */
    val points: List<Float> = emptyList(),
) {
    fun normalized() = copy(
        size = (if (size.isFinite()) size else 0.15f).coerceIn(0.02f, 0.8f),
        strength = strength.coerceIn(0, 100),
        softness = softness.coerceIn(0, 100),
        points = points.take(MAX_POINTS * 2).let { if (it.size % 2 == 1) it.dropLast(1) else it }
            .map { if (it.isFinite()) it.coerceIn(-20f, 20f) else 0f },
    )

    companion object {
        const val MAX_POINTS = 1500
    }
}

private const val MAX_STROKES = 300

