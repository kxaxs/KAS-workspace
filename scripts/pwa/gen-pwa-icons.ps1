# Генерация PWA-иконок любого проекта из лаунчер-иконки Android.
# Источники: android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png (192)
# и ic_launcher_foreground.png (432, прозрачные поля = safe zone).
# Результат в public/: pwa-192x192.png, pwa-512x512.png,
# pwa-maskable-512x512.png (эмблема с отступами на фоне угла иконки),
# apple-touch-icon-180x180.png.
param(
  [string]$ProjectDir = "."
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$proj = (Resolve-Path $ProjectDir).Path
$src = Join-Path $proj "android\app\src\main\res\mipmap-xxxhdpi\ic_launcher.png"
$fg  = Join-Path $proj "android\app\src\main\res\mipmap-xxxhdpi\ic_launcher_foreground.png"
if (-not (Test-Path $src)) { throw "Нет $src — нечего использовать как источник иконок" }
$pub = Join-Path $proj "public"
if (-not (Test-Path $pub)) { New-Item -ItemType Directory -Path $pub | Out-Null }

function Resize([string]$inFile, [string]$outFile, [int]$w, [int]$h) {
  $img = [System.Drawing.Image]::FromFile((Resolve-Path $inFile))
  $bmp = New-Object System.Drawing.Bitmap($w, $h)
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
  $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
  $g.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality
  $g.DrawImage($img, 0, 0, $w, $h)
  $g.Dispose(); $img.Dispose()
  $bmp.Save($outFile, [System.Drawing.Imaging.ImageFormat]::Png)
  $bmp.Dispose()
}

Push-Location $pub
Copy-Item $src "pwa-192x192.png" -Force
Resize $src "pwa-512x512.png" 512 512
Resize $src "apple-touch-icon-180x180.png" 180 180

# maskable: фон = цвет угла лаунчер-иконки + foreground с safe-zone
$probe = [System.Drawing.Bitmap]::FromFile((Resolve-Path $src))
$c = $probe.GetPixel(2, 2)
$probe.Dispose()
$bg = New-Object System.Drawing.Bitmap(512, 512)
$g = [System.Drawing.Graphics]::FromImage($bg)
$g.Clear([System.Drawing.Color]::FromArgb(255, $c.R, $c.G, $c.B))
$g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
$g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
if (Test-Path $fg) {
  $fgImg = [System.Drawing.Image]::FromFile((Resolve-Path $fg))
  $g.DrawImage($fgImg, 0, 0, 512, 512)
  $fgImg.Dispose()
} else {
  $ic = [System.Drawing.Image]::FromFile((Resolve-Path $src))
  $g.DrawImage($ic, 40, 40, 432, 432)
  $ic.Dispose()
}
$g.Dispose()
$bg.Save((Join-Path $pub "pwa-maskable-512x512.png"), [System.Drawing.Imaging.ImageFormat]::Png)
$bg.Dispose()
Pop-Location

Write-Output "OK: иконки PWA в $pub (192/512/maskable-512/apple-180), фон #$($c.R.ToString('X2'))$($c.G.ToString('X2'))$($c.B.ToString('X2'))"
