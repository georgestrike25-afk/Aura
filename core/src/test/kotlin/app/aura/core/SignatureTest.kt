package app.aura.core

import app.aura.core.signature.Signature
import app.aura.core.signature.SignatureSection
import app.aura.core.studio.ClockLayout
import app.aura.core.studio.AtmosphereEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class SignatureTest {
    @Test
    fun `published catalog parses with every work`() {
        val f = listOf(File("../signature/catalog.json"), File("signature/catalog.json"), File("/home/user/aura/signature/catalog.json")).firstOrNull { it.exists() }
        if (f == null) return // el catálogo vive fuera de core; en la CI se prueba desde la raíz
        val c = Signature.parse(f.readText())
        assertNotNull(c)
        assertEquals(2, c!!.version)
    }

    @Test
    fun `invalid or unsafe entries are rejected, never invented`() {
        assertNull(Signature.parse("no es json"))
        assertNull(Signature.parse("""{"collections":[]}"""))
        val unsafe = """{"collections":[{"id":"x","title":"X","items":[{"id":"a","title":"A","image":"../../etc/passwd.webp","thumb":"t/a.webp"}]}]}"""
        assertNull(Signature.parse(unsafe))
        val ok = """{"collections":[{"id":"x","title":"X","items":[{"id":"a","title":"A","image":"a.webp","thumb":"thumbs/a.webp"},{"id":"B!","title":"B","image":"b.webp","thumb":"thumbs/b.webp"}]}]}"""
        assertEquals(listOf("a"), Signature.parse(ok)!!.collections[0].items.map { it.id })
    }

    @Test
    fun `catalogs from several folders merge without duplicates`() {
        fun cat(vararg ids: String) = Signature.parse(
            """{"version":2,"collections":[{"id":"x","title":"X","items":[""" +
                ids.joinToString(",") { """{"id":"$it","title":"$it","image":"$it.webp","thumb":"t/$it.webp"}""" } + "]}]}",
        )!!
        val merged = Signature.merge(listOf(cat("a", "b") to "main/", cat("b", "c") to "rama/"))
        assertEquals(1, merged.size)
        assertEquals(listOf("a" to "main/", "b" to "main/", "c" to "rama/"), merged[0].items.map { it.work.id to it.base })
        assertNotNull(Signature.parse("""{"version":2,"collections":[]}"""))
    }

    @Test
    fun `each work appears in its published sections and legacy photos stay visible`() {
        val parsed = Signature.parse("""
            {"version":2,"collections":[{"id":"mar","title":"Mar","items":[
              {"id":"original","title":"Original","image":"a.webp","thumb":"a-thumb.webp"},
              {"id":"both","title":"Ambos","image":"b.webp","thumb":"b-thumb.webp",
                "studioDesign":{"clock":{"layout":"VERTICAL"},"frame":{"zoom":1.4},
                  "atmosphere":{"effect":"FOG"},"maskSettings":{"grow":5}}},
              {"id":"clock","title":"Reloj","image":"c.webp","thumb":"c-thumb.webp",
                "includePhoto":false,"recommendedDesign":{"showColon":false}},
              {"id":"hidden","title":"Oculto","image":"d.webp","thumb":"d-thumb.webp","includePhoto":false}
            ]}]}
        """.trimIndent())!!
        val works = parsed.collections.single().items
        assertEquals(listOf("original", "both"), works.filter(SignatureSection.PHOTO::includes).map { it.id })
        assertEquals(listOf("both", "clock"), works.filter(SignatureSection.CLOCK::includes).map { it.id })
        val preset = works[1].preset()!!
        assertEquals(ClockLayout.VERTICAL, preset.clock.layout)
        assertEquals(1.4f, preset.frame.zoom)
        assertEquals(AtmosphereEffect.FOG, preset.atmosphere.effect)
        assertEquals(5, preset.maskSettings.grow)
    }

    @Test
    fun sameNameCollectionsBecomeOne() {
        fun cat(id: String, title: String, vararg ids: String) = Signature.parse(
            """{"version":2,"collections":[{"id":"$id","title":"$title","items":[""" +
                ids.joinToString(",") { """{"id":"$it","title":"$it","image":"$it.webp","thumb":"t/$it.webp"}""" } + "]}]}",
        )!!
        val merged = Signature.merge(listOf(cat("retratos-del-mar", "Retratos del mar", "a") to "x/", cat("retratos-del-mar-2", "Retratos del Mar ", "b") to "x/"))
        assertEquals(1, merged.size)
        assertEquals(listOf("a", "b"), merged[0].items.map { it.work.id })
        assertEquals(Signature.titleKey("Retratos del mar"), Signature.titleKey("  Retratós del MAR."))
        val arboles = Signature.titleKey("Árboles de la vida")
        for (t in listOf("Árboles de la vida - Segunda edición", "Árboles de la vida - Tercera edición", "Árboles de la vida 2",
            "Árboles de la vida II", "Árboles de la vida · Parte 3", "Árboles de la vida vol. 4", "Árboles de la vida (nueva edición)")) {
            assertEquals(t, arboles, Signature.titleKey(t))
        }
        assertEquals("los hijos de la niebla", Signature.titleKey("Los hijos de la niebla"))
        val united = Signature.unite(merged + merged.map { it.copy(id = "mine-x", title = "retratos del mar") })
        assertEquals(1, united.size)
    }

    @Test
    fun newWorksComeFirst() {
        fun w(id: String, added: String?) = app.aura.core.signature.GalleryWork(
            app.aura.core.signature.SignatureWork(id, id, "photos/$id.webp", "photos/$id-t.webp", added = added), "b/")
        val cols = listOf(
            app.aura.core.signature.GalleryCollection("a", "Mar", "", listOf(w("viejo", "2026-10-01"), w("sinfecha", null), w("nuevo", "2026-11-28"))),
            app.aura.core.signature.GalleryCollection("b", "Bosque", "", listOf(w("hoy", "2026-11-29"))),
        )
        val united = Signature.unite(cols)
        assertEquals(listOf("nuevo", "viejo", "sinfecha"), united.first().items.map { it.work.id })
        val newest = Signature.newest(united, java.time.LocalDate.of(2026, 11, 29))!!
        assertEquals(listOf("hoy", "nuevo"), newest.items.map { it.work.id })
        assertNull(Signature.newest(united, java.time.LocalDate.of(2027, 3, 1)))
    }
}
