# Colecciones de Aura Signature · temáticas

**Estilo, composición, color, formato y control de calidad: los manda la «Identidad artística y visual de Aura
Signature» de `AGENTS.md`.** Esa es la única guía de estilo y está por encima de todo lo que diga este archivo.
Acá solo está **de qué trata** cada colección (el contenido). Si algo de acá choca con `AGENTS.md`, gana `AGENTS.md`.

> La temática determina el contenido de la imagen. La identidad artística de Aura determina cómo se representa.

## Antes de generar

1. `git pull origin main` y leer `signature/catalog.json`: ahí están las colecciones publicadas y los títulos
   de cada obra (para no repetir ideas).
2. Comparar el nombre pedido con las colecciones existentes sin distinguir mayúsculas, tildes, singular/plural
   ni ediciones («X 2», «X vol. 3», «X - Segunda edición» = X). Si existe, sumar a esa con su nombre exacto.
3. Generar 4 imágenes, posprocesarlas a 1440 × 3120 PNG sRGB (ver `AGENTS.md`) y verificar las dimensiones.
4. Entregarlas así:
   - En la PC del usuario: `D:\Coleccion Aura\<Nombre exacto de la colección>\<Título>.png` (el gestor las
     publica solo).
   - Desde el repositorio: `python3 tools/aura_signature_publish.py "<Colección>" <archivos>` en `main`.
5. Título de cada obra: poético, corto, en español, sin números («La bota que levanta el suelo»). Es el nombre
   del archivo.

## Fichas (contenido de cada colección)

Las paletas que aparecen son referencias, no obligatorias: cada obra elige su armonía según `AGENTS.md`.

- **Horas detenidas** — Objetos ligados al tiempo (relojes de bolsillo, de arena, de péndulo, calendarios,
  velas) con un detalle imposible: echan raíces, guardan un mar, se deshacen en pájaros, flotan.
- **La ciudad en pausa** — Rincones urbanos quietos y vacíos, a la hora en que la ciudad respira: una farola,
  una escalera, un tranvía, un balcón; un solo protagonista y mucho aire.
- **Árboles de la vida** — Un árbol solo, antiguo y expresivo, como personaje: raíces a la vista que abrazan
  piedras, agua o luz.
- **Anatomía secreta** — Lo orgánico convertido en joya o escultura: flores, piedras, mantos o capullos que
  guardan una luz o una gota en su interior.
- **Retratos de animales** — Un animal real, retrato digno y sereno, en su paisaje.
- **Paisajes naturales** — Una sola forma natural poderosa (aguja de roca, duna, volcán, glaciar, arco,
  árbol solitario) aislada en el paisaje.
- **Exploradores del cosmos** — Un astronauta o una figura con casco, sola, en paisajes terrestres que parecen
  de otro planeta o con un objeto cotidiano poético (flores, mapa, farol).
- **Animales del bosque** — Fauna del bosque templado (ciervo, zorro, lince, tejón, ardilla, lechuza, erizo)
  en su hábitat.
- **El jardín de los recuerdos** — Objetos de la infancia y de la abuela (dedal, guante, regadera, carretel,
  llave, banquito) en un jardín, con nostalgia.
- **Entre tinta y oro** — Elegancia oriental: grullas, garzas, plumas, vasijas, plumines y pinceles con
  brillo dorado; composición mínima.
- **Los hijos de la niebla** — Personajes humildes y animales en paisajes de bruma (puertos, valles,
  estuarios); la niebla queda en el fondo, nunca sobre la silueta.
- **Arquitectura del alma** — Umbrales, puertas, escaleras, arcos y torres como metáforas (una puerta sola en
  el agua, una escalera que sube al cielo).
- **Poesía de fuego** — El fuego como algo delicado: una brasa, una vela, un fósforo, una llama que borda o
  vuela, en escenarios fríos.
- **Metamorfosis** — Algo que se está transformando en otra cosa (manos que son nido, pluma que se vuelve hoja,
  piedra que nada).
- **Silencio lunar** — Objetos o figuras solitarias en paisajes lunares o nocturnos de calma absoluta.
- **Guardianes del tiempo** — Figuras serenas, encapuchadas o ancianas, que cuidan algo (una semilla, una
  gota, un telar, una vela).
- **Anatomía del viento** — El viento hecho forma: telas, arena, pétalos o luz que se elevan.
- **Almas de cristal** — Objetos o animales de vidrio y cristal con luz interior (botella, violín, mano,
  zorro, máscara, flor).
- **Mundos imposibles** — Escenas que rompen la física (nieve hacia arriba, río vertical, paraguas bajo una
  lluvia de luz), con un solo elemento absurdo.
- **Emociones humanas** — Una persona que encarna una emoción (asombro, alivio, ternura, nostalgia); el título
  nombra la emoción.
- **Civilizaciones antiguas** — Objetos y oficios de culturas antiguas (casco, estela, mosaico, barca,
  alfarera, tejedora) con agua y ruinas.
- **Arte abstracto** — Una forma escultórica o abstracta (pliegue, velo, vidrio, metal, piedra) que se eleva en
  el centro sobre un fondo limpio.
- **Mundos submarinos** — Vida y objetos bajo el agua (nautilo, koi, mantarraya, medusa, tortuga, buzo).
- **Espíritus del bosque** — Seres mágicos hechos de corteza, hojas, hongos o escarcha; misteriosos, no
  terroríficos.
- **Realismo mágico** — Escenas cotidianas de pueblo con un detalle mágico (cartero de peces, campana de
  garzas, escoba de luciérnagas), con aire latinoamericano.
- **Sueños y memorias** — Objetos de la infancia en escenas oníricas (tren de juguete, cometa, llave, anteojos,
  tocadiscos, barquito de papel).
- **Naturaleza y humanidad** — Una persona pequeña en relación con la naturaleza (siembra nubes, toca el chelo
  en un lago, mira el mar de nubes).
- **La gravedad de las cosas** — Un objeto cotidiano que desafía la gravedad (taza que flota, silla en el techo,
  bota que levanta el suelo, paraguas de piedra).
- **Animales mitológicos** — Criaturas de leyenda (dragón, grifo, fénix, unicornio, hipocampo, esfinge, ciervo
  de flores) serenas, en paisajes épicos.
- **Retratos surrealistas** — Rostros y bustos con un elemento poético (flores, grietas doradas, pájaros,
  mármol); la cabeza deja libre la zona de los números de la composición elegida.
- **Retratos botánicos** — Una sola planta retratada como persona (cardo, granado, helecho, cala, agave,
  dedalera, árbol pequeño en una isla).
- **Lo que el tiempo guarda** — Objetos viejos con memoria (peine, remo, baranda, casa con patas, ciervo de
  papel), aislados como en un museo.
- **Retratos del mar** — Criaturas, personajes y objetos del mar (ballena, faro, medusa, bote, cormorán,
  caballito de mar, cangrejo ermitaño).

Una colección nueva (que no esté en `signature/catalog.json`) se crea con su nombre y se suma una ficha acá.
