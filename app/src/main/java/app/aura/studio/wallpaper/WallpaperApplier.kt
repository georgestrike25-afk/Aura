package app.aura.studio.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import android.view.WindowManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Aplicación de fondos con las API oficiales de Android (WallpaperManager / selector de fondos animados). */
object WallpaperApplier {

    enum class Target { HOME, LOCK, BOTH }

    /** Resolución real de la pantalla (en el S24+: 1080×2340 por defecto, 1440×3120 en QHD+). */
    fun screenSize(context: Context): Size {
        val wm = context.getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            Size(minOf(b.width(), b.height()), maxOf(b.width(), b.height()))
        } else {
            val dm = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Size(minOf(dm.widthPixels, dm.heightPixels), maxOf(dm.widthPixels, dm.heightPixels))
        }
    }

    enum class Result { APPLIED, NEEDS_SYSTEM_SETTER, HOME_ALSO_CHANGED }

    /**
     * Pone la imagen de fondo. Samsung (One UI) ignora el pedido de «solo pantalla de bloqueo» y la pone en las dos:
     * ahí se devuelve [Result.NEEDS_SYSTEM_SETTER] y se usa el selector de fondos del propio teléfono.
     */
    suspend fun applyStatic(context: Context, bitmap: Bitmap, target: Target): Result = withContext(Dispatchers.IO) {
        val wm = WallpaperManager.getInstance(context)
        if (target == Target.LOCK && Build.MANUFACTURER.equals("samsung", ignoreCase = true)) return@withContext Result.NEEDS_SYSTEM_SETTER
        val flags = when (target) {
            Target.HOME -> WallpaperManager.FLAG_SYSTEM
            Target.LOCK -> WallpaperManager.FLAG_LOCK
            Target.BOTH -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
        }
        // (No se compara el id del fondo de Inicio: Android lo renueva al separar bloqueo e inicio aunque no cambie.)
        wm.setBitmap(bitmap, null, true, flags)
        Result.APPLIED
    }

    /**
     * «Usar como fondo» del propio teléfono (Samsung pregunta Inicio / Bloqueo / Ambas y respeta la elección).
     * La imagen queda en cache/wallpaper y se comparte con permiso temporal de lectura.
     */
    suspend fun systemSetterIntent(context: Context, bitmap: Bitmap): Intent = withContext(Dispatchers.IO) {
        val dir = java.io.File(context.cacheDir, "wallpaper").apply { mkdirs() }
        val file = java.io.File(dir, "fondo.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val attach = Intent(Intent.ACTION_ATTACH_DATA)
            .setDataAndType(uri, "image/jpeg")
            .putExtra("mimeType", "image/jpeg")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Directo a la app de fondos del teléfono (en Samsung, «Fondo de pantalla y estilo»), sin pasar por la lista
        // donde también aparecen WhatsApp, Contactos, etc.
        val wallpaperApp = context.packageManager.queryIntentActivities(attach, 0).firstOrNull { info ->
            val pkg = info.activityInfo.packageName.lowercase()
            val label = info.loadLabel(context.packageManager).toString().lowercase()
            "wallpaper" in pkg || "dressroom" in pkg || "fondo de pantalla" in label || "wallpaper" in label
        }
        if (wallpaperApp != null) {
            attach.setClassName(wallpaperApp.activityInfo.packageName, wallpaperApp.activityInfo.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent.createChooser(attach, "Usar como fondo de pantalla").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Abre el selector del sistema con el fondo animado de Aura preseleccionado. */
    fun liveWallpaperIntent(context: Context): Intent =
        Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(context, AuraWallpaperService::class.java))

    fun isLiveWallpaperActive(context: Context): Boolean =
        WallpaperManager.getInstance(context).wallpaperInfo?.packageName == context.packageName

    /** Guarda en Imágenes/Aura mediante MediaStore (sin permisos en Android 10+). */
    suspend fun saveToGallery(context: Context, bitmap: Bitmap, name: String): Boolean = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Aura")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
        val ok = resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        ok
    }
}
