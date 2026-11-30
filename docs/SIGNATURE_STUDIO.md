# Aura Signature y Studio · contexto para Claude Code

## Diseño aprobado

El propietario aprobó una única aplicación de Windows, **Aura Signature**, con dos espacios en la
misma ventana. El gestor actual conserva sus colecciones, arrastrar y soltar, selección múltiple y
visor a pantalla completa con zoom. Desde la galería se abre **Editar en Studio** tanto para una obra
local como para una publicada. Studio incorpora todas las herramientas del editor Android.

- [Maqueta de Windows](diseno-signature-studio/windows.png)
- [Maqueta de Signature en Android](diseno-signature-studio/android.png)

En Windows, **Guardar proyecto** conserva un borrador editable. **Publicar en Signature** muestra una
vista previa y ofrece publicar el diseño con reloj, la foto base o ambos. Se conserva un solo archivo
de foto por obra. Si la obra está publicada, editarla actualiza su ficha y conserva el identificador.
El flujo de carpetas del gestor sigue sirviendo para publicar fotos sin reloj.

En Android, **Con reloj** abre por defecto y muestra los fondos que tienen un diseño de autor.
**Aplicar diseño** abre el selector de fondos de Android y conserva la hora dinámica. **Editar en
Studio** crea una copia local con esos ajustes y permite generar alternativas con AutoDesign.
**Solo fondo** muestra la foto original, ofrece **Diseñar en Studio** y permite aplicar la foto sola.
Las obras antiguas sin diseño y **Mis obras** siguen disponibles en Solo fondo. La foto puede aparecer
en ambas secciones si el editor elige las dos al publicar.

## Alcance del editor de Windows

| Herramienta | Comportamiento |
| --- | --- |
| AutoDesign y Aura Fusion | Propuestas distintas para una foto, armonía cromática y reloj solo por defecto. |
| Encuadre | Zoom, desplazamiento, centrado y restablecimiento. |
| Reloj y Dígitos | Formato, orientación, separador, fuente y color del reloj o por cifra, capas y posición por cifra. |
| Ajuste y Deformar | Escala por eje, separación, giro y perspectiva con cuatro esquinas. |
| Materiales | Los trece acabados del teléfono, incluidos todos los Aura Elements. Textura, luz, relieve, reflejo y mimetización. |
| Fecha y clima | Puro, Esencial, Ambiental, Completo y Original. Cinco conjuntos, elección automática y edición por campo. |
| Ambiente | Efectos, intensidad, luz según la hora y vínculo opcional con el clima del teléfono. |
| Capas | Detección local del sujeto, selección asistida por bordes, pincel, borrador, suavizado e inversión. |
| Exportar | Imagen final en PC. Aplicar el fondo dinámico con hora real en Android. |

El selector de color incluye cuentagotas sobre la foto, muestras y valor hexadecimal. Las fuentes
TTF/OTF se pueden importar para editar. Una fuente que viaje con una obra publicada necesita una
licencia que permita el uso comercial y la redistribución del archivo. El editor debe poder incluir
la licencia y atribución. Un proyecto local puede conservar una fuente que no se distribuya.

## Puntos de entrada del código

- Android: `SignatureScreen.kt`, `SignatureRepository.kt`, `AuraNavHost.kt`,
  `StudioViewModel.kt` y `ProjectRepository.kt` en `app/src/main/java/app/aura/`.
- Modelo: `core/src/main/kotlin/app/aura/core/signature/Signature.kt` y
  `core/src/main/kotlin/app/aura/core/studio/`. El catálogo actual acepta obras sin reloj y
  `recommendedDesign`. El compositor recibe aparte el encuadre, los parámetros de máscara y el ambiente.
- Windows: `tools/aura_signature_manager.py`, `tools/aura_signature_sync.py`,
  `tools/aura_signature_publish.py` y `.github/workflows/signature-manager.yml`. Reutilizar el gestor y su
  publicación atómica con reintento ante cambios concurrentes. La credencial se administra desde el
  gestor existente.
- La app lee `main/signature/catalog.json`. La publicación normal se prueba primero con un repositorio
  falso o una rama de prueba. Mantener `main` y la release estable fuera de este trabajo.

## Criterios para la revisión de Claude Code

1. Verificar que un catálogo existente se pueda seguir leyendo y que un fondo aparezca en la sección
   elegida sin duplicar archivos ni perder favoritos.
2. Publicar una obra de prueba y actualizar su diseño sin cambiar su identidad. Comparar el resultado
   del teléfono con la composición del editor de Windows, incluida la máscara y la tipografía.
3. En Android, aplicar el diseño de autor y abrir otra copia para AutoDesign. Confirmar que la obra
   publicada sigue intacta y que la hora cambia según el sistema.
4. Probar caché offline, errores de descarga y que la publicación no quede a medias ante un error.
5. Ejecutar pruebas Python, unitarias Android, lint e instrumentación. Verificar el .exe en Windows y
   el APK con la firma original en la CI. Documentar pruebas, enlaces y pendientes en `PROGRESS.md`.

Rama de trabajo: `aura-signature-studio`, desde la versión de fecha y clima validada en `3efd4d1`.
Estado inicial: maquetas aprobadas y alcance documentado. Los avances de implementación se anotan
en `PROGRESS.md`.
