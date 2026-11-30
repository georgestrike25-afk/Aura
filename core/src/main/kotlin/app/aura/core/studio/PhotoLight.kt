package app.aura.core.studio

import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Busca la luz de la foto: el punto más luminoso (una vela, el sol, un zorro de brasas) y su color, para que
 * el reloj se ilumine desde ahí con ese tono. Trabaja sobre una muestra chica de la foto sin el reloj.
 */
object PhotoLight {
    /** Fuente de luz: dónde está (fracciones de la pantalla), de qué color y cuánto se destaca (0–1). */
    data class Source(val x: Float, val y: Float, val color: Int, val strength: Float)

    /** [minStrength]: cuánto tiene que destacarse la luz (0 = siempre devuelve la zona más luminosa). */
    fun find(px: IntArray, w: Int, h: Int, minStrength: Float = 0.18f): Source? {
        require(w > 0 && h > 0 && px.size == w * h)
        val lum = FloatArray(px.size) { i -> luminance(px[i]) }
        val sorted = lum.sorted()
        val mean = lum.average().toFloat()
        // Lo más luminoso de la foto (el 1 % de arriba): ahí está la luz.
        val threshold = sorted[((sorted.size - 1) * 0.99f).toInt()]
        val strength = (threshold - mean).coerceIn(0f, 1f)
        // Foto pareja (sin una luz que se destaque): no hay de dónde iluminar.
        if (strength < minStrength) return null
        var sx = 0.0
        var sy = 0.0
        var sw = 0.0
        var r = 0.0
        var g = 0.0
        var b = 0.0
        for (i in px.indices) {
            val l = lum[i]
            if (l < threshold) continue
            val wgt = (l - threshold + 0.02f).toDouble()
            sx += (i % w + 0.5) * wgt
            sy += (i / w + 0.5) * wgt
            sw += wgt
            r += ((px[i] shr 16) and 0xFF) * wgt
            g += ((px[i] shr 8) and 0xFF) * wgt
            b += (px[i] and 0xFF) * wgt
        }
        if (sw <= 0.0) return null
        return Source((sx / sw / w).toFloat(), (sy / sw / h).toFloat(), lightTone(r / sw, g / sw, b / sw), strength)
    }

    /**
     * Ángulo (grados, 0 = derecha, 90 = abajo) desde el reloj en ([cx], [cy]) hacia la luz, en una pantalla de
     * [aspect] = alto / ancho.
     */
    fun angleFrom(cx: Float, cy: Float, source: Source, aspect: Float): Int {
        val deg = Math.toDegrees(atan2(((source.y - cy) * aspect).toDouble(), (source.x - cx).toDouble()))
        return Math.floorMod(deg.roundToInt(), 360)
    }

    /** Color de la luz: el tono de lo más brillante, bien luminoso (una luz no es oscura ni gris). */
    private fun lightTone(r: Double, g: Double, b: Double): Int {
        val m = max(r, max(g, b)).coerceAtLeast(1.0)
        // Lleva el canal más alto a 255 y conserva el tono; si casi no tiene color, queda blanca cálida.
        var rr = r / m * 255
        var gg = g / m * 255
        var bb = b / m * 255
        val sat = (m - minOf(r, g, b)) / m
        if (sat < 0.12) { rr = 255.0; gg = 246.0; bb = 232.0 }
        return (0xFF shl 24) or (rr.roundToInt().coerceIn(0, 255) shl 16) or (gg.roundToInt().coerceIn(0, 255) shl 8) or bb.roundToInt().coerceIn(0, 255)
    }

    private fun luminance(c: Int): Float {
        val r = ((c shr 16) and 0xFF) / 255f
        val g = ((c shr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        return sqrt(0.299f * r * r + 0.587f * g * g + 0.114f * b * b)
    }
}
