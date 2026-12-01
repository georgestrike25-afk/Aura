# Aura Signature para PC (Windows)

Gestor de los fondos de la galería **Signature**: lo que guardes en la carpeta aparece solo en la app del
teléfono, para todos los usuarios.

## Primera vez (5 minutos)

1. Bajá `AuraSignature.exe` (de `dist/` en el repositorio o de la versión «aura-signature-pc») y abrilo.
   Windows puede avisar «Windows protegió su PC» porque el programa no está firmado: **Más información → Ejecutar de todas formas**.
2. Creá un **token de GitHub** (se hace una sola vez):
   - En el gestor tocá **Configuración → Crear token…** (abre GitHub).
   - *Token name*: `Aura Signature`. *Expiration*: la más larga que te deje (o «No expiration»).
   - *Repository access*: **Only select repositories** → `Aura`.
   - *Permissions → Repository permissions → Contents*: **Read and write**.
   - **Generate token**, copiá el código y pegalo en el gestor → **Guardar y conectar**.
   El token queda en el administrador de credenciales de Windows. Solo sirve para el repositorio Aura.
3. Marcá **Abrir con Windows** para que la carpeta se sincronice siempre (arranca minimizado).
   La primera vez deja un acceso directo «Aura Signature» en el escritorio (si lo borrás, se vuelve a crear
   desde Configuración).

## Uso diario

- La carpeta es `Documentos\Aura Signature\`. **Cada subcarpeta es una colección** (el nombre de la carpeta es
  el de la colección); el nombre del archivo es el título del fondo («Bailarina en ruinas.jpg»).
- Guardá ahí lo que bajes de ChatGPT u otra IA, o **arrastralo a la ventana** (va a la colección elegida),
  o usá **Agregar imágenes…**. En unos segundos se publica; en unos minutos aparece en los teléfonos.
- Formatos: JPG, PNG o WEBP. Ideal vertical, 1440×3120 o más (mínimo razonable 1080×2340). Se recortan al
  formato del teléfono con el centro de la imagen, así que el protagonista conviene centrado.
- Las **repetidas** no se publican (aunque tengan otro nombre o tamaño).
- En la ventana: **Renombrar**, **Mover a…** otra colección, **Borrar** (Ctrl + clic para elegir varias),
  y en las colecciones **Nueva**, **Editar** (nombre y descripción), **↑ ↓** (orden en la app) y **Borrar**.
  **Quitar de Signature** saca el fondo de la galería y mueve su imagen de tu carpeta a
  `Coleccion Aura - Descartadas` (misma subcarpeta), para revisarla. Si la devolvés a la carpeta, se vuelve a publicar.
  **⋯ › Pasar a Descartadas las quitadas…** busca en tu carpeta las imágenes que ya no están en Signature (por ejemplo, quitadas
  con una versión anterior) y, después de mostrarte la lista, las mueve a Descartadas.

## Galería

- **Ordenar** la lista: como en la app, menos fotos primero, más fotos primero o A–Z (solo en la PC).
- **Copiar para Codex** (o clic derecho sobre una colección) copia «Amplía la colección: …» listo para pegar en Codex.
- Usá **Todas las obras** o elegí una colección en la barra lateral. **Buscar por nombre** filtra colecciones y obras. Podés cambiar el tamaño de las miniaturas.
- Arrastrá archivos desde el Explorador a la cuadrícula o directamente sobre una colección. Para mover obras publicadas, seleccionalas y arrastralas a la colección de destino.
- Seleccioná con **Ctrl + clic** o por rango con **Shift + clic**; sin teclado, tildá **Elegir varias** y cada clic suma o quita. **Todas** (o **Ctrl + A**) elige las que se ven, **Ninguna** (o **Esc**) limpia. La barra inferior indica la selección y ofrece **Mover a…** y **Quitar de Signature**.
- **Actividad** despliega el registro. **Reintentar** vuelve a preparar los archivos que fallaron en el último lote.

## Bandeja y estadísticas

- Al **cerrar la ventana**, el gestor sigue sincronizando con un ícono junto al reloj de Windows (bandeja).
  Clic en el ícono: abrir; clic derecho: **Sincronizar ahora** o **Salir**. Avisa cuando publica fondos.
- **⋯ › Estadísticas**: total de obras, cuántas hay por colección y las últimas publicadas (con fecha, para lo
  que se publique desde esta versión).

## Visor

Doble clic en un fondo (o **Ver en grande**) abre el visor, con los atajos de Mirador: **← →** pasar,
**rueda** zoom, **arrastrar** para moverse, **0** ajustar, **1** al 100 %, **F11** o doble clic para alternar pantalla completa. **Esc** vuelve a la ventana y la rueda también funciona con los controles ocultos.
Para decidir rápido: **Supr** borrar de Signature (pasa a la siguiente), **F2** renombrar, **M** mover a otra colección.

## Cómo funciona

El gestor prepara cada imagen en la PC (1440×3120 WEBP, miniatura 360×780 y huella para no repetir) con
`tools/aura_signature_publish.py` y publica imágenes + `signature/catalog.json` en **un solo commit** en `main`
con la API de GitHub. Código: `tools/aura_signature_manager.py` (ventana) y `tools/aura_signature_sync.py`
(lógica, con pruebas en `tools/test_aura_signature_sync.py`). Se compila en `.github/workflows/signature-manager.yml`.

## Instalación y actualizaciones

- La primera vez que abrís el .exe (desde Descargas o donde sea) se instala solo en
  `%LOCALAPPDATA%\Programs\Aura Signature\`, se abre desde ahí y borra la copia descargada. El acceso directo
  del escritorio y el inicio con Windows apuntan a esa copia.
- Al abrir y cada 6 horas revisa si hay una versión nueva en GitHub («aura-signature-pc»). Si la hay, la baja y
  aparece **Actualizar y reiniciar**: reemplaza el .exe y vuelve a abrirse. Tus ajustes, el token y la carpeta no cambian.
