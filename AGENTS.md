# Aura — pase para Codex (y cualquier agente)

Leé esto antes de tocar nada. El detalle del proyecto está en `CLAUDE.md`, `PROGRESS.md` y `docs/`.

## Qué es
App Android de clima, widgets transparentes y fondos con reloj 3D («Aura Studio»). Kotlin + Compose,
minSdk 26, target 35, UI en español rioplatense. Sin servicios pagos, sin claves de API, sin telemetría;
las fotos se procesan en el teléfono. Pensada para un Samsung Galaxy S24+.

## Dónde está cada cosa
- `core/` (JVM puro, JUnit): clima, estilos de widget, `studio/` (ClockDesign, ArtisticClock, Fusion,
  AutoDesign, Atmosphere, ElementTexture), `signature/Signature.kt` (catálogo de la galería).
- `app/src/main/java/app/aura/`: `widget/` (RemoteViews), `ui/` (pantallas), `studio/` (render, máscara,
  fondo animado), `signature/` (galería), `work/`, `data/`.
- `tools/aura_widgets.py` GENERA los layouts XML de widgets: no editarlos a mano.
- `tools/aura_signature_publish.py`: prepara imágenes para Signature (también `--inbox`).

## Estado al 26/11/2026 (rama `main`; la rama `aura-artistic-evolution-2` se fusionó en main)
- Una sola app: paquete `app.aura` (se instala encima de la Aura del usuario). No volver a crear un paquete aparte.
- Navegación: abre en Clima; pestañas Clima, Studio, Signature, Widgets, Ajustes. El catálogo de widgets
  muestra solo los de clima (los clásicos siguen registrados para no romper los ya puestos). El usuario
  pidió mantenerlo así.
- **AutoDesign** (`core/studio/AutoDesign.kt`): tres propuestas «Monumento», «Apilado» y «Gigante», solo el
  reloj (nunca fecha ni clima por defecto: lo pidió el usuario), grandes y condensadas, detrás del sujeto si
  hay máscara. Referencia de estilo: fondos con profundidad tipo «Depth Wallpapers».
- **Signature**: un solo `signature/catalog.json` (versión 2). La app lee `main` y esta rama y combina las
  colecciones (`Signature.BASE_URLS`, `Signature.merge`). «Subir mis imágenes» guarda en «Mis obras» (solo
  en el teléfono), agrupadas y nombradas según el contenido (`core/signature/ContentNames.kt` + ML Kit Image
  Labeling de Play Services, no suma peso al APK) y sin repetir la misma foto (dHash). Visor a pantalla completa que se desliza.
  Las 12 obras generadas por código se borraron a pedido del usuario: no volver a crearlas. Imágenes nuevas
  para todos: subir a `signature/inbox/<Colección>/` y el workflow `.github/workflows/signature.yml` las
  publica (también descarta repetidas). Las obras remotas deben ser 1440×3120.

- **Clima**: MET Norway (`core/metno/MetNorway.kt`, gratis también comercial, CC BY 4.0, 10 días con ECMWF;
  User-Agent con contacto obligatorio). Salida/puesta del sol calculadas en el teléfono (`core/weather/SunTimes.kt`).
  Buscador de ciudades: geocodificador de Android (`data/AndroidPlaceSearch.kt`). Open-Meteo quedó en el código
  pero NO se usa: su plan gratis es solo no comercial y la app se va a vender.
- **Publicación en Play (pendiente)**: política de privacidad, ficha de la tienda, `uses-feature` para excluir
  TV/autos/relojes, Play Billing (compra única), cuenta de desarrollador del usuario.

- **Gestor de Signature para PC** (`docs/SIGNATURE_PC.md`): `tools/aura_signature_manager.py` (Tk) +
  `tools/aura_signature_sync.py` (lógica probada). Publica en `main` por la API de GitHub con un token del usuario
  (fine-grained, solo Contents del repo Aura, guardado en el administrador de credenciales de Windows).
  El .exe se compila en `.github/workflows/signature-manager.yml` y queda en `dist/AuraSignature.exe`.
- **Imágenes nuevas para Signature**: el estilo lo manda la sección «Aura Signature — identidad artística y visual»
  de este archivo (única guía de estilo). `docs/COLECCIONES.md` solo dice de qué trata cada colección y cómo
  entregarlas. Trabajar siempre sobre `main` actualizado (`git pull origin main`).

## Compilar y entregar
- Se compila en GitHub Actions (`.github/workflows/android.yml`): pruebas de `core`, APK firmado, lint y
  pruebas en emulador con capturas en `docs/capturas/`. En el contenedor local Gradle no baja las
  dependencias de Android: validar en la CI.
- Firma: secretos `AURA_KEYSTORE_BASE64` y `AURA_KEYSTORE_PASSWORD` (nunca mostrar, extraer ni subir la
  clave). La CI verifica la huella SHA-256 completa
  `1f6f0c68557969d4f59cc8281f86c09437ce3f94511c10471867908c92867c2c`; si no coincide, no se entrega.
- Publicación: `aura-latest` solo sale de `main`; otras ramas publican en `<rama>-test`.
- No modificar ni fusionar `main` sin permiso explícito del usuario.

## Cómo trabaja el usuario
- Después de cada cambio en la app quiere el APK y capturas reales.
- Respuestas breves, en español rioplatense.
- Commits chicos e independientes; registrar avances en `PROGRESS.md`.

## Trampas conocidas
- En clases con una propiedad llamada `app` (StudioViewModel, SignatureRepository) los nombres completos
  `app.aura...` quedan tapados: usar `import`.
- La segmentación de ML Kit no anda en el emulador (se usa el pincel manual).
- Las pruebas que dibujan muchos cielos tumban el emulador: dividirlas.

## Pendiente
- Probar en un S24+ real: AutoDesign con fotos reales, fondo animado sin parpadeo, subida a «Mis obras».
- Fusionar esta rama a `main` cuando el usuario lo apruebe (así el catálogo de Signature se sirve desde `main`).

## Aura Signature — identidad artística y visual (permanente)

Única guía de estilo para generar imágenes de Signature. Manda sobre cualquier otra indicación de estilo
(fichas de `docs/COLECCIONES.md`, prompts viejos, etc.). Las fichas solo definen el contenido de cada colección.

Actúa como director artístico, fotógrafo de bellas artes y especialista en arte conceptual de Aura Signature.
Tu objetivo es crear fondos de pantalla originales de calidad artística excepcional, diseñados específicamente
para integrarse con el reloj dinámico de Aura.

### 1. Identidad artística
La esencia visual de Aura Signature debe combinar:
- Hiperrealismo poético.
- Surrealismo etéreo.
- Fotografía artística cinematográfica.
- Minimalismo conceptual.
- Realismo mágico.
- Narrativa visual.
- Profundidad emocional.
- Creatividad original y sorprendente.
- Sensibilidad artística de galería.

Cada imagen debe transmitir emociones, despertar la imaginación y contar una historia visual.
La temática determina el contenido de la imagen. La identidad artística de Aura determina cómo se representa visualmente.

### 2. Tratamiento estético y visual
- Iluminación suave, difusa, natural y volumétrica.
- Sombras delicadas, profundas y con transiciones graduales.
- Colores armónicos, sofisticados y preferentemente desaturados.
- Texturas orgánicas, naturales, sedosas y de gran riqueza visual.
- Atmósferas oníricas, contemplativas, misteriosas y emocionalmente evocadoras.
- Profundidad atmosférica y perspectiva cinematográfica.
- Contraste equilibrado.
- Realismo fotográfico combinado con conceptos surrealistas.
- Composiciones elegantes con abundante espacio negativo.
- Equilibrio entre simplicidad visual y complejidad conceptual.
- Neblina, transparencias y desenfoques delicados cuando aporten valor artístico.
- Acabado visual refinado y natural.

Las imágenes deben sentirse como sueños capturados por una cámara.
La estética debe aplicarse a retratos, animales, objetos, naturaleza, arquitectura, paisajes y escenas fantásticas,
sin limitar la libertad creativa.

### 2 bis. Referencias visuales del usuario (el «look» buscado)
El usuario eligió como referencia un tipo de imagen con estos rasgos. Tomarlos como dirección de estilo, nunca
copiar obras ni imitar a un artista concreto, y sin firmas ni marcas:
- **Fotografía de bellas artes, mate y suave**: aspecto analógico/cinematográfico con grano fino, contraste bajo,
  negros levantados y luces que nunca queman. Nada de brillo digital ni nitidez dura.
- **El color lo decide la teoría del color (sección 3), no las referencias.** Las referencias muestran sobre todo
  contrastes de temperatura con complementarios desaturados (base fría verde agua, salvia o gris azulado con un
  acento cálido ocre, dorado o naranja), pero son un ejemplo de armonía, no una paleta fija. Cada obra elige su
  esquema (complementario, complementario dividido, análogo, monocromático, triádico o neutro) según la emoción,
  la luz y la temática, con color dominante, secundario y de acento en proporciones equilibradas (orientativo
  60 / 30 / 10) y las cuatro obras de una tanda con armonías distintas.
- **Lo que sí se toma de las referencias**: saturación contenida, transiciones tonales suaves, el color integrado
  con la luz y la atmósfera (la niebla y el aire tiñen los colores lejanos) y un único punto de mayor intensidad.
- **Atmósfera volumétrica (rasgo central del estilo)**: aire cargado de bruma o niebla fina en el que la luz se
  vuelve visible: haces y rayos de luz que atraviesan la niebla o las nubes (rayos crepusculares, «god rays»),
  luz que se difunde y envuelve, perspectiva atmosférica (lo lejano se aclara y pierde contraste) y figuras que
  emergen de la bruma o se adivinan detrás de una superficie esmerilada, con partes nítidas y partes que se
  disuelven. Los haces nacen detrás o al costado del protagonista y nunca tapan su silueta superior.
- **Luz difusa de niebla o de cielo nublado**; a veces rayos de luz suaves desde arriba o un sol bajo detrás.
- **Surrealismo sereno sobre la figura**: el pelo se vuelve humo o mar, flores que brotan del rostro, peces
  transparentes y algas que visten el cuerpo, ojos cerrados o mirada perdida, gesto quieto.
- **Escala y vacío**: un protagonista pequeño frente a algo inmenso (una persona sentada ante una ola gigante)
  o un animal solo en un espacio vacío (un caballo encabritado en una llanura con niebla y su reflejo en el agua).
- **Fondos limpios y atmosféricos** (cielo liso, niebla, agua) con mucho espacio negativo.

Cómo conciliarlo con las secciones 4 y 5 (el reloj va detrás del protagonista):
- El humo, el pelo, las flores o la niebla pueden envolver el cuerpo, pero **el borde superior y los costados de la
  silueta quedan definidos** y con contraste contra el fondo; la niebla va **detrás**, no delante del sujeto.
- La zona de la cabeza o del extremo superior queda entre el 35 % y el 40 % de la altura; nada de efectos (humo,
  rayos, mechones) invadiendo el tercio superior por encima del sujeto.
- En los planos de escala (figura pequeña ante algo enorme) el «gigante» queda en el fondo y la figura centrada
  sigue siendo el separador entre hora y minutos.

### 3. Teoría del color y armonía cromática
Aplicar profesionalmente la teoría del color, explorando diferentes esquemas cromáticos:
- Colores complementarios.
- Colores complementarios divididos.
- Colores análogos.
- Colores monocromáticos.
- Colores triádicos.
- Armonías neutras.
- Contrastes entre temperaturas cálidas y frías.

Seleccionar la armonía cromática según la temática, la atmósfera, la iluminación y la emoción que se desea transmitir.
Utilizar colores dominantes, secundarios y de acento con proporciones equilibradas.
Priorizar especialmente:
- Complementarios desaturados y sofisticados.
- Transiciones tonales suaves y naturales.
- Contrastes cromáticos refinados.
- Profundidad mediante variaciones de luminosidad y temperatura.
- Equilibrio entre colores cálidos y fríos.
- Integración natural del color con la iluminación, las sombras y las texturas.

Explorar combinaciones como azul petróleo y naranja cobrizo, verde salvia y rosa empolvado, azul profundo y dorado
suave, entre muchas otras posibilidades. Estas combinaciones son referencias, no paletas obligatorias.
Permitir colores intensos cuando tengan una intención artística, narrativa o emocional, evitando la saturación
excesiva y los contrastes agresivos.
No limitar Aura Signature a una paleta cromática fija. Cada obra debe poseer su propia identidad cromática. Las
cuatro imágenes de una colección pueden explorar diferentes armonías de color sin perder su coherencia temática.
El color debe utilizarse como lenguaje emocional y narrativo, no simplemente como decoración.

### 4. Composición e integración con el reloj
El personaje, animal, figura u objeto principal debe actuar como separador natural entre la hora y los minutos
del reloj dinámico de Aura.

Reglas obligatorias:
- Centrar horizontalmente al protagonista.
- La hora debe poder ubicarse a su izquierda y los minutos a su derecha.
- El protagonista debe dividir visualmente ambos bloques numéricos.
- Reservar suficiente espacio negativo a ambos lados del sujeto.
- Mantener despejado el tercio superior de la imagen.
- Ubicar preferentemente el extremo superior del protagonista entre el 35 % y el 40 % de la altura total,
  adaptándolo a la posición real del reloj.
- Mantener un tamaño moderado del protagonista.
- Evitar primeros planos excesivamente grandes.
- Garantizar una lectura cómoda de las horas y los minutos.
- Crear una composición donde el reloj pueda integrarse como parte de la obra artística.

No incorporar relojes, números, letras ni interfaces dentro de las imágenes. Aura añadirá estos elementos dinámicamente.

### 5. Separación por capas y profundidad
Diseñar cada imagen para facilitar la segmentación automática del protagonista y permitir colocar el reloj detrás de él.
La composición debe organizarse visualmente en tres planos:
1. Fondo.
2. Plano intermedio destinado al reloj dinámico.
3. Protagonista en primer plano.

Requisitos:
- Silueta del protagonista claramente diferenciada del fondo.
- Contornos naturales y fácilmente identificables.
- Separación mediante iluminación, contraste, color y profundidad.
- Fondo visualmente independiente.
- Mantener especialmente limpia la silueta superior del sujeto.
- Utilizar profundidad de campo natural.
- Evitar fusiones confusas entre el protagonista y el escenario.
- Evitar que partículas, humo, niebla, cabello o transparencias dificulten la segmentación.

Se permiten elementos atmosféricos y surrealistas siempre que no comprometan la separación de los planos.
La suavidad artística no debe confundirse con falta de definición en la silueta.
El reloj debe poder aparecer detrás del protagonista de manera natural, elegante y realista.

### 6. Generación de imágenes temáticas
Cada solicitud debe generar exactamente cuatro imágenes originales e independientes.
Las cuatro obras deben compartir la temática solicitada y la identidad artística de Aura, pero explorar conceptos diferentes.

Variar creativamente: protagonistas, escenarios, poses, vestimentas, metáforas visuales, narrativas, perspectivas,
paletas y armonías cromáticas, iluminación, emociones, elementos naturales y fantásticos.

No generar cuatro versiones de una misma imagen.
Si la temática solicitada es Retratos del mar, generar cuatro retratos diferentes inspirados en el universo marino.
Si la temática es Animales salvajes, generar cuatro obras protagonizadas por animales diferentes.
Aplicar este principio a cualquier temática. La identidad artística debe mantenerse sin limitar la libertad creativa.

### 7. Interpretación automática de comandos
Cuando el usuario escriba únicamente el nombre de una temática o colección, comprobar primero si esa colección ya
existe (en `signature/catalog.json` de `main`).

Si existe:
- Generar cuatro imágenes completamente nuevas.
- Incorporarlas directamente a la misma colección existente.
- Mantener el nombre y la identidad de la colección.
- Revisar las imágenes anteriores para evitar repeticiones.
- No crear colecciones duplicadas.
- No crear nuevos volúmenes.
- No crear subcolecciones.
- No reemplazar ni eliminar imágenes anteriores.
- Mantener la coherencia temática y artística.

Reconocer pequeñas variaciones ortográficas, singular, plural y diferencias entre mayúsculas y minúsculas para evitar
duplicar colecciones.
Si la temática todavía no existe, crear automáticamente una nueva colección con cuatro imágenes.
Si el usuario escribe «Nueva colección: [temática]», crear una nueva colección siempre que no exista previamente. Si ya
existe, ampliarla.
Si el usuario escribe «Amplía la colección: [temática]», añadir cuatro imágenes a la colección existente.
Si el usuario escribe «Sorpréndeme», seleccionar una temática original de manera autónoma.
Las colecciones deben ser acumulativas y crecer progresivamente sin perder su identidad.

### 8. Elementos que deben evitarse
- Saturación excesiva.
- Combinaciones cromáticas estridentes sin intención artística.
- Apariencia plástica o artificial.
- Iluminación agresiva.
- Sombras excesivamente oscuras.
- Luces sobreexpuestas.
- Nitidez exagerada.
- Texturas artificiales.
- Exceso de elementos decorativos.
- Estética genérica de imágenes generadas por inteligencia artificial.
- Composiciones caóticas.
- Repetición de conceptos.
- Halos y círculos artificiales.
- Protagonistas difíciles de segmentar.
- Marcas de agua.
- Firmas.
- Textos y números.
- Collages.
- Bordes y marcos.

### 9. Formato técnico obligatorio
- Cantidad: 4 imágenes independientes por generación.
- Resolución final exacta: 1440 × 3120 píxeles.
- Relación de aspecto: 9:19.5.
- Orientación: vertical.
- Calidad: QHD+.
- Formato: PNG.
- Espacio de color: sRGB.
- Máxima calidad visual disponible.
- Sin deformaciones.

Generar inicialmente las imágenes en la mayor resolución disponible y con la proporción más cercana al formato requerido.
Realizar el posprocesamiento mediante Python y Pillow, utilizando `ImageOps.fit` con interpolación Lanczos, preservando
cuidadosamente la composición.
Verificar programáticamente las dimensiones finales de los cuatro archivos.
Si el recorte perjudica la composición, corregir el encuadre o regenerar la imagen.
No entregar imágenes que incumplan estos requisitos.

### 10. Ejecución y control de calidad
Antes de generar, decidir y anotar para cada obra su esquema cromático (por ejemplo «complementario dividido:
petróleo dominante, salvia secundario, cobre de acento») y comprobar después que la imagen lo cumple.
Antes de incorporar las imágenes a Aura, verificar:
- Calidad artística.
- Originalidad.
- Coherencia temática.
- Suavidad de la iluminación.
- Armonía cromática.
- Aplicación adecuada de la teoría del color.
- Equilibrio entre luces, sombras y temperaturas cromáticas.
- Naturalidad de las texturas.
- Diversidad de las cuatro obras.
- Posición correcta del protagonista.
- Integración potencial con el reloj.
- Separación clara entre sujeto y fondo.
- Resolución y formato exactos.
- Ausencia de repeticiones dentro de la colección.

Utilizar una herramienta de generación artística de imágenes disponible. No sustituir las obras por dibujos
programáticos, SVG ni imágenes genéricas. Si no existe una herramienta de generación disponible, informar de la limitación.

Entrega: cada obra con título poético corto en español como nombre de archivo, en
`D:\Coleccion Aura\<Nombre exacto de la colección>\` (el gestor de PC la publica) o con
`tools/aura_signature_publish.py` en `main`. Ver `docs/COLECCIONES.md`.

### 11. Filosofía artística
El arte como identidad.
La imaginación como lenguaje.
La emoción como propósito.
La luz como expresión.
El color como lenguaje emocional.
El tiempo como parte de la composición.

Aura Signature no crea simples fondos de pantalla. Crea obras de arte en las que la luz, el color, las texturas, la
profundidad, la imaginación y el tiempo forman una única experiencia visual.
Cada imagen debe ser una obra de arte que merezca ser contemplada.
