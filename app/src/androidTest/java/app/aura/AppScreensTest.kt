package app.aura

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.aura.core.settings.LocationMode
import app.aura.core.weather.Coordinates
import app.aura.core.weather.Place
import app.aura.ui.MainActivity
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Abre la app real y captura cada pantalla principal para revisión visual. */
@RunWith(AndroidJUnit4::class)
class AppScreensTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val out = File(instrumentation.targetContext.filesDir, "aura-shots").apply { mkdirs() }

    /** Sufijo de las capturas (la CI repite estas pruebas con botones de navegación y letra grande). */
    private val suffix = InstrumentationRegistry.getArguments().getString("shotSuffix").orEmpty()

    private fun shot(name: String) {
        device.waitForIdle()
        Thread.sleep(1200)
        device.takeScreenshot(File(out, "app_$name$suffix.png"))
    }

    /** Alto de la barra de navegación del sistema (gestos o tres botones) en píxeles. */
    private fun navigationBarHeight(scenario: ActivityScenario<MainActivity>): Int {
        var h = 0
        scenario.onActivity { a ->
            h = androidx.core.view.ViewCompat.getRootWindowInsets(a.window.decorView)
                ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        }
        return h
    }

    /** El botón tiene que verse entero, por encima de la barra de navegación, para poder tocarlo. */
    private fun assertReachable(text: String, navBar: Int) {
        val node = device.wait(Until.findObject(By.text(text)), 15_000)
        assertNotNull("No se encontró «$text»", node)
        val b = node.visibleBounds
        org.junit.Assert.assertTrue("«$text» queda debajo de la barra de navegación: $b (pantalla ${device.displayHeight}, barra $navBar)",
            b.bottom <= device.displayHeight - navBar && b.height() > 0 && b.left >= 0 && b.right <= device.displayWidth)
    }

    /** En emuladores recién arrancados puede aparecer «X no responde»: se descarta con «Esperar». */
    private fun dismissSystemDialogs() {
        device.findObject(By.text(java.util.regex.Pattern.compile("(?i)wait|esperar")))?.click()
    }

    /** Pestaña de abajo: toca y espera a que aparezca su pantalla; si no cambió, toca el ícono. */
    private fun tab(label: String, shows: String) {
        tap(label)
        if (device.wait(Until.hasObject(By.textContains(shows)), 5_000)) return
        val node = device.findObject(By.text(label)) ?: return
        val b = node.visibleBounds
        device.click(b.centerX(), b.top - b.height())  // el ícono, arriba del texto
        assertNotNull("La pestaña «$label» no abrió su pantalla", device.wait(Until.findObject(By.textContains(shows)), 10_000))
    }

    /** Baja por la pantalla hasta ver la obra (la fila «Nuevas» de arriba puede empujarla hacia abajo). */
    private fun findDesc(desc: String): androidx.test.uiautomator.UiObject2? {
        repeat(70) {
            // Por la imagen o por el título de abajo (la imagen puede no haber cargado todavía).
            (device.findObject(By.desc(desc)) ?: device.findObject(By.text(desc)))?.let { return it }
            device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 3, 25)
            device.waitForIdle()
        }
        return device.wait(Until.findObject(By.desc(desc)), 5_000)
    }

    private fun tap(text: String) {
        dismissSystemDialogs()
        val node = device.wait(Until.findObject(By.text(text)), 15_000)
        assertNotNull("No se encontró «$text»", node)
        node.click()
    }

    @org.junit.Before
    fun withRealPlace() = kotlinx.coroutines.runBlocking {
        val c = instrumentation.targetContext.aura
        val madrid = Place(
            "om:3117735", "Madrid", "Madrid", "España", Coordinates(40.4165, -3.7026), "Europe/Madrid",
        )
        c.settings.update { it.copy(locationMode = LocationMode.MANUAL, manualPlace = madrid, savedPlaces = listOf(madrid)) }
        c.weather.refresh(manual = true)
        Unit
    }

    @Test
    fun captureMainScreens() {
        ActivityScenario.launch(MainActivity::class.java).use {
            dismissSystemDialogs()
            assertNotNull("Aura debe abrir en Clima", device.wait(Until.findObject(By.desc("Actualizar")), 30_000))
            shot("forecast")
            device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 4, 30); shot("forecast_scrolled")
            tab("Widgets", "Aura Weather"); shot("widgets")
            tab("Studio", "Aura Studio"); shot("studio")
            tab("Signature", "Buscar por nombre"); shot("signature")
            tab("Ajustes", "Solo con Wi-Fi"); shot("settings")
            tab("Widgets", "Aura Weather")
            // Con letra grande el botón queda más abajo: se baja hasta encontrarlo.
            repeat(6) {
                if (device.hasObject(By.text("Personalizar"))) return@repeat
                device.swipe(device.displayWidth / 2, device.displayHeight * 2 / 3, device.displayWidth / 2, device.displayHeight / 3, 30)
                device.waitForIdle()
            }
            tap("Personalizar"); shot("customize")
            device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 3, 30)
            shot("customize_controls")
        }
    }

    /** Fotos propias en Signature: sin repetidos, agrupadas por contenido y con visor que pasa de una a otra. */
    @Test
    fun signatureImportsWithoutDuplicatesAndOpensViewer() = kotlinx.coroutines.runBlocking {
        val ctx = instrumentation.targetContext
        fun photo(name: String, sky: Int, ground: Int): android.net.Uri {
            val b = android.graphics.Bitmap.createBitmap(1080, 2340, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b)
            c.drawColor(sky)
            val p = android.graphics.Paint().apply { color = ground; isAntiAlias = true }
            val path = android.graphics.Path().apply { moveTo(0f, 2340f); lineTo(540f, 1000f); lineTo(1080f, 2340f); close() }
            c.drawPath(path, p)
            val f = File(ctx.cacheDir, name)
            f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
            return android.net.Uri.fromFile(f)
        }
        val repo = app.aura.signature.SignatureRepository(ctx)
        repo.deleteAllMine()  // la CI repite la prueba en el mismo emulador (tres botones, letra grande)
        val a = photo("a.jpg", 0xFF3A6EA5.toInt(), 0xFFF2F2F2.toInt())
        val b = photo("b.jpg", 0xFF2B1B3D.toInt(), 0xFFE07A2E.toInt())
        val first = repo.importImages(listOf(a, b))
        val again = repo.importImages(listOf(a))
        println("AURA_SIGNATURE_IMPORT $first $again")
        org.junit.Assert.assertEquals(2, first.added)
        org.junit.Assert.assertEquals(1, again.repeated)
        org.junit.Assert.assertEquals(0, again.added)
        org.junit.Assert.assertEquals("exporta las fotos propias a la galería", 2, repo.exportMine())
        val titles = repo.cached().flatMap { it.items }.map { it.work.title }
        org.junit.Assert.assertEquals(titles.size, titles.distinct().size)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            dismissSystemDialogs()
            val navBar = navigationBarHeight(scenario)
            tab("Signature", "Buscar por nombre")
            tap("Solo fondo")
            // Una foto propia (las publicadas pueden ser cientos y quedar lejos).
            val local = repo.cached().flatMap { it.items }.first { it.base == app.aura.core.signature.Signature.LOCAL_BASE }.work.title
            val photo = findDesc(local)
            assertNotNull("La foto importada no aparece en Solo fondo", photo)
            photo!!.click()
            assertNotNull("No se abrió el visor", device.wait(Until.findObject(By.text("Diseñar en Studio")), 15_000))
            shot("signature_viewer")
            // Los botones del visor se ven enteros y responden (en algunos teléfonos quedaban bajo la barra).
            assertReachable("Diseñar en Studio", navBar)
            assertReachable("Cerrar", 0)
            // Un toque en la foto oculta los botones; otro los vuelve a mostrar.
            device.click(device.displayWidth / 2, device.displayHeight / 3)
            org.junit.Assert.assertTrue("Los botones no se ocultaron", device.wait(Until.gone(By.text("Diseñar en Studio")), 5_000))
            shot("signature_viewer_clean")
            device.click(device.displayWidth / 2, device.displayHeight / 3)
            assertNotNull("Los botones no volvieron", device.wait(Until.findObject(By.text("Diseñar en Studio")), 5_000))
            tap("☆ Favorito")
            assertNotNull("Favorito no respondió", device.wait(Until.findObject(By.text("★ Favorito")), 5_000))
            tap("★ Favorito")
            // Usar la obra sola como fondo de bloqueo.
            tap("Aplicar solo foto")
            assertNotNull("Falta la opción con efecto de ambiente", device.wait(Until.findObject(By.text("Con efecto de ambiente")), 5_000))
            tap("Pantalla de bloqueo")
            assertNotNull("No avisó que puso el fondo", device.wait(Until.findObject(By.textContains("fondo de bloqueo")), 20_000))
            shot("signature_wallpaper")
            val counter = java.util.regex.Pattern.compile("\\d+ de \\d+.*")
            val before = device.findObject(By.text(counter))?.text
            device.swipe(device.displayWidth * 4 / 5, device.displayHeight / 2, device.displayWidth / 5, device.displayHeight / 2, 20)
            val moved = (0 until 20).any {
                Thread.sleep(500)
                device.findObject(By.text(counter))?.text.let { it != null && it != before }
            }
            org.junit.Assert.assertTrue("El visor no pasó a la siguiente", moved)
            shot("signature_viewer_next")
            device.pressBack()
            shot("signature_mine")
            // Selección múltiple: mantener apretada elige; «Borrar» pide confirmación y quita las dos.
            val mine = repo.cached().flatMap { it.items }.filter { it.base == app.aura.core.signature.Signature.LOCAL_BASE }.map { it.work.title }
            org.junit.Assert.assertEquals(2, mine.size)
            findDesc(mine[0])!!.longClick()
            assertNotNull("No entró en selección", device.wait(Until.findObject(By.text("1 elegida")), 5_000))
            // La barra de selección aparece abajo y puede tapar la obra: se sube a la mitad de la pantalla antes de tocarla.
            // Un toque mientras la lista todavía se desliza solo la frena: se espera y se reintenta.
            val added = (0 until 3).any {
                var second = findDesc(mine[1]) ?: error("No aparece la segunda")
                // El deslizamiento empieza por encima de la barra (si empieza sobre ella, la lista no se mueve).
                var tries = 0
                while (second.visibleBounds.top > device.displayHeight / 2 && tries++ < 4) {
                    device.swipe(device.displayWidth / 2, device.displayHeight / 2, device.displayWidth / 2, device.displayHeight / 4, 40)
                    Thread.sleep(800)
                    second = findDesc(mine[1]) ?: error("No aparece la segunda")
                }
                Thread.sleep(1500)
                second = findDesc(mine[1]) ?: error("No aparece la segunda")
                val b = second.visibleBounds
                device.click(b.centerX(), b.top + minOf(b.height() / 2, 60))
                device.wait(Until.hasObject(By.text("2 elegidas")), 3_000)
            }
            if (!added) shot("signature_select_fallo")
            org.junit.Assert.assertTrue("No sumó la segunda", added)
            shot("signature_select")
            tap("Borrar")
            assertNotNull("Falta la confirmación", device.wait(Until.findObject(By.text("¿Borrar 2 obras?")), 5_000))
            device.findObjects(By.text("Borrar")).last().click()
            device.waitForIdle()
            // El borrado termina en segundo plano: se espera un poco.
            val gone = (0 until 40).any {
                Thread.sleep(250)
                repo.cached().flatMap { it.items }.none { it.base == app.aura.core.signature.Signature.LOCAL_BASE }
            }
            org.junit.Assert.assertTrue("Quedaron fotos propias", gone)
            // Buscador (al final: el teclado queda abierto): con el nombre de una obra quedan solo las que coinciden.
            val searched = repo.cached().flatMap { it.items }.firstOrNull { it.work.includePhoto }?.work?.title // la pantalla está en «Solo fondo»
            if (searched != null) {
                // Después de borrar, la lista puede haber quedado abajo: se vuelve arriba hasta ver el buscador.
                repeat(40) {
                    if (device.findObject(By.clazz("android.widget.EditText")) != null) return@repeat
                    device.swipe(device.displayWidth / 2, device.displayHeight / 3, device.displayWidth / 2, device.displayHeight * 3 / 4, 15)
                    device.waitForIdle()
                }
                val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5_000)
                assertNotNull("No aparece el buscador", field)
                field.click()
                field.text = searched
                // Vale el título o la imagen (con el teclado abierto el título puede quedar tapado).
                val found = device.wait(Until.findObject(By.desc(searched)), 10_000)
                    ?: device.findObjects(By.text(searched)).firstOrNull { it.className != "android.widget.EditText" }
                if (found == null) shot("signature_search_fallo")
                assertNotNull("El buscador no encontró «$searched»", found)
                shot("signature_search")
            }
        }
        Unit
    }
}
