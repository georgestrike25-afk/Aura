package app.aura.studio.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import app.aura.core.studio.ClockDesign
import app.aura.core.studio.ClockInformationField
import app.aura.core.studio.ClockInformationStyle
import app.aura.core.studio.InformationBounds
import app.aura.core.style.Alignment
import app.aura.core.studio.informationStyle
import app.aura.core.studio.ClockLayout
import app.aura.core.studio.ClockMaterial
import app.aura.core.studio.DigitSlot
import app.aura.core.studio.DigitStyle
import app.aura.core.studio.ElementTexture
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** Texto que acompaña a la hora (fecha y clima en caché), ya formateado por quien llama. */
data class ClockExtras(val hours: String, val minutes: String, val subtitle: String?, val information: List<Pair<ClockInformationField, String>> = emptyList())

/** Lo que hay detrás del reloj: imagen y su colocación en el lienzo (para el modo camaleón). */
class Backdrop(val bitmap: Bitmap, val matrix: android.graphics.Matrix)

/**
 * Pinta el reloj 3D paramétrico sobre un Canvas de software. Lo usan la vista previa, la exportación
 * y el fondo animado, así los tres muestran exactamente lo mismo.
 *
 * Capas (de atrás hacia adelante): sombra difusa → extrusión (profundidad) → brillo (neón) →
 * cara con el material → bisel (luz y sombra en el borde) → reflejo.
 */
class ClockPainter(private val fonts: (String) -> Typeface? = { null }) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)

    /** Qué partes dibujar respecto del sujeto de la foto (para poner dígitos delante o detrás). */
    enum class Pass { ALL, BEHIND, FRONT }

    /**
     * Dibuja el reloj. [phase] (0–1) desplaza las texturas Elements: el fondo animado la avanza para
     * que el agua, el fuego o la nebulosa se muevan.
     */
    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        rawDesign: ClockDesign,
        extras: ClockExtras,
        backdrop: Backdrop? = null,
        pass: Pass = Pass.ALL,
        phase: Float = 0f,
    ) {
        val d = rawDesign.normalized()
        val lay = layout(d, extras, width, height)
        val textSize = lay.textSize
        val cx = d.centerX * width
        val cy = d.centerY * height
        val full = fullMatrix(d, lay, width, height)
        val camoTone = if (d.chameleon > 0 && backdrop != null) {
            averageBehind(backdrop, cx, cy, lay.box.width() * d.stretchX, lay.box.height() * d.stretchY)
        } else {
            null
        }

        // Luz: vector unitario hacia donde llega; la sombra y la extrusión van al lado contrario.
        val a = Math.toRadians(d.lightAngle.toDouble())
        val light = floatArrayOf(cos(a).toFloat(), sin(a).toFloat())
        // Luz desde un punto de la foto (en píxeles de la pantalla): cada número la recibe desde su lado.
        val lightPoint = if (d.lightX >= 0f && d.lightY >= 0f) floatArrayOf(d.lightX * width, d.lightY * height) else null

        // Sombra sobre la foto: el reloj proyecta su silueta del lado contrario a la luz, difusa y más larga
        // cuanto más baja la luz. Va debajo de todo (y del sujeto si el reloj está detrás).
        if (d.castShadow > 0 && pass != Pass.FRONT) {
            var sx = -light[0]
            var sy = -light[1]
            lightPoint?.let { lp ->
                val dx = cx - lp[0]
                val dy = cy - lp[1]
                val len = kotlin.math.hypot(dx, dy)
                if (len > 1f) { sx = dx / len; sy = dy / len }
            }
            val reach = textSize * (0.15f + 1.1f * d.castLength / 100f)
            val shadowLayer = canvas.saveLayerAlpha(null, (d.castShadow * 2.2f).roundToInt().coerceAtMost(220))
            canvas.translate(sx * reach, sy * reach)
            canvas.concat(full)
            for (r in lay.runs) {
                if (r.style?.hidden == true) continue
                val saved = canvas.save()
                r.matrix?.let { canvas.concat(it) }
                paint.reset(textSize, r.face, d.letterSpacing)
                paint.color = Color.BLACK
                paint.maskFilter = BlurMaskFilter(textSize * (0.04f + 0.10f * d.castLength / 100f), BlurMaskFilter.Blur.NORMAL)
                canvas.drawText(r.text, r.x, r.baseline, paint)
                canvas.restoreToCount(saved)
            }
            canvas.restoreToCount(shadowLayer)
        }

        val outer = canvas.save()
        canvas.concat(full)
        val layer = canvas.saveLayerAlpha(null, (d.opacity * 255 / 100f).roundToInt())
        // Primero lo que no es un dígito (dos puntos, a. m./p. m.), después los dígitos en su orden de capas.
        val order = d.artistic.drawOrder()
        val sorted = lay.runs.sortedBy { r -> r.slot?.let { order.indexOf(it) + 1 } ?: 0 }
        for (r in sorted) {
            if (r.style?.hidden == true) continue
            val behind = r.slot?.let { d.artistic.isBehind(it, d.behindSubject) } ?: d.behindSubject
            if (pass == Pass.BEHIND && !behind || pass == Pass.FRONT && behind) continue
            drawRun(canvas, r, d, textSize, light, full, backdrop, camoTone, phase, lightPoint, lay.box)
        }
        if (d.paint.isNotEmpty()) drawPaint(canvas, d, lay)
        canvas.restoreToCount(layer)
        canvas.restoreToCount(outer)

        if (pass != Pass.BEHIND) {
            for ((field, text) in extras.information) {
                val style = d.informationStyle(field)
                if (!style.visible) continue
                val (left, baseline) = placeInformation(width, height, style, text)
                val alpha = style.opacity.coerceIn(0, 100) * 255 / 100
                if (d.informationLikeClock) {
                    // Igual que el reloj grande: su material, su luz (del mismo punto y color), reflejo, borde y sombra.
                    val size = paint.textSize
                    val run = Run(text, paint.typeface ?: Typeface.DEFAULT, left, baseline, paint.measureText(text))
                    val layer = canvas.saveLayerAlpha(null, alpha)
                    drawRun(
                        canvas, run, d.copy(color = style.color ?: d.color, letterSpacing = 0.01f), size, light,
                        android.graphics.Matrix(), backdrop, camoTone, phase, lightPoint,
                    )
                    canvas.restoreToCount(layer)
                    continue
                }
                paint.color = withAlpha(style.color ?: d.color, alpha)
                val shadow = if (Color.luminance(paint.color) < 0.15f) Color.WHITE else Color.BLACK
                paint.setShadowLayer(width * 0.004f, 0f, width * 0.002f, withAlpha(shadow, alpha / 2))
                canvas.drawText(text, left, baseline, paint)
            }
        }

        // Subtítulo (fecha · clima), sobrio y legible; acompaña la posición y el alto del reloj.
        val subtitleHere = pass == Pass.ALL || (pass == Pass.BEHIND) == d.behindSubject
        extras.subtitle?.takeIf { it.isNotBlank() && subtitleHere }?.let { sub ->
            paint.reset(width * 0.042f, Typeface.create("sans-serif", Typeface.NORMAL), 0.02f)
            val sw = paint.measureText(sub)
            val sy = (cy + (lay.lastBaseline - cy + textSize * 0.34f) * d.stretchY + width * 0.03f)
                .coerceAtMost(height - width * 0.03f)
            paint.color = withAlpha(Color.BLACK, 120)
            paint.maskFilter = BlurMaskFilter(width * 0.006f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawText(sub, d.centerX * width - sw / 2f, sy + width * 0.003f, paint)
            paint.maskFilter = null
            paint.color = withAlpha(d.color, (d.opacity * 2.4f).roundToInt().coerceIn(0, 240))
            canvas.drawText(sub, d.centerX * width - sw / 2f, sy, paint)
        }
    }

    /**
     * Un grupo de cifras completo: sombra → extrusión → brillo → cara con el material → bisel → reflejo.
     * Si es un dígito independiente, se dibuja con su propia transformación, color, fuente, opacidad y material.
     */
    private fun drawRun(
        canvas: Canvas, r: Run, base: ClockDesign, textSize: Float, light: FloatArray,
        full: android.graphics.Matrix, backdrop: Backdrop?, camoTone: Int?, phase: Float, lightPoint: FloatArray? = null,
        box: RectF? = null,
    ) {
        val st = r.style
        var d = if (st == null) base else base.copy(
            color = st.color ?: base.color,
            material = st.material ?: base.material,
            elementIntensity = if (st.material != null) st.intensity else base.elementIntensity,
        )
        // «Combinado»: los minutos con su propio color (también el tinte del metal y el brillo del neón).
        val minutesColor = base.minutesColor
        if (minutesColor != null && st?.color == null && r.minutes) d = d.copy(color = minutesColor, accentColor = minutesColor)
        var lx = light[0]
        var ly = light[1]
        val saved = canvas.save()
        r.matrix?.let { canvas.concat(it) }
        // Centro del número (en su propio sistema) y, si la luz sale de un punto, ese punto en el mismo sistema:
        // la dirección de la luz pasa a ser la de cada número hacia la luz.
        paint.reset(textSize, r.face, d.letterSpacing)
        val runW = paint.measureText(r.text)
        val runCx = r.x + runW / 2f
        val runCy = r.baseline - textSize * 0.37f
        var localLight: FloatArray? = null
        if (lightPoint != null) {
            val m = android.graphics.Matrix(full)
            r.matrix?.let { m.preConcat(it) }
            val inv = android.graphics.Matrix()
            if (m.invert(inv)) {
                val pt = lightPoint.copyOf()
                inv.mapPoints(pt)
                val dx = pt[0] - runCx
                val dy = pt[1] - runCy
                val len = kotlin.math.hypot(dx, dy)
                if (len > 1f) {
                    lx = dx / len
                    ly = dy / len
                }
                localLight = pt
            }
        }
        val lightColor = d.lightColor
        if (st != null && st.brightness != 0) {
            // Brillo propio del dígito: aclara hacia blanco u oscurece hacia negro todo lo que se dibuja (cara, canto, brillo).
            val k = st.brightness / 100f
            val scale = if (k < 0) 1f + k else 1f - k
            val offset = if (k < 0) 0f else 255f * k
            val layerPaint = Paint().apply {
                alpha = (st.opacity * 255 / 100f).roundToInt()
                colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                    scale, 0f, 0f, 0f, offset,
                    0f, scale, 0f, 0f, offset,
                    0f, 0f, scale, 0f, offset,
                    0f, 0f, 0f, 1f, 0f,
                )))
            }
            canvas.saveLayer(null, layerPaint)
        } else if (st != null && st.opacity < 100) canvas.saveLayerAlpha(null, (st.opacity * 255 / 100f).roundToInt())
        val baseline = r.baseline
        val px = r.x
        val element = d.material.isElement
        val pal = if (element) ElementTexture.palette(d.material) else null

        // 1. Sombra difusa
        if (d.shadow > 0) {
            val dist = textSize * (0.03f + 0.07f * d.shadow / 100f)
            paint.reset(textSize, r.face, d.letterSpacing)
            paint.color = Color.argb((90 + 120 * d.shadow / 100f).roundToInt().coerceAtMost(220), 0, 0, 0)
            paint.maskFilter = BlurMaskFilter(textSize * (0.02f + 0.06f * d.shadow / 100f), BlurMaskFilter.Blur.NORMAL)
            canvas.drawText(r.text, px - lx * dist, baseline - ly * dist, paint)
        }

        // 2. Extrusión: copias apiladas cada vez más oscuras en dirección opuesta a la luz.
        val depthPx = textSize * 0.09f * d.depth / 100f
        if (depthPx >= 1f) {
            val steps = depthPx.roundToInt().coerceIn(1, 48)
            // En modo camaleón el canto toma el tono medio del fondo, más oscuro.
            val sideBase = pal?.let { shade(it[1], 0.8f) } ?: sideColor(d)
            val side = camoTone?.let { mix(sideBase, shade(it, 0.6f), d.chameleon / 100f) } ?: sideBase
            paint.reset(textSize, r.face, d.letterSpacing)
            for (s in steps downTo 1) {
                val t = s / steps.toFloat()
                paint.color = shade(side, 1f - 0.45f * t)
                canvas.drawText(r.text, px - lx * depthPx * t, baseline - ly * depthPx * t, paint)
            }
        }

        // 3. Brillo (neón, Elements luminosos y cualquier material con «glow»)
        if (d.glow > 0) {
            val glowColor = when {
                pal != null -> pal[2]
                d.material == ClockMaterial.NEON -> d.accentColor
                else -> d.color
            }
            listOf(0.22f, 0.10f, 0.04f).forEach { k ->
                paint.reset(textSize, r.face, d.letterSpacing)
                paint.color = withAlpha(glowColor, (60 + 150 * d.glow / 100f).roundToInt().coerceAtMost(230))
                paint.maskFilter = BlurMaskFilter(textSize * k * (0.4f + d.glow / 100f), BlurMaskFilter.Blur.NORMAL)
                canvas.drawText(r.text, px, baseline, paint)
            }
        }

        // 4. Cara
        val top = baseline - textSize * 0.74f
        val bottom = baseline + textSize * 0.02f
        // Degradé: en todo el reloj a la vez (o en el dígito, si se mueve por su cuenta).
        val gradient = if (st?.color != null) null else if (box != null && r.matrix == null) {
            gradientShader(d, box.left, box.top, box.right, box.bottom)
        } else {
            gradientShader(d, px, top, px + runW, bottom)
        }
        val tintGradient = gradient != null && (element || d.material == ClockMaterial.METAL || d.material == ClockMaterial.NEON || d.material == ClockMaterial.STONE)
        paint.reset(textSize, r.face, d.letterSpacing)
        if (element) {
            // Textura Elements con la intensidad elegida; el resto es el color del reloj.
            paint.shader = surfaceShader(d, textSize, phase, top, bottom)
            paint.isFilterBitmap = true
            canvas.drawText(r.text, px, baseline, paint)
            if (d.elementIntensity < 100) {
                paint.reset(textSize, r.face, d.letterSpacing)
                paint.color = withAlpha(d.color, ((100 - d.elementIntensity) * 2.55f).roundToInt())
                canvas.drawText(r.text, px, baseline, paint)
            }
            elementOverlay(canvas, r, d, textSize, top, bottom)
        } else {
            applyFace(paint, d, top, bottom)
            if (gradient != null && !tintGradient) {
                paint.shader = gradient
                if (d.material == ClockMaterial.GLASS) paint.alpha = 150
            }
            if (d.material == ClockMaterial.STONE) {
                paint.shader = surfaceShader(d, textSize)
                paint.isFilterBitmap = true
                paint.colorFilter = android.graphics.PorterDuffColorFilter(
                    mix(Color.WHITE, d.color, 0.45f), android.graphics.PorterDuff.Mode.MULTIPLY,
                )
            }
            canvas.drawText(r.text, px, baseline, paint)
            if (d.material != ClockMaterial.STONE) {
                paint.reset(textSize, r.face, d.letterSpacing)
                paint.shader = surfaceShader(d, textSize)
                paint.isFilterBitmap = true
                canvas.drawText(r.text, px, baseline, paint)
            }
        }
        // En metal, neón, piedra y Elements el degradé tiñe el material (multiplica), así se conservan sus brillos.
        if (tintGradient) {
            paint.reset(textSize, r.face, d.letterSpacing)
            paint.shader = gradient
            paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.MULTIPLY)
            canvas.drawText(r.text, px, baseline, paint)
            paint.xfermode = null
        }
        if (d.chameleon > 0 && backdrop != null) {
            val m = android.graphics.Matrix(full)
            r.matrix?.let { m.preConcat(it) }
            paint.reset(textSize, r.face, d.letterSpacing)
            paint.shader = chameleonShader(backdrop, m, d)
            paint.alpha = (255 * d.chameleon / 100f).roundToInt()
            paint.colorFilter = liftFilter(d.chameleonLift)
            canvas.drawText(r.text, px, baseline, paint)
        }
        if (d.material == ClockMaterial.GLASS || d.material == ClockMaterial.GLACIUS) {
            paint.reset(textSize, r.face, d.letterSpacing)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = max(1f, textSize * 0.012f)
            paint.color = withAlpha(Color.WHITE, 170)
            canvas.drawText(r.text, px, baseline, paint)
        }

        // Baño de luz: el color de la luz cae sobre la cara, más fuerte en el lado y en los números cercanos a ella.
        if (d.lightGlow > 0) {
            paint.reset(textSize, r.face, d.letterSpacing)
            val (gx, gy, radius) = localLight?.let { p ->
                Triple(p[0], p[1], max(kotlin.math.hypot(p[0] - runCx, p[1] - runCy) * 1.25f, textSize * 0.9f))
            } ?: Triple(runCx + lx * textSize * 0.8f, runCy + ly * textSize * 0.8f, textSize * 1.6f)
            paint.shader = android.graphics.RadialGradient(
                gx, gy, radius,
                intArrayOf(withAlpha(lightColor, (235 * d.lightGlow / 100f).roundToInt()), withAlpha(lightColor, 0)),
                null, Shader.TileMode.CLAMP,
            )
            paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SCREEN)
            canvas.drawText(r.text, px, baseline, paint)
            paint.xfermode = null
        }

        // 5. Bisel: borde iluminado hacia la luz y en sombra del lado opuesto.
        if (d.bevel > 0) {
            val w = max(1f, textSize * 0.018f * d.bevel / 100f)
            val off = w * 0.6f
            paint.reset(textSize, r.face, d.letterSpacing)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = w
            paint.color = withAlpha(mix(Color.WHITE, lightColor, 0.75f), (60 + 140 * d.bevel / 100f).roundToInt())
            canvas.drawText(r.text, px + lx * off, baseline + ly * off, paint)
            paint.color = withAlpha(Color.BLACK, (40 + 110 * d.bevel / 100f).roundToInt())
            canvas.drawText(r.text, px - lx * off, baseline - ly * off, paint)
        }

        // 6. Reflejo: brillo especular del lado que mira a la luz, con el color de la luz.
        if (d.reflection > 0) {
            paint.reset(textSize, r.face, d.letterSpacing)
            val reach = max(runW, bottom - top) / 2f
            paint.shader = LinearGradient(
                runCx + lx * reach, runCy + ly * reach, runCx - lx * reach * 0.1f, runCy - ly * reach * 0.1f,
                intArrayOf(withAlpha(mix(Color.WHITE, lightColor, 0.8f), (200 * d.reflection / 100f).roundToInt()), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP,
            )
            canvas.drawText(r.text, px, baseline, paint)
        }
        canvas.restoreToCount(saved)
    }

    /** La escala sigue al tamaño del reloj. En Ignis la base de las llamas sigue el glifo. */
    private fun surfaceShader(
        d: ClockDesign, textSize: Float, phase: Float = 0f, top: Float = 0f, bottom: Float = textSize,
    ): Shader {
        val tile = ElementTextures.tile(d.material)
        val scale = textSize * (0.35f + 1.3f * d.textureScale / 100f) / tile.width
        val fire = d.material == ClockMaterial.IGNIS
        val matrix = android.graphics.Matrix().apply {
            if (fire) {
                setScale(scale, (bottom - top) / tile.height)
                postTranslate(phase * tile.width * scale, top)
            } else {
                setScale(scale, scale)
                when (d.material) {
                    ClockMaterial.VENTUS -> postTranslate(phase * tile.width * scale, 0f)
                    ClockMaterial.AQUA -> postTranslate(phase * tile.width * scale, phase * tile.height * scale)
                    ClockMaterial.LUX, ClockMaterial.AETHER -> postTranslate(0f, phase * tile.height * scale)
                    else -> Unit
                }
            }
        }
        return BitmapShader(tile, Shader.TileMode.REPEAT, if (fire) Shader.TileMode.CLAMP else Shader.TileMode.REPEAT)
            .apply { setLocalMatrix(matrix) }
    }

    /** Detalles propios de cada elemento sobre la cara: luz interna, musgo al pie, escarcha, etc. */
    private fun elementOverlay(canvas: Canvas, r: Run, d: ClockDesign, textSize: Float, top: Float, bottom: Float) {
        val pal = ElementTexture.palette(d.material)
        val k = d.elementIntensity / 100f
        paint.reset(textSize, r.face, d.letterSpacing)
        paint.shader = when (d.material) {
            ClockMaterial.AQUA -> LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(withAlpha(pal[2], (65 * k).roundToInt()), Color.TRANSPARENT, withAlpha(pal[1], (78 * k).roundToInt())),
                floatArrayOf(0f, 0.32f, 1f), Shader.TileMode.CLAMP,
            )
            ClockMaterial.GLACIUS -> LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(withAlpha(Color.WHITE, (63 * k).roundToInt()), Color.TRANSPARENT, withAlpha(pal[1], (78 * k).roundToInt())),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            )
            // Fuego: base incandescente.
            ClockMaterial.IGNIS -> LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(Color.TRANSPARENT, withAlpha(0xFFFFE08A.toInt(), (59 * k).roundToInt())),
                null, Shader.TileMode.CLAMP,
            )
            // Tierra: musgo que crece desde abajo.
            ClockMaterial.TERRA -> LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, withAlpha(pal[2], (52 * k).roundToInt())),
                floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP,
            )
            // Luz: núcleo casi blanco.
            ClockMaterial.LUX -> LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(withAlpha(Color.WHITE, (56 * k).roundToInt()), withAlpha(pal[1], (32 * k).roundToInt())),
                null, Shader.TileMode.CLAMP,
            )
            else -> null
        } ?: return
        canvas.drawText(r.text, r.x, r.baseline, paint)
    }

    /**
     * Pincel: los trazos se pintan en una capa aparte que se apoya solo sobre lo ya dibujado (SRC_ATOP), así la
     * luz, la sombra y el color quedan dentro de los números. «Borrar» quita lo pintado antes.
     */
    private fun drawPaint(canvas: Canvas, d: ClockDesign, lay: Layout) {
        val ts = lay.textSize
        val ox = lay.box.centerX()
        val oy = lay.box.centerY()
        val layer = canvas.saveLayer(null, Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP) })
        val brush = Paint(Paint.ANTI_ALIAS_FLAG)
        val path = android.graphics.Path()
        for (s in d.paint) {
            val width = s.size * ts
            brush.reset()
            brush.isAntiAlias = true
            brush.style = Paint.Style.STROKE
            brush.strokeCap = Paint.Cap.ROUND
            brush.strokeJoin = Paint.Join.ROUND
            brush.strokeWidth = width
            val alpha = (s.strength * 2.55f).roundToInt().coerceIn(0, 255)
            brush.color = when (s.tool) {
                app.aura.core.studio.PaintTool.LIGHT -> withAlpha(if (s.color == -1) Color.WHITE else s.color, alpha)
                app.aura.core.studio.PaintTool.SHADOW -> withAlpha(Color.BLACK, alpha)
                app.aura.core.studio.PaintTool.COLOR -> withAlpha(s.color, alpha)
                app.aura.core.studio.PaintTool.ERASE -> withAlpha(Color.BLACK, alpha)
            }
            if (s.tool == app.aura.core.studio.PaintTool.ERASE) {
                brush.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)
            }
            val blur = width * 0.5f * s.softness / 100f
            if (blur >= 0.5f) brush.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
            path.rewind()
            val pts = s.points
            path.moveTo(ox + pts[0] * ts, oy + pts[1] * ts)
            if (pts.size == 2) {
                path.lineTo(ox + pts[0] * ts + 0.01f, oy + pts[1] * ts) // un toque: un punto redondo
            } else {
                var i = 2
                while (i + 1 < pts.size) {
                    path.lineTo(ox + pts[i] * ts, oy + pts[i + 1] * ts)
                    i += 2
                }
            }
            canvas.drawPath(path, brush)
        }
        canvas.restoreToCount(layer)
    }

    /**
     * Pantalla → espacio del pincel (relativo al centro del reloj, en tamaños de letra). Null si el reloj no se
     * puede invertir (por ejemplo, aplastado del todo).
     */
    fun toPaintSpace(width: Int, height: Int, rawDesign: ClockDesign, extras: ClockExtras, x: Float, y: Float): Pair<Float, Float>? {
        val d = rawDesign.normalized()
        val lay = layout(d, extras, width, height)
        val inv = android.graphics.Matrix()
        if (!fullMatrix(d, lay, width, height).invert(inv)) return null
        val pt = floatArrayOf(x, y)
        inv.mapPoints(pt)
        if (!pt[0].isFinite() || !pt[1].isFinite() || lay.textSize <= 0f) return null
        return (pt[0] - lay.box.centerX()) / lay.textSize to (pt[1] - lay.box.centerY()) / lay.textSize
    }

    /** Cuántos píxeles de pantalla mide un «tamaño de letra» del pincel cerca del centro del reloj. */
    fun paintScale(width: Int, height: Int, rawDesign: ClockDesign, extras: ClockExtras): Float {
        val d = rawDesign.normalized()
        val lay = layout(d, extras, width, height)
        val pts = floatArrayOf(lay.box.centerX(), lay.box.centerY(), lay.box.centerX() + lay.textSize, lay.box.centerY())
        fullMatrix(d, lay, width, height).mapPoints(pts)
        return kotlin.math.hypot(pts[2] - pts[0], pts[3] - pts[1]).takeIf { it.isFinite() } ?: lay.textSize
    }

    /** Transformación completa del reloj en pantalla: deformación ∘ (giro + estiramiento). */
    private fun fullMatrix(d: ClockDesign, lay: Layout, width: Int, height: Int): android.graphics.Matrix {
        val warp = warpMatrix(d, lay.transform, lay.box, width, height)
        return android.graphics.Matrix(lay.transform).apply { warp?.let { postConcat(it) } }
    }

    /** Prepara [paint] para un dato de fecha y clima y devuelve dónde se dibuja (izquierda, línea base). */
    private fun placeInformation(width: Int, height: Int, style: ClockInformationStyle, text: String): Pair<Float, Float> {
        val face = style.fontId?.let(fonts) ?: Typeface.create(style.systemFont.androidFamily, Typeface.NORMAL)
        paint.reset(width * style.size.coerceIn(0.015f, 0.10f), face, 0.01f)
        val available = width * style.maxWidth.coerceIn(0.10f, 0.94f)
        val measured = paint.measureText(text)
        if (measured > available) paint.textSize *= available / measured
        val textWidth = paint.measureText(text)
        val anchor = style.x.coerceIn(0f, 1f) * width
        val left = when (style.alignment) {
            Alignment.START -> anchor
            Alignment.CENTER -> anchor - textWidth / 2f
            Alignment.END -> anchor - textWidth
        }.coerceIn(0f, (width - textWidth).coerceAtLeast(0f))
        val baseline = (style.y.coerceIn(0f, 1f) * height).coerceIn(-paint.ascent(), height - paint.descent())
        return left to baseline
    }

    /** Caja en pantalla (píxeles) de cada dato de fecha y clima visible, para tocarlo y moverlo en el editor. */
    fun informationBounds(width: Int, height: Int, rawDesign: ClockDesign, extras: ClockExtras): Map<ClockInformationField, RectF> {
        val d = rawDesign.normalized()
        return extras.information.mapNotNull { (field, text) ->
            val style = d.informationStyle(field)
            if (!style.visible || text.isBlank()) return@mapNotNull null
            val (left, baseline) = placeInformation(width, height, style, text)
            field to RectF(left, baseline + paint.ascent(), left + paint.measureText(text), baseline + paint.descent())
        }.toMap()
    }

    /** Rectángulos de los glifos visibles, con la deformación y las posiciones reales del reloj. */
    fun informationObstacles(width: Int, height: Int, rawDesign: ClockDesign, extras: ClockExtras): List<InformationBounds> {
        val design = rawDesign.normalized()
        if (design.opacity == 0) return emptyList()
        val lay = layout(design, extras, width, height)
        val full = fullMatrix(design, lay, width, height)
        val matrix = android.graphics.Matrix()
        val bounds = Rect()
        return lay.runs.mapNotNull { run ->
            if (run.style?.hidden == true || run.style?.opacity == 0) return@mapNotNull null
            paint.reset(lay.textSize, run.face, design.letterSpacing)
            paint.getTextBounds(run.text, 0, run.text.length, bounds)
            if (bounds.isEmpty) return@mapNotNull null
            val box = RectF(
                run.x + bounds.left, run.baseline + bounds.top,
                run.x + max(bounds.right.toFloat(), run.width), run.baseline + bounds.bottom,
            )
            matrix.set(full)
            run.matrix?.let { matrix.preConcat(it) }
            matrix.mapRect(box)
            InformationBounds(box.left / width, box.top / height, box.right / width, box.bottom / height)
        }
    }

    /**
     * Caja de cada dígito en pantalla (con su transformación propia y la del reloj), para tocarlo,
     * seleccionarlo y calcular guías magnéticas en el editor. Vacío si el reloj no es artístico.
     */
    fun digitBounds(width: Int, height: Int, rawDesign: ClockDesign, extras: ClockExtras): Map<DigitSlot, RectF> {
        val d = rawDesign.normalized()
        if (!d.artistic.enabled) return emptyMap()
        val lay = layout(d, extras, width, height)
        val full = fullMatrix(d, lay, width, height)
        return lay.runs.mapNotNull { r ->
            val slot = r.slot ?: return@mapNotNull null
            val box = RectF(r.x, r.baseline - lay.textSize * 0.74f, r.x + r.width, r.baseline + lay.textSize * 0.04f)
            val m = android.graphics.Matrix(full)
            r.matrix?.let { m.preConcat(it) }
            m.mapRect(box)
            slot to box
        }.toMap()
    }

    /**
     * Esquinas del reloj en pantalla (arriba-izq., arriba-der., abajo-der., abajo-izq.; pares x,y),
     * ya giradas, estiradas y deformadas: son los tiradores del modo «Deformar».
     */
    fun quad(width: Int, height: Int, rawDesign: ClockDesign, extras: ClockExtras): FloatArray {
        val d = rawDesign.normalized()
        val lay = layout(d, extras, width, height)
        val pts = boxCorners(lay.box)
        lay.transform.mapPoints(pts)
        if (d.warp.size == 8) for (i in 0 until 8) pts[i] += d.warp[i] * (if (i % 2 == 0) width else height)
        return pts
    }

    /**
     * Dónde va cada grupo de cifras (sin girar ni estirar). En horizontal: horas, «:» y minutos en
     * una línea; al separar desde el centro las horas van a la izquierda, los minutos a la derecha y
     * los dos puntos quedan siempre en el medio del hueco. En vertical: horas arriba y minutos abajo,
     * cada línea centrada; al separar se alejan hacia arriba y hacia abajo.
     */
    private fun layout(d: ClockDesign, extras: ClockExtras, width: Int, height: Int): Layout {
        val lay = layoutAt(d, d.size, extras, width, height)
        // Si el reloj no entra a lo ancho (p. ej. un diseño enorme con «p. m.»), se achica hasta entrar.
        // También al separar: los grupos van hasta los bordes, pero sin pasarse.
        val cx = d.centerX * width
        val available = (2f * minOf(cx, width - cx) - width * 0.04f).coerceAtLeast(width * 0.3f)
        val wide = lay.box.width() * d.stretchX
        return if (wide <= available) lay else layoutAt(d, d.size * available / wide, extras, width, height)
    }

    private fun layoutAt(d: ClockDesign, size: Float, extras: ClockExtras, width: Int, height: Int): Layout {
        val textSize = size * width
        val custom = d.customFont?.let(fonts)
        val family = custom ?: Typeface.create(d.font.androidFamily, Typeface.NORMAL)
        val hoursFace = when {
            !d.boldHours -> family
            custom != null -> Typeface.create(custom, Typeface.BOLD)
            else -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val cx = d.centerX * width
        val cy = d.centerY * height
        // Transformación del reloj: giro y estiramiento alrededor de su centro.
        val transform = android.graphics.Matrix().apply {
            postScale(d.stretchX, d.stretchY, cx, cy)
            postRotate(d.rotation, cx, cy)
        }
        fun measure(text: String, face: Typeface): Float {
            paint.reset(textSize, face, d.letterSpacing)
            return paint.measureText(text)
        }
        val hasColon = extras.minutes.startsWith(":") && d.showColon
        val minutes = extras.minutes.removePrefix(":")
        val hW = measure(extras.hours, hoursFace)
        val mW = measure(minutes, family)

        if (d.layout == ClockLayout.VERTICAL) {
            // Distancia entre las dos líneas de base; el centro del reloj queda entre ambas.
            val step = textSize * 0.86f
            val bH0 = cy - step / 2f + textSize * 0.36f
            val bM0 = cy + step / 2f + textSize * 0.36f
            var up = 0f
            var down = 0f
            if (d.spread > 0f) {
                val margin = width * 0.03f
                val half = (step / 2f + textSize * 0.44f) * d.stretchY
                up = d.spread * (cy - half - margin).coerceAtLeast(0f) / d.stretchY
                down = d.spread * (height - margin - (cy + half)).coerceAtLeast(0f) / d.stretchY
            }
            val bH = bH0 - up
            val bM = bM0 + down
            val runs = listOf(
                Run(extras.hours, hoursFace, cx - hW / 2f, bH, hW),
                Run(minutes, family, cx - mW / 2f, bM, mW, minutes = true),
            )
            val w = max(hW, mW)
            val box = RectF(cx - w / 2f, bH - textSize * 0.80f, cx + w / 2f, bM + textSize * 0.08f)
            return Layout(splitDigits(runs, d, textSize, width, height), box, textSize, transform, bM)
        }

        // Sin los dos puntos queda su hueco, así las cifras no se pegan.
        val sW = if (extras.minutes.startsWith(":")) measure(":", family) else 0f
        val total = hW + sW + mW
        val (shiftH, shiftM) = spreadShifts(d, cx, total, width)
        val startX = cx - total / 2f
        val baseline = cy + textSize * 0.36f
        val runs = buildList {
            add(Run(extras.hours, hoursFace, startX - shiftH, baseline, hW))
            // Los dos puntos, centrados en el hueco entre horas y minutos.
            if (hasColon) add(Run(":", family, startX + hW + (shiftM - shiftH) / 2f, baseline, sW))
            add(Run(minutes, family, startX + hW + sW + shiftM, baseline, mW, minutes = true))
        }
        val box = RectF(startX - shiftH, baseline - textSize * 0.80f, startX + total + shiftM, baseline + textSize * 0.08f)
        return Layout(splitDigits(runs, d, textSize, width, height), box, textSize, transform, baseline)
    }

    /**
     * Reloj artístico: separa horas y minutos en dígitos independientes (cada uno en su lugar fijo, así
     * conserva su estilo aunque cambie la hora) y les aplica su transformación, fuente y estilo.
     */
    private fun splitDigits(runs: List<Run>, d: ClockDesign, textSize: Float, width: Int, height: Int): List<Run> {
        if (!d.artistic.enabled) return runs
        val hoursRun = runs.first()
        val minutesRun = runs.last()
        val out = mutableListOf<Run>()
        fun explode(run: Run, slots: List<DigitSlot>) {
            var x = run.x
            var digitIndex = 0
            val digitCount = run.text.count { it.isDigit() }
            run.text.forEach { ch ->
                paint.reset(textSize, run.face, d.letterSpacing)
                val w = paint.measureText(ch.toString())
                val slot = if (ch.isDigit()) slots.getOrNull(slots.size - digitCount + digitIndex++) else null
                if (slot == null) {
                    if (!ch.isWhitespace()) out += Run(ch.toString(), run.face, x, run.baseline, w, minutes = run.minutes)
                } else {
                    val st = d.artistic.style(slot)
                    val face = st.fontId?.let(fonts) ?: run.face
                    paint.reset(textSize, face, d.letterSpacing)
                    val fw = paint.measureText(ch.toString())
                    val fx = x + (w - fw) / 2f
                    val pivotX = fx + fw / 2f
                    val pivotY = run.baseline - textSize * 0.36f
                    val m = android.graphics.Matrix().apply {
                        postSkew(-st.skewX * 0.6f, 0f, pivotX, pivotY)
                        postScale(st.scaleX, st.scaleY, pivotX, pivotY)
                        postRotate(st.rotation, pivotX, pivotY)
                        postTranslate(st.offsetX * width / d.stretchX, st.offsetY * height / d.stretchY)
                    }
                    out += Run(ch.toString(), face, fx, run.baseline, fw, slot, st, m, minutes = run.minutes)
                }
                x += w
            }
        }
        explode(hoursRun, listOf(DigitSlot.HOUR_TENS, DigitSlot.HOUR_UNITS))
        runs.drop(1).dropLast(1).forEach { out += it } // los dos puntos
        explode(minutesRun, listOf(DigitSlot.MINUTE_TENS, DigitSlot.MINUTE_UNITS))
        return out
    }

    /**
     * Separación desde el centro: al 100 % el borde exterior de las horas toca el margen izquierdo y
     * el de los minutos el derecho (teniendo en cuenta el estiramiento horizontal).
     */
    private fun spreadShifts(d: ClockDesign, cx: Float, total: Float, width: Int): Pair<Float, Float> {
        if (d.spread <= 0f) return 0f to 0f
        val margin = width * 0.03f
        val half = total * d.stretchX / 2f
        val left = (cx - half - margin).coerceAtLeast(0f) / d.stretchX
        val right = (width - margin - (cx + half)).coerceAtLeast(0f) / d.stretchX
        return d.spread * left to d.spread * right
    }

    /** Esquinas de una caja: arriba-izq., arriba-der., abajo-der., abajo-izq. */
    private fun boxCorners(b: RectF): FloatArray =
        floatArrayOf(b.left, b.top, b.right, b.top, b.right, b.bottom, b.left, b.bottom)

    /** Deformación por esquinas en coordenadas de pantalla (después del giro y el estiramiento). */
    private fun warpMatrix(d: ClockDesign, transform: android.graphics.Matrix, box: RectF, width: Int, height: Int): android.graphics.Matrix? {
        if (d.warp.size != 8) return null
        val src = boxCorners(box)
        transform.mapPoints(src)
        val dst = FloatArray(8) { i -> src[i] + d.warp[i] * (if (i % 2 == 0) width else height) }
        if (!isConvex(dst)) return null // esquinas cruzadas: deformación imposible, se ignora
        return android.graphics.Matrix().takeIf { it.setPolyToPoly(src, 0, dst, 0, 4) }
    }

    private fun isConvex(q: FloatArray): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val ax = q[((i + 1) % 4) * 2] - q[i * 2]
            val ay = q[((i + 1) % 4) * 2 + 1] - q[i * 2 + 1]
            val bx = q[((i + 2) % 4) * 2] - q[((i + 1) % 4) * 2]
            val by = q[((i + 2) % 4) * 2 + 1] - q[((i + 1) % 4) * 2 + 1]
            val cross = ax * by - ay * bx
            val sgn = if (cross > 0) 1 else if (cross < 0) -1 else 0
            if (sgn == 0) return false
            if (sign == 0) sign = sgn else if (sgn != sign) return false
        }
        return true
    }

    /** Caja del reloj en el lienzo (girada y estirada), para tocarlo y moverlo en el editor. */
    fun bounds(width: Int, height: Int, d: ClockDesign, extras: ClockExtras): Rect {
        val lay = layout(d.normalized(), extras, width, height)
        val r = RectF(lay.box).apply { inset(-lay.textSize * 0.08f, -lay.textSize * 0.15f) }
        lay.transform.mapRect(r)
        return Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
    }

    /**
     * La foto que queda detrás de los números, alineada píxel a píxel aunque el reloj esté girado o
     * estirado: matriz local = transformación del reloj⁻¹ · colocación de la foto.
     */
    private fun chameleonShader(b: Backdrop, transform: android.graphics.Matrix, d: ClockDesign): Shader {
        val inverse = android.graphics.Matrix()
        transform.invert(inverse)
        val local = android.graphics.Matrix(b.matrix).apply { postConcat(inverse) }
        return BitmapShader(b.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(local) }
    }

    /** Aclarar/oscurecer el camuflaje: escala y desplazamiento de luminancia. */
    private fun liftFilter(lift: Int): android.graphics.ColorFilter? {
        if (lift == 0) return null
        val k = lift / 100f
        val scale = if (k > 0) 1f - 0.35f * k else 1f + k * 0.6f
        val offset = if (k > 0) 255f * 0.45f * k else 0f
        val m = floatArrayOf(
            scale, 0f, 0f, 0f, offset,
            0f, scale, 0f, 0f, offset,
            0f, 0f, scale, 0f, offset,
            0f, 0f, 0f, 1f, 0f,
        )
        return android.graphics.ColorMatrixColorFilter(m)
    }

    /** Color medio del fondo en la zona del reloj (8×8 muestras). */
    private fun averageBehind(b: Backdrop, cx: Float, cy: Float, w: Float, h: Float): Int {
        val sample = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val m = android.graphics.Matrix(b.matrix).apply {
            postTranslate(-(cx - w / 2f), -(cy - h / 2f))
            postScale(8f / max(1f, w), 8f / max(1f, h))
        }
        Canvas(sample).drawBitmap(b.bitmap, m, Paint(Paint.FILTER_BITMAP_FLAG))
        var r = 0
        var g = 0
        var bl = 0
        val px = IntArray(64)
        sample.getPixels(px, 0, 8, 0, 0, 8, 8)
        px.forEach { r += Color.red(it); g += Color.green(it); bl += Color.blue(it) }
        sample.recycle()
        return Color.rgb(r / 64, g / 64, bl / 64)
    }

    private fun applyFace(p: Paint, d: ClockDesign, top: Float, bottom: Float) {
        when (d.material) {
            ClockMaterial.MINIMAL -> p.color = d.color
            ClockMaterial.METAL -> {
                val tint = mix(Color.WHITE, d.accentColor, 0.25f)
                p.shader = LinearGradient(
                    0f, top, 0f, bottom,
                    intArrayOf(lighten(tint, 0.6f), tint, shade(tint, 0.45f), lighten(tint, 0.35f), shade(tint, 0.6f)),
                    floatArrayOf(0f, 0.35f, 0.52f, 0.7f, 1f), Shader.TileMode.CLAMP,
                )
            }
            ClockMaterial.GLASS -> {
                p.shader = LinearGradient(
                    0f, top, 0f, bottom,
                    intArrayOf(withAlpha(d.color, 150), withAlpha(d.color, 60), withAlpha(d.color, 110)),
                    null, Shader.TileMode.CLAMP,
                )
            }
            ClockMaterial.NEON -> {
                p.shader = LinearGradient(
                    0f, top, 0f, bottom,
                    intArrayOf(lighten(d.accentColor, 0.64f), lighten(d.accentColor, 0.91f), lighten(d.accentColor, 0.39f)),
                    floatArrayOf(0f, 0.36f, 1f), Shader.TileMode.CLAMP,
                )
            }
            else -> p.color = d.color
        }
    }

    /** Degradé de la cara entre [ClockDesign.color] y [ClockDesign.gradientColor], en la dirección elegida. */
    private fun gradientShader(d: ClockDesign, left: Float, top: Float, right: Float, bottom: Float): Shader? {
        val to = d.gradientColor ?: return null
        val a = Math.toRadians(d.gradientAngle.toDouble())
        val vx = cos(a).toFloat()
        val vy = sin(a).toFloat()
        val gx = (left + right) / 2f
        val gy = (top + bottom) / 2f
        val reach = kotlin.math.abs(vx) * (right - left) / 2f + kotlin.math.abs(vy) * (bottom - top) / 2f
        return LinearGradient(gx - vx * reach, gy - vy * reach, gx + vx * reach, gy + vy * reach, d.color, to, Shader.TileMode.CLAMP)
    }

    private fun sideColor(d: ClockDesign): Int = when (d.material) {
        ClockMaterial.METAL -> shade(mix(Color.WHITE, d.accentColor, 0.3f), 0.55f)
        ClockMaterial.GLASS -> withAlpha(shade(d.color, 0.6f), 120)
        ClockMaterial.NEON -> shade(d.accentColor, 0.4f)
        ClockMaterial.STONE -> 0xFF4E4A46.toInt()
        ClockMaterial.MINIMAL -> shade(d.color, 0.55f)
        else -> shade(ElementTexture.palette(d.material)[1], 0.8f)
    }

    /**
     * Un grupo de cifras ya colocado: texto, tipografía, x izquierda, línea de base y ancho. Si es un
     * dígito independiente, también su lugar, su estilo y su transformación propia.
     */
    private class Run(
        val text: String,
        val face: Typeface,
        val x: Float,
        val baseline: Float,
        val width: Float,
        val slot: DigitSlot? = null,
        val style: DigitStyle? = null,
        val matrix: android.graphics.Matrix? = null,
        /** Son los minutos (para «Combinado»: horas de un color y minutos de otro). */
        val minutes: Boolean = false,
    )

    /** Disposición del reloj: grupos, caja que los contiene (para la deformación) y última línea de base. */
    private class Layout(val runs: List<Run>, val box: RectF, val textSize: Float, val transform: android.graphics.Matrix, val lastBaseline: Float)

    companion object {
        private fun Paint.reset(size: Float, face: Typeface, spacing: Float) {
            reset()
            isAntiAlias = true
            isSubpixelText = true
            textSize = size
            typeface = face
            letterSpacing = spacing
        }

        fun withAlpha(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
        fun shade(c: Int, k: Float) = Color.argb(Color.alpha(c), (Color.red(c) * k).toInt(), (Color.green(c) * k).toInt(), (Color.blue(c) * k).toInt())
        fun lighten(c: Int, k: Float) = mix(c, Color.WHITE, k)
        fun mix(a: Int, b: Int, t: Float) = Color.argb(
            (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t).toInt(),
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
        )
    }
}
