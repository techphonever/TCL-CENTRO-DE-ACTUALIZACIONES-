Add-Type -AssemblyName System.Drawing

$root = "C:\Users\PC\Documents\Proyecto predeterminado"
$art  = Join-Path $root "art"
$res  = Join-Path $root "app\src\main\res"

function New-RoundRect([float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $p.AddArc($x, $y, $d, $d, 180, 90)
    $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $p.CloseFigure()
    return $p
}

function Draw-PlayBadge($g, [float]$cx, [float]$cy, [float]$size) {
    $r = $size / 2
    $red = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(255, 229, 9, 20))
    $g.FillEllipse($red, $cx - $r, $cy - $r, $size, $size)
    $white = [System.Drawing.Brushes]::White
    $pts = @(
        (New-Object System.Drawing.PointF(($cx - $size * 0.14), ($cy - $size * 0.20))),
        (New-Object System.Drawing.PointF(($cx + $size * 0.22), $cy)),
        (New-Object System.Drawing.PointF(($cx - $size * 0.14), ($cy + $size * 0.20)))
    )
    $g.FillPolygon($white, $pts)
    $red.Dispose()
}

function Save-Icon([int]$size) {
    $bmp = New-Object System.Drawing.Bitmap $size, $size
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = "AntiAlias"
    $g.InterpolationMode = "HighQualityBicubic"
    $g.Clear([System.Drawing.Color]::Transparent)

    $pad = [math]::Round($size * 0.02)
    $radius = [math]::Round($size * 0.20)
    $path = New-RoundRect $pad $pad ($size - 2 * $pad) ($size - 2 * $pad) $radius
    $g.FillPath([System.Drawing.Brushes]::White, $path)

    $avatar = [System.Drawing.Image]::FromFile((Join-Path $art "avatar.png"))
    $inner = [math]::Round($size * 0.80)
    $off = [math]::Round(($size - $inner) / 2)
    $g.DrawImage($avatar, $off, $off, $inner, $inner)
    $avatar.Dispose()

    Draw-PlayBadge $g ($size * 0.79) ($size * 0.79) ($size * 0.30)

    $g.Dispose()
    $bmp.Save($file, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}

# ---- avatares para la interfaz -------------------------------------------
$avatar = [System.Drawing.Image]::FromFile((Join-Path $art "avatar.png"))

$size = 288
$bmp = New-Object System.Drawing.Bitmap $size, $size
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = "AntiAlias"
$g.InterpolationMode = "HighQualityBicubic"
$g.Clear([System.Drawing.Color]::Transparent)
$path = New-RoundRect 4 4 ($size - 8) ($size - 8) 56
$g.FillPath([System.Drawing.Brushes]::White, $path)
$g.DrawImage($avatar, 26, 26, ($size - 52), ($size - 52))
Draw-PlayBadge $g ($size * 0.80) ($size * 0.80) 78
$g.Dispose()
New-Item -ItemType Directory -Force -Path (Join-Path $res "drawable-nodpi") | Out-Null
$bmp.Save((Join-Path $res "drawable-nodpi\channel_avatar.png"), [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()

# ---- banner de Android TV (320x180) --------------------------------------
$bw = 320; $bh = 180
$bmp = New-Object System.Drawing.Bitmap $bw, $bh
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = "AntiAlias"
$g.InterpolationMode = "HighQualityBicubic"
$g.TextRenderingHint = "AntiAliasGridFit"
$g.Clear([System.Drawing.Color]::FromArgb(255, 14, 17, 22))

$blue = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(255, 0, 168, 225))
$g.FillRectangle($blue, 0, ($bh - 8), $bw, 8)
$dark = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(255, 26, 32, 41))
$g.FillEllipse($dark, 226, -46, 168, 168)

$path = New-RoundRect 14 30 120 120 26
$g.FillPath([System.Drawing.Brushes]::White, $path)
$g.DrawImage($avatar, 26, 42, 96, 96)
Draw-PlayBadge $g 126 142 36

$font = New-Object System.Drawing.Font("Segoe UI", 19, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$small = New-Object System.Drawing.Font("Segoe UI", 12, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$white = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(255, 236, 239, 241))
$muted = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(255, 144, 164, 174))
$g.DrawString("techphone ever", $font, $white, 148, 56)
$g.DrawString("YouTube  ·  TCL Firmware", $small, $muted, 149, 86)
$g.DrawString("@techphoneever", $small, $blue, 149, 108)

$g.Dispose()
$bmp.Save((Join-Path $res "drawable-nodpi\banner.png"), [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()

$avatar.Dispose()

# ---- iconos ---------------------------------------------------------------
$sizes = @{ "mdpi" = 48; "hdpi" = 72; "xhdpi" = 96; "xxhdpi" = 144; "xxxhdpi" = 192 }
foreach ($k in $sizes.Keys) {
    $dir = Join-Path $res ("mipmap-" + $k)
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $file = Join-Path $dir "ic_launcher.png"
    Save-Icon $sizes[$k]
}

$file = Join-Path $res "mipmap-xxxhdpi\ic_launcher_round.png"
Save-Icon 192

Write-Output "imagenes generadas"
