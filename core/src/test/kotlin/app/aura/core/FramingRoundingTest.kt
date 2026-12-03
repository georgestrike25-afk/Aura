package app.aura.core

import app.aura.core.studio.Framing
import app.aura.core.studio.PhotoFrame
import org.junit.Assert.assertTrue
import org.junit.Test

class FramingRoundingTest {
    /** Lienzos chicos (la vista de 72 px de «Tomar de la foto») con fotos de cualquier tamaño: nunca se cierra. */
    @Test
    fun anyPhotoOnAnyCanvasPlacesWithoutCrashing() {
        var checked = 0
        for (iw in listOf(1080, 1440, 2160, 3024, 4000, 4032, 1179, 1290, 997)) {
            for (ih in listOf(2340, 3120, 4032, 3000, 2556, 2796, 1333)) {
                for (cw in listOf(72, 480, 1080, 1440, 389)) {
                    for (ch in listOf(156, 1040, 2340, 3120, 843)) {
                        val p = Framing.place(iw, ih, cw, ch, PhotoFrame(offsetX = 0.3f, offsetY = -0.4f))
                        assertTrue(p.scale > 0f)
                        checked++
                    }
                }
            }
        }
        assertTrue(checked > 1000)
    }
}
