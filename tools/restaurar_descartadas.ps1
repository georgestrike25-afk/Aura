# Aura Signature: devuelve a D:\Coleccion Aura las imágenes apartadas en «D:\Coleccion Aura - Descartadas»,
# cada una a la carpeta (colección) de la que salió. No borra nada.
$raiz = 'D:\Coleccion Aura'
$origen = 'D:\Coleccion Aura - Descartadas'
if (-not (Test-Path -LiteralPath $origen)) { Write-Host "No existe $origen"; Read-Host 'Enter para salir'; exit }
$archivos = Get-ChildItem -LiteralPath $origen -Recurse -File
if (-not $archivos) { Write-Host 'No hay imágenes para devolver.'; Read-Host 'Enter para salir'; exit }
$archivos | ForEach-Object { Write-Host ($_.FullName.Substring($origen.Length + 1)) }
Write-Host ''
if ((Read-Host ("Se van a devolver {0} imágenes a {1}. Escribí S y Enter para seguir" -f $archivos.Count, $raiz)) -notin 's','S') { Write-Host 'Cancelado.'; exit }
$n = 0
foreach ($f in $archivos) {
  $rel = $f.FullName.Substring($origen.Length).TrimStart([char]92)
  $dest = Join-Path $raiz $rel
  if (Test-Path -LiteralPath $dest) { Write-Host "Ya está, se saltea: $rel"; continue }
  New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dest) | Out-Null
  Move-Item -LiteralPath $f.FullName -Destination $dest
  $n++
}
# Quitar las carpetas que quedaron vacías
Get-ChildItem -LiteralPath $origen -Recurse -Directory | Sort-Object { $_.FullName.Length } -Descending |
  Where-Object { -not (Get-ChildItem -LiteralPath $_.FullName -Force) } | Remove-Item
if (-not (Get-ChildItem -LiteralPath $origen -Force)) { Remove-Item -LiteralPath $origen }
Write-Host ("Listo: {0} imágenes devueltas." -f $n)
Read-Host 'Enter para salir'
