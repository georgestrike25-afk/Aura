# Aura — memoria del proyecto

App Android de clima, hora y widgets transparentes + editor de fondos «Aura Studio 3D».
Kotlin, Jetpack Compose (Material 3), minSdk 26, target/compile 35. UI en español.
Optimizada para Samsung Galaxy S24+ (1080×2340). Sin servicios pagos, sin claves de API,
sin telemetría; las fotos se procesan solo en el teléfono.

## Módulos
- `core/` (JVM puro, probado con JUnit): clima (Open-Meteo, WMO, frescura, `ForecastSlots`),
  estilos de widget (`style/WidgetStyle`, perfiles), tiempo (`time/HourFormat.kt`: `ClockPatterns`,
  `DateStyle`), Studio (`studio/ClockDesign.kt`: diseño del reloj, `ClockLayout`, `History`, encuadre).
- `app/src/main/java/app/aura/`
  - `widget/`: widgets con RemoteViews (no Glance). `WidgetRenderer` aplica estilo; hora y fecha con
    `TextClock` (el sistema las actualiza, sin gasto de batería). Transparencia real.
  - `ui/`: pantallas Compose (Inicio, Widgets, Personalizar, Pronóstico, Ubicación, Ajustes);
    `ui/components/WidgetPreview.kt` replica en Compose el widget (mantener sincronizado con los layouts).
  - `studio/`: `render/ClockPainter` (reloj 3D en Canvas: sombra, extrusión, brillo, material,
    bisel, reflejo, camaleón, deformación, separación, vertical/horizontal), `StudioCompositor`,
    `mask/` (ML Kit Subject Segmentation + pincel manual), `data/ProjectRepository`,
    `wallpaper/` (`WallpaperApplier`, `AuraWallpaperService`: una actualización por minuto, prerender).
  - `work/`: WorkManager (refresco periódico del clima). `data/`: DataStore.
- `tools/aura_signature_manager.py`: gestor de Signature para PC (galería, publicar). Los diseños con reloj se hacen en la app y se publican con «Publicar diseño del celular (.aura)» (`tools/aura_phone_design.py`); no hay editor en la PC. Se instala como carpeta (arranque rápido) y se actualiza solo.
- `tools/aura_fonts.py`: GENERA las 6 fuentes propias `res/font/clock_aura_*.ttf` (números y letras; versalitas como minúsculas). No editar los .ttf: cambiar el script y regenerar.
- `tools/aura_widgets.py`: GENERA los layouts XML de widgets (240: tipo × tamaño × fuente × sombra).
  No editar los XML a mano: cambiar el script y regenerar. `tools/aura_icons.py`, `tools/aura_3d.py`: iconos.

## Compilación y entrega
- Se compila en GitHub Actions (`.github/workflows/android.yml`): pruebas unitarias, APK firmado,
  lint, y job de emulador (API 34) con pruebas instrumentadas que guardan capturas en `docs/capturas/`.
- La CI publica `dist/Aura.apk` (commit «APK de Aura (sha) [skip ci]») y la versión `aura-latest`.
- Firma: secretos del repositorio `AURA_KEYSTORE_BASE64` (keystore PKCS12, alias `aura`) y
  `AURA_KEYSTORE_PASSWORD`. Si faltan, la CI falla a propósito (no genera una clave nueva).
  Huella SHA-256 esperada del certificado: empieza con `1f6f0c68557969d4f`; verificarla antes de
  entregar (si no coincide, NO enviar el APK).
- En el contenedor local Gradle no tiene dependencias en caché: validar en la CI.
- Repositorio propio: `georgestrike25-afk/Aura`, rama principal `main` (antes vivía en una rama de `App-pc-finazas`).

## Preferencias del usuario
- Después de cada cambio en la app NO mandar el APK: avisar cuando está publicado (el usuario actualiza desde la app). Igual verificar la firma y mostrar capturas reales cuando ayuden.
- Respuestas en español rioplatense, breves.

## Estado (2026-11)
Hecho: widgets Clock/Weather/Duo/Forecast/Night en 3 tamaños, iconos 3D y escenas, 8 fuentes,
pronóstico de mañana, fecha en Weather y formato de fecha (palabras, dd/mm/aaaa, día + dd/mm/aaaa);
Aura Studio con 41 fuentes, dos puntos opcionales (también en widgets), estirar, deformar, separar (con «:» fijo al medio), orientación vertical,
camaleón, máscara de sujeto, proyectos, exportar, fondo estático y animado.
Pantalla Clima (pestaña «Clima», la abre el toque en cualquier widget): `ui/screens/ForecastScreen.kt`
con cielo animado `ui/components/WeatherSky.kt` (clima × amanecer/día/atardecer/noche, 30 fps máx.),
48 h con curva y lluvia %, aviso de lluvia (`core/weather/WeatherInsights`), 14 días, UV, sol.
Icono animado del widget: ProgressBar + AnimatedVectorDrawable (`tools/aura_anim.py` → `anim_wx_*`).
«Ahora» con observación real: METAR del aeropuerto más cercano (≤30 km, ≤2 h) de aviationweather.gov
(NOAA, gratis, sin clave) en `core/observation/Metar.kt`; manda sobre el modelo en `WeatherInsights.reconciled`.
Pincel del reloj (Reloj → «🖌 Pincel»): `ClockDesign.paint` (`PaintStroke` en el espacio del reloj: relativo al centro de la caja, en tamaños de letra; acompaña al reloj), luz/sombra/color/borrar; `ClockPainter.drawPaint` lo apoya con SRC_ATOP (solo sobre los números). Cuentagotas (color de la vista previa) y paleta completa (`ColorPickerDialog`; `PaletteSwatches` = colores rápidos + «+»).
Aviso de lluvia (Ajustes → «Avisos», `AppSettings.rainAlert`, apagado por defecto; pide POST_NOTIFICATIONS): `core/weather/RainAlert` decide (tanda con ≥ 50 %, o ≥ 0,5 mm si no hay probabilidad —MET Norway solo la da en el norte de Europa, no en Argentina—; unas 2 h antes, una vez por tanda); `work/RainAlertNotifier` lo corre después de cada actualización y programa `RainAlertWorker` 2 h antes de la lluvia (vuelve a pedir el pronóstico). Toque → pantalla Clima.
Probabilidad de lluvia: MET Norway solo la da en el norte de Europa; `core/weather/RainChance` (`WithRainChance`, en `AppContainer`) la completa con Open-Meteo (CC BY 4.0, gratis, no comercial; el usuario la usa solo para él) por hora y por día, sin tocar los mm. La franja por hora muestra % y, si llueve, los mm debajo (`RainChip mmBelow`). Si Open-Meteo falla, queda sin %.
El SMN no sirve: el servicio público da 503 y el nuevo exige clave (probado 15/11/2026).

## Pendiente / conocido
- Confirmar en un S24+ real la sincronización del fondo animado y que no haya parpadeo negro.
- La segmentación automática de ML Kit no está disponible en el emulador (se usa el modo manual).
- El emulador de la CI (swiftshader) a veces se cuelga y se cierra al abrir el cuadro «Paleta de colores»; la prueba del pincel no lo abre.
- Cambios en `tools/` (gestor de PC) NO llevan `[skip ci]`: si no, no se compila el .exe (pasó el 03/12/2026).
- Docs detallados en `docs/` (DISENO, WIDGETS, STUDIO, COMPILACION, PRUEBAS, PERMISOS_Y_LICENCIAS).
