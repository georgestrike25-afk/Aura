package app.aura.core

import app.aura.core.studio.ClockDesign
import app.aura.core.studio.ClockLayout
import app.aura.core.studio.DesignShare
import app.aura.core.studio.PhotoFrame
import app.aura.core.studio.SignatureSource
import app.aura.core.studio.StudioProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignShareTest {
    private val source = SignatureSource(
        "https://raw.githubusercontent.com/georgestrike25-afk/Aura/main/signature/", "el-balcon-1234",
        "El balcón de la sábana quieta", "photos/abc.webp", "photos/abc-thumb.webp",
    )
    private val project = StudioProject(
        id = "x", name = "El balcón", createdAt = 1, updatedAt = 2, source = source,
        design = ClockDesign(customFont = "clock_bodonimoda", layout = ClockLayout.VERTICAL, size = 0.31f, centerY = 0.4f, color = 0xFFE1DECD.toInt()),
        frame = PhotoFrame(zoom = 1.2f, offsetX = 0.05f),
    )

    @Test
    fun aDesignTravelsInAShortCode() {
        val shared = DesignShare.of(project)!!
        val code = DesignShare.encode(shared)
        assertTrue(code.startsWith(DesignShare.PREFIX))
        assertTrue("entra en un QR: ${code.length}", code.length < 1200)
        val back = DesignShare.decode(code)!!
        assertEquals(shared.name, back.name)
        assertEquals(source, back.source)
        assertEquals(project.design.normalized(), back.design)
        assertEquals(project.frame, back.frame)
    }

    @Test
    fun findsTheCodeInsideAMessage() {
        val shared = DesignShare.of(project)!!
        val msg = DesignShare.message(shared, DesignShare.encode(shared))
        assertNotNull(DesignShare.decode("Mirá esto 👇\n$msg\nsaludos"))
    }

    @Test
    fun onlySignatureDesignsGetACodeAndGarbageIsIgnored() {
        assertNull(DesignShare.of(project.copy(source = null)))
        assertNull(DesignShare.decode("hola"))
        assertNull(DesignShare.decode("AURA1:no-es-un-codigo"))
        assertNull(DesignShare.decode(null))
    }
}
