package app.aura

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.aura.core.weather.RainWindow
import app.aura.work.RainAlertNotifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class RainAlertTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val out = File(context.filesDir, "aura-shots").apply { mkdirs() }

    // 17:00 a 19:00 en Madrid (16:00 UTC del 19/12/2026).
    private val window = RainWindow(start = 1_797_696_000L, end = 1_797_696_000L + 7200, peakProbability = 80, totalMm = 3.2)

    @Test
    fun textsSayWhenHowMuchAndUntilWhen() {
        val (title, text) = RainAlertNotifier.texts(window, "Madrid", ZoneId.of("Europe/Madrid"), is24 = true)
        assertEquals("Lluvia a las 17:00 en Madrid", title)
        assertEquals("80 % · unos 3 mm, hasta las 19:00", text)
        val (_, light) = RainAlertNotifier.texts(window.copy(totalMm = 0.3), "Madrid", ZoneId.of("Europe/Madrid"), is24 = true)
        assertEquals("80 % · poca lluvia, hasta las 19:00", light)
        val (_, noChance) = RainAlertNotifier.texts(window.copy(peakProbability = 0, totalMm = 1.0), "Córdoba", ZoneId.of("Europe/Madrid"), is24 = true)
        assertEquals("unos 1 mm, hasta las 19:00", noChance)
    }

    @Test
    fun theNotificationShowsUp() {
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        }
        val device = UiDevice.getInstance(instrumentation)
        assertTrue("no se pudo mostrar", RainAlertNotifier.notify(context, window, "Madrid", ZoneId.of("Europe/Madrid"), true))
        device.openNotification()
        assertNotNull("no aparece el aviso", device.wait(Until.findObject(By.textContains("Lluvia a las 17:00")), 10_000))
        Thread.sleep(800)
        device.takeScreenshot(File(out, "aviso_lluvia.png"))
        device.pressBack()
        androidx.core.app.NotificationManagerCompat.from(context).cancelAll()
    }
}
