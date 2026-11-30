package app.aura.core

import app.aura.core.studio.PhotoLight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoLightTest {
    private val w = 72
    private val h = 156

    @Test
    fun findsTheWarmLightOfThePhoto() {
        // Noche azul con un zorro de brasas naranja a la izquierda, en el medio.
        val px = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            if (x in 14..24 && y in 70..86) 0xFFFF9A3C.toInt() else 0xFF0E1A2E.toInt()
        }
        val found = PhotoLight.find(px, w, h)
        assertNotNull(found)
        val s = found!!
        assertEquals(0.27f, s.x, 0.05f)
        assertEquals(0.50f, s.y, 0.05f)
        val r = (s.color shr 16) and 0xFF
        val g = (s.color shr 8) and 0xFF
        val b = s.color and 0xFF
        assertTrue("naranja: $r $g $b", r == 255 && g in 120..190 && b < 100)
        // Reloj a la derecha: la luz le llega desde la izquierda (≈180°).
        val angle = PhotoLight.angleFrom(0.75f, 0.45f, s, h / w.toFloat())
        assertTrue("ángulo $angle", angle in 160..200)
    }

    @Test
    fun aFlatPhotoHasNoLightSource() {
        assertNull(PhotoLight.find(IntArray(w * h) { 0xFF556677.toInt() }, w, h))
    }
}
