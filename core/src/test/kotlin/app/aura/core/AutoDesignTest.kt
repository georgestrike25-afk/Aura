package app.aura.core

import app.aura.core.studio.AutoDesign
import app.aura.core.studio.ClockDesign
import app.aura.core.studio.ClockInformationMode
import app.aura.core.studio.FontMetrics
import app.aura.core.studio.Fusion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

class AutoDesignTest {
    private val width = 72
    private val height = 156

    /** Foto verde azulada oscura con un helecho claro: como la del video del usuario. */
    private val forest = IntArray(width * height) { i ->
        val x = i % width
        val y = i / width
        when {
            x in 30..42 && y > 60 -> 0xFF6FBF7A.toInt() // helecho
            y < 50 -> 0xFF1E3A3F.toInt() // niebla turquesa oscura
            else -> 0xFF14302A.toInt()
        }
    }

    private val mask = IntArray(width * height) { i ->
        if (i % width in 28..44 && i / width >= 60) 0xFF000000.toInt() else 0
    }

    private fun hueDistance(a: Float, b: Float) = min(abs(a - b), 360f - abs(a - b))

    @Test
    fun threeDifferentStylesOnlyTheClock() {
        val p = AutoDesign.propose(forest, width, height, null, 0)
        assertEquals(3, p.size)
        assertEquals(3, p.map { it.title }.distinct().size)
        assertEquals(3, p.map { it.design.customFont }.distinct().size)
        assertTrue(p.all { !it.design.showDate && !it.design.showWeather && it.design.informationMode == ClockInformationMode.PURE })
        p.forEach { assertEquals(it.design, it.design.normalized()) }
        assertFalse(p.any { it.design.behindSubject })
    }

    @Test
    fun roundsAreRandomAndUseManyFonts() {
        val rounds = (0 until 12).map { AutoDesign.propose(forest, width, height, null, it) }
        val fonts = rounds.flatten().mapNotNull { it.design.customFont }.toSet()
        val styles = rounds.flatten().map { it.title }.toSet()
        assertTrue("fuentes distintas: ${fonts.size}", fonts.size >= 12)
        assertEquals(AutoDesign.Style.entries.size, styles.size)
        assertTrue(fonts.all { it in FontMetrics.digits })
        assertNotEquals(rounds[0].map { it.design }, rounds[1].map { it.design })
        // Misma foto y misma vuelta: mismo resultado (se puede volver a una propuesta).
        assertEquals(rounds[3].map { it.design }, AutoDesign.propose(forest, width, height, null, 3).map { it.design })
    }

    @Test
    fun colorsComeFromThePhotoAndStayLegible() {
        val photoHue = AutoDesign.hsl(0xFF1E3A3F.toInt())[0]
        for (round in 0 until 8) {
            for (p in AutoDesign.propose(forest, width, height, null, round)) {
                val d = p.design
                // Nada de blanco puro ni del naranja fijo de antes.
                assertNotEquals(0xFFFFFFFF.toInt(), d.color)
                assertNotEquals(0xFFE8572A.toInt(), d.accentColor)
                // Sobre una foto oscura, cifras claras con buen contraste.
                assertTrue("${p.title}: ${Integer.toHexString(d.color)}", Fusion.contrastRatio(Fusion.luminance(d.color), 0.05f) >= 1.9f)
            }
        }
        // El esquema «tono» usa el color de la foto.
        val (main, accent) = AutoDesign.colors(Fusion.analyze(forest, width, height), 0.08f, AutoDesign.Scheme.TINT)
        val greenish = listOf(AutoDesign.hsl(main)[0], AutoDesign.hsl(accent)[0]).all { hueDistance(it, photoHue) < 60f }
        assertTrue("tono de la foto", greenish)
    }

    @Test
    fun withSubjectTheClockGoesBehindItAndStaysOnScreen() {
        for (round in 0 until 10) {
            for (p in AutoDesign.propose(forest, width, height, mask, round)) {
                val d = p.design
                if (p.title != "Editorial") assertTrue("${p.title} detrás del sujeto", d.behindSubject)
                assertTrue(d.centerY in 0.05f..0.7f)
                assertTrue(d.centerX in 0.15f..0.85f)
            }
        }
    }

    @Test
    fun keepsSavedHourFormat() {
        val ref = ClockDesign(hourFormat = app.aura.core.time.HourFormat.H24)
        assertTrue(AutoDesign.propose(forest, width, height, null, 0, ref).all { it.design.hourFormat == ref.hourFormat })
    }

    private val fire = IntArray(width * height) { i ->
        val y = i / width
        when {
            y > 90 -> 0xFFF07A1E.toInt() // llamas naranjas
            y > 70 -> 0xFFD6401A.toInt()
            else -> 0xFF1A0E0A.toInt() // noche
        }
    }
    private val sea = IntArray(width * height) { i -> if (i / width > 80) 0xFF1F7FA8.toInt() else 0xFF2A9CC7.toInt() }

    @Test
    fun fireSceneUsesAFireFontWithoutIgnisMaterial() {
        for (round in listOf(0, 4, 8)) {
            val first = AutoDesign.propose(fire, width, height, null, round).first().design
            assertEquals("clock_rubikburned", first.customFont)
        }
        // Ni Aqua ni Ignis se eligen solos en ninguna tanda.
        val all = (0 until 12).flatMap { AutoDesign.propose(fire, width, height, null, it) + AutoDesign.propose(sea, width, height, null, it) }
        assertTrue(all.none { it.design.material == app.aura.core.studio.ClockMaterial.IGNIS || it.design.material == app.aura.core.studio.ClockMaterial.AQUA })
    }

    @Test
    fun waterSceneUsesAWaterFont() {
        val first = AutoDesign.propose(sea, width, height, null, 0).first().design
        assertTrue(first.customFont in setOf("clock_rubikwetpaint", "clock_rubikpuddles"))
    }

    @Test
    fun importedThemedFontHasPriority() {
        val burn = AutoDesign.ThemedFont("user:123_Burn.otf", 0.45f, 0.8f, AutoDesign.themeOfName("Burn")!!)
        assertEquals(AutoDesign.Theme.FIRE, burn.theme)
        assertEquals(AutoDesign.Theme.WATER, AutoDesign.themeOfName("WaterSplash"))
        assertEquals(null, AutoDesign.themeOfName("Montserrat"))
        val first = AutoDesign.propose(fire, width, height, null, 0, userFonts = listOf(burn)).first().design
        assertEquals("user:123_Burn.otf", first.customFont)
        // En una escena común no se fuerza nada temático.
        assertTrue(AutoDesign.propose(forest, width, height, null, 0, userFonts = listOf(burn)).none { it.design.customFont == burn.id })
    }

    @Test
    fun sessionSaltAndRecentHistoryGiveVariety() {
        val a = AutoDesign.propose(forest, width, height, null, 0, salt = 1)
        val b = AutoDesign.propose(forest, width, height, null, 0, salt = 2)
        assertNotEquals(a.map { it.design }, b.map { it.design })
        // Los estilos y fuentes recientes se evitan.
        val recent = a.map { AutoDesign.Style.entries.first { s -> s.title == it.title } }.toSet()
        val fonts = a.mapNotNull { it.design.customFont }.toSet()
        val next = AutoDesign.propose(forest, width, height, null, 1, salt = 1, avoidFonts = fonts, recentStyles = recent)
        assertTrue(next.none { it.design.customFont in fonts })
        assertTrue(next.none { AutoDesign.Style.entries.first { s -> s.title == it.title } in recent })
    }

    /** Máscara con un rectángulo de sujeto (fracciones del lienzo). */
    private fun box(x0: Float, y0: Float, x1: Float, y1: Float) = IntArray(width * height) { i ->
        val x = (i % width) / width.toFloat()
        val y = (i / width) / height.toFloat()
        if (x in x0..x1 && y in y0..y1) 0xFF000000.toInt() else 0
    }

    @Test
    fun readsTheCompositionOfThePhoto() {
        fun comp(m: IntArray) = AutoDesign.composition(m, width, height)
        assertEquals(AutoDesign.Composition.CENTER, comp(box(0.36f, 0.38f, 0.64f, 1f)))
        assertEquals(AutoDesign.Composition.BEHIND, comp(box(0.15f, 0.40f, 0.85f, 1f)))
        assertEquals(AutoDesign.Composition.STACKED, comp(box(0.42f, 0.20f, 0.58f, 1f)))
        assertEquals(AutoDesign.Composition.SIDE, comp(box(0.05f, 0.30f, 0.45f, 1f)))
        assertEquals(AutoDesign.Composition.GIANT, comp(box(0.30f, 0.65f, 0.70f, 1f)))
        assertEquals(AutoDesign.Composition.ABOVE, comp(box(0.30f, 0.20f, 0.70f, 0.50f)))
        assertEquals(AutoDesign.Composition.SCALE, comp(box(0.44f, 0.78f, 0.56f, 0.92f)))
        assertEquals(null, AutoDesign.composition(null, width, height))
    }

    @Test
    fun theFirstProposalsFitTheComposition() {
        val cases = mapOf(
            box(0.05f, 0.30f, 0.45f, 1f) to AutoDesign.Composition.SIDE,
            box(0.30f, 0.20f, 0.70f, 0.50f) to AutoDesign.Composition.ABOVE,
            box(0.15f, 0.40f, 0.85f, 1f) to AutoDesign.Composition.BEHIND,
        )
        for ((m, comp) in cases) for (round in 1..3) {
            val p = AutoDesign.propose(forest, width, height, m, round)
            val styles = p.map { pr -> AutoDesign.Style.entries.first { it.title == pr.title } }
            assertTrue("$comp: ${styles}", styles.take(2).all { it in comp.styles })
            assertEquals(3, styles.distinct().size)
            p.forEach { assertTrue(it.design.centerY in 0.05f..0.72f) }
        }
        // «Sobre el reloj»: los números van debajo del sujeto, que tapa su borde de arriba.
        val above = AutoDesign.propose(forest, width, height, box(0.30f, 0.20f, 0.70f, 0.50f), 1)
            .first { it.title == AutoDesign.Style.ABOVE.title }.design
        assertTrue(above.centerY > 0.5f && above.behindSubject)
        // «Columna»: pegada al costado libre (el sujeto está a la izquierda).
        val column = (1..4).flatMap { AutoDesign.propose(forest, width, height, box(0.05f, 0.30f, 0.45f, 1f), it) }
            .first { it.title == AutoDesign.Style.COLUMN.title }.design
        assertTrue(column.centerX > 0.7f && column.layout == app.aura.core.studio.ClockLayout.VERTICAL)
    }

    @Test
    fun sixProposalsInsideTheCompositionWithOrWithoutDateAndWeather() {
        val side = box(0.05f, 0.30f, 0.45f, 1f)
        val reading = AutoDesign.read(side, width, height)!!
        assertEquals(AutoDesign.Composition.SIDE, reading.composition)
        assertEquals(1, reading.freeSide)
        assertTrue(AutoDesign.explain(reading.composition, reading).contains("izquierda"))
        for (round in 0..4) {
            val only = AutoDesign.propose(forest, width, height, side, round, count = 6)
            assertEquals(6, only.size)
            assertTrue(only.all { pr -> AutoDesign.Style.entries.first { it.title == pr.title } in AutoDesign.Composition.SIDE.styles })
            assertTrue("fuentes distintas", only.map { it.design.customFont }.distinct().size == 6)
            assertTrue("solo la hora", only.all { it.design.informationMode == ClockInformationMode.PURE })
            val info = AutoDesign.propose(forest, width, height, side, round, count = 6, withInformation = true)
            for (pr in info) {
                val d = pr.design
                assertEquals(ClockInformationMode.ESSENTIAL, d.informationMode)
                val date = d.informationStyles.getValue(app.aura.core.studio.ClockInformationField.DATE)
                val temp = d.informationStyles.getValue(app.aura.core.studio.ClockInformationField.TEMPERATURE)
                assertTrue("dentro de la pantalla", date.y in 0.06f..0.95f && temp.y in 0.06f..0.95f)
                // En la columna de la derecha, alineados a la derecha (lejos del sujeto).
                if (d.centerX > 0.58f) assertEquals(app.aura.core.style.Alignment.END, date.alignment)
            }
        }
        // Composición elegida a mano: todas las propuestas son de esa composición.
        val forced = AutoDesign.propose(forest, width, height, side, 0, count = 6, composition = AutoDesign.Composition.GIANT)
        assertTrue(forced.all { pr -> AutoDesign.Style.entries.first { it.title == pr.title } in AutoDesign.Composition.GIANT.styles })
        // Sin máscara, el lado indicado a mano: sujeto a la derecha → columna a la izquierda.
        val manual = AutoDesign.propose(forest, width, height, null, 0, count = 4, composition = AutoDesign.Composition.SIDE, subjectSide = 1)
        val columns = manual.filter { it.title == AutoDesign.Style.COLUMN.title || it.title == AutoDesign.Style.LATERAL.title }
        assertTrue(columns.isNotEmpty() && columns.all { it.design.centerX < 0.5f })
        val left = AutoDesign.propose(forest, width, height, null, 0, count = 4, composition = AutoDesign.Composition.SIDE, subjectSide = -1)
        assertTrue(left.filter { it.title == AutoDesign.Style.COLUMN.title || it.title == AutoDesign.Style.LATERAL.title }.all { it.design.centerX > 0.5f })
        // Foto de fuego (estilo temático): igual todas las propuestas respetan la composición elegida.
        for (round in 0..7) {
            val fireSide = AutoDesign.propose(fire, width, height, null, round, count = 4, composition = AutoDesign.Composition.SIDE, subjectSide = 1)
            assertTrue("$round: ${fireSide.map { it.title }}", fireSide.all { pr -> AutoDesign.Style.entries.first { it.title == pr.title } in AutoDesign.Composition.SIDE.styles })
            assertEquals(4, fireSide.size)
        }
        // Sin sujeto: igual da 6.
        assertEquals(6, AutoDesign.propose(forest, width, height, null, 0, count = 6).size)
    }

    @Test
    fun everyProposalIsLitFromTheLightOfThePhoto() {
        for (round in 0..5) for (p in AutoDesign.propose(forest, width, height, mask, round, count = 4)) {
            val d = p.design
            assertTrue("${p.title}: luz desde un punto", d.lightX >= 0f && d.lightY >= 0f)
            assertTrue("${p.title}: reflejo y borde visibles", d.reflection >= 30 && d.bevel >= 22 && d.lightGlow >= 25)
            // La dirección apunta desde la hora hacia la luz.
            val expected = Math.toDegrees(kotlin.math.atan2(((d.lightY - d.centerY) * height / width.toFloat()).toDouble(), (d.lightX - d.centerX).toDouble()))
            val diff = abs(((d.lightAngle - expected) % 360 + 540) % 360 - 180)
            assertTrue("${p.title}: ángulo ${d.lightAngle} vs $expected", diff < 3)
        }
    }

    @Test
    fun designsBlendIntoThePhoto() {
        val all = (0 until 10).flatMap { AutoDesign.propose(forest, width, height, null, it, salt = 5) }.map { it.design }
        assertTrue(all.all { it.opacity in 66..88 && it.shadow <= 20 && it.glow == 0 })
        assertTrue("nunca cruzado", all.all { it.rotation == 0f })
        assertTrue("camaleón en la mayoría", all.count { it.chameleon > 0 } >= all.size / 2)
    }
}
