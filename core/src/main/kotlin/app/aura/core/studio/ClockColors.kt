package app.aura.core.studio

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Cómo se pinta el reloj al cambiarle el color a un diseño hecho («🎨 Color» de AutoDesign). */
enum class ColorMode(val label: String) {
    ORIGINAL("Original"), SINGLE("Un color"), COMBINED("Combinado"), GRADIENT("Degradé"),
}

/**
 * Elección de color sobre un diseño: modo, los dos colores (horas/minutos o desde/hasta), la dirección del
 * degradé y, opcional, otro material. Se aplica siempre sobre el diseño original, así «Volver al original»
 * y cambiar de modo no van acumulando cambios.
 */
data class ClockColoring(
    val mode: ColorMode = ColorMode.ORIGINAL,
    val first: Int = 0xFFFFFFFF.toInt(),
    val second: Int = 0xFFD9AD6C.toInt(),
    val angle: Int = 90,
    /** null = el material del diseño («Como está»). */
    val material: ClockMaterial? = null,
)

object ClockColors {
    /** Blanco, marfil, dorado, cobre, rosa, lavanda, celeste, menta y negro. */
    val CLASSICS: List<Int> = listOf(
        0xFFFFFFFF, 0xFFEFE6D2, 0xFFD9AD6C, 0xFFB87352, 0xFFF2A7B8, 0xFFB9A5E8, 0xFF8FD0F0, 0xFF9BE0C0, 0xFF1E1E1E,
    ).map { it.toInt() }

    /** Direcciones del degradé: ↓ ↘ → ↗. */
    val ANGLES: List<Pair<Int, String>> = listOf(90 to "↓", 45 to "↘", 0 to "→", 315 to "↗")

    /** Materiales que se ofrecen (además de «Como está»). */
    val MATERIALS: List<ClockMaterial> = listOf(
        ClockMaterial.METAL, ClockMaterial.GLASS, ClockMaterial.NEON, ClockMaterial.STONE, ClockMaterial.MINIMAL,
        ClockMaterial.LUX, ClockMaterial.AQUA, ClockMaterial.KINTSUGI,
    )

    /** El diseño con los colores elegidos; fuente, lugar, tamaño, luz y sombra quedan como estaban. */
    fun apply(original: ClockDesign, c: ClockColoring): ClockDesign {
        val base = c.material?.takeIf { it != original.material }?.let { original.withMaterial(it) } ?: original
        return when (c.mode) {
            ColorMode.ORIGINAL -> base
            ColorMode.SINGLE -> solid(base, c.first)
            ColorMode.COMBINED -> solid(base, c.first).copy(minutesColor = c.second)
            ColorMode.GRADIENT -> solid(base, c.first).copy(gradientColor = c.second, gradientAngle = c.angle)
        }
    }

    /** Un solo color en todo: la cara, el tinte del metal y el brillo del neón; sin camuflaje ni colores por dígito. */
    private fun solid(d: ClockDesign, color: Int): ClockDesign = d.copy(
        color = color, accentColor = color, gradientColor = null, minutesColor = null, chameleon = 0,
        artistic = d.artistic.copy(digits = d.artistic.digits.mapValues { it.value.copy(color = null) }),
    )

    /** Qué modo tiene un diseño (para abrir el panel en lo que ya está). */
    fun modeOf(d: ClockDesign): ColorMode = when {
        d.gradientColor != null -> ColorMode.GRADIENT
        d.minutesColor != null -> ColorMode.COMBINED
        else -> ColorMode.ORIGINAL
    }

    /**
     * Colores de la foto que sirven para el reloj: los más presentes, distintos entre sí y con algo de color
     * (los grises apagados casi no cuentan). Los muy oscuros se aclaran un poco para que se lean.
     * [pixels] en ARGB, de una versión chica de la foto.
     */
    fun palette(pixels: IntArray, count: Int = 5): List<Int> {
        if (pixels.isEmpty()) return emptyList()
        val weight = DoubleArray(4096)
        val sumR = DoubleArray(4096)
        val sumG = DoubleArray(4096)
        val sumB = DoubleArray(4096)
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val key = (r shr 4 shl 8) or (g shr 4 shl 4) or (b shr 4)
            val (_, s, l) = hsl(r, g, b)
            // Los colores con saturación pesan más; los casi negros y casi blancos, menos.
            val w = 0.25 + 1.6 * s * (1.0 - abs(l - 0.5) * 1.2).coerceAtLeast(0.1)
            weight[key] += w
            sumR[key] += r * w
            sumG[key] += g * w
            sumB[key] += b * w
        }
        val bins = weight.indices.filter { weight[it] > 0 }.sortedByDescending { weight[it] }
        val out = mutableListOf<Int>()
        for (k in bins) {
            val w = weight[k]
            val c = rgb((sumR[k] / w).toInt(), (sumG[k] / w).toInt(), (sumB[k] / w).toInt())
            if (out.all { distance(it, c) > 70.0 }) out += readable(c)
            if (out.size == count) break
        }
        return out
    }

    /** Una combinación al azar que pegue con la foto: un color, combinado o degradé con sus colores. */
    fun surprise(photo: List<Int>, random: Random, current: ClockColoring? = null): ClockColoring {
        val pool = (photo + CLASSICS.take(4)).distinct()
        repeat(8) {
            val mode = listOf(ColorMode.SINGLE, ColorMode.COMBINED, ColorMode.GRADIENT).random(random)
            val first = pool.random(random)
            val second = (pool - first).randomOrNull(random) ?: CLASSICS.first { it != first }
            val pick = ClockColoring(mode, first, second, ANGLES.random(random).first, current?.material)
            if (pick != current) return pick
        }
        return ClockColoring(ColorMode.SINGLE, pool.random(random), material = current?.material)
    }

    private fun readable(c: Int): Int {
        val (h, s, l) = hsl((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
        return if (l >= 0.28) c else fromHsl(h, s, 0.32)
    }

    private fun distance(a: Int, b: Int): Double {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return kotlin.math.sqrt((dr * dr * 2 + dg * dg * 4 + db * db * 3).toDouble())
    }

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    private fun hsl(r: Int, g: Int, b: Int): Triple<Double, Double, Double> {
        val rf = r / 255.0
        val gf = g / 255.0
        val bf = b / 255.0
        val mx = max(rf, max(gf, bf))
        val mn = min(rf, min(gf, bf))
        val l = (mx + mn) / 2
        if (mx == mn) return Triple(0.0, 0.0, l)
        val d = mx - mn
        val s = if (l > 0.5) d / (2 - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            rf -> ((gf - bf) / d + (if (gf < bf) 6 else 0)) / 6
            gf -> ((bf - rf) / d + 2) / 6
            else -> ((rf - gf) / d + 4) / 6
        }
        return Triple(h, s, l)
    }

    private fun fromHsl(h: Double, s: Double, l: Double): Int {
        if (s == 0.0) return rgb((l * 255).toInt(), (l * 255).toInt(), (l * 255).toInt())
        val q = if (l < 0.5) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        fun hue(t0: Double): Double {
            val t = (t0 + 1) % 1
            return when {
                t < 1.0 / 6 -> p + (q - p) * 6 * t
                t < 0.5 -> q
                t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6
                else -> p
            }
        }
        return rgb((hue(h + 1.0 / 3) * 255).toInt(), (hue(h) * 255).toInt(), (hue(h - 1.0 / 3) * 255).toInt())
    }
}
