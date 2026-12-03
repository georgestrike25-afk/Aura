package app.aura.core

import app.aura.core.studio.ClockDesign
import app.aura.core.studio.PaintStroke
import app.aura.core.studio.PaintTool
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class PaintStrokeTest {
    @Test
    fun strokesAreClampedAndSurviveJson() {
        val d = ClockDesign(paint = listOf(
            PaintStroke(PaintTool.LIGHT, size = 9f, strength = 300, points = listOf(0f, 0f, 0.5f, Float.NaN, 1f)),
            PaintStroke(PaintTool.COLOR, points = listOf(1f)), // un solo número: no es un punto, se descarta
        )).normalized()
        assertEquals(1, d.paint.size)
        val s = d.paint[0]
        assertEquals(0.8f, s.size)
        assertEquals(100, s.strength)
        assertEquals(listOf(0f, 0f, 0.5f, 0f), s.points)
        val json = Json { ignoreUnknownKeys = true }
        assertEquals(d, json.decodeFromString(ClockDesign.serializer(), json.encodeToString(ClockDesign.serializer(), d)))
        // Diseños viejos (sin pincel) se siguen leyendo.
        assertEquals(emptyList<PaintStroke>(), json.decodeFromString(ClockDesign.serializer(), "{}").paint)
    }
}
