# Icône de l'application (fenêtre, barre des tâches, exécutable) : poing et haltère du logo
# de l'app mobile (assets/brand-fist.png) sur la tuile gris clair du mobile, avec un petit
# écran en coin pour rappeler qu'il s'agit de la version PC. Produit assets/track.png (256 px)
# et assets/track.ico (256, 48, 32 et 16 px).
Add-Type -AssemblyName System.Drawing
$assets = Join-Path $PSScriptRoot '../assets'
$fist = [System.Drawing.Image]::FromFile((Resolve-Path (Join-Path $assets 'brand-fist.png')))

function New-RoundedPath([single]$x, [single]$y, [single]$size, [single]$radius) {
    $d = $radius * 2
    $path = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $path.AddArc($x, $y, $d, $d, 180, 90)
    $path.AddArc($x + $size - $d, $y, $d, $d, 270, 90)
    $path.AddArc($x + $size - $d, $y + $size - $d, $d, $d, 0, 90)
    $path.AddArc($x, $y + $size - $d, $d, $d, 90, 90)
    $path.CloseFigure()
    return $path
}

# Dessine l'icône sur une grille de 256 unités, mise à l'échelle de $px pixels.
function New-Icon([int]$px, [bool]$badge) {
    $bmp = [System.Drawing.Bitmap]::new($px, $px, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.Clear([System.Drawing.Color]::Transparent)
    $g.ScaleTransform($px / 256.0, $px / 256.0)

    # Tuile gris clair (fond de l'icône mobile).
    $tile = New-RoundedPath 12 12 220 54
    $tileBrush = [System.Drawing.SolidBrush]::new([System.Drawing.Color]::FromArgb(214, 215, 219))
    $g.FillPath($tileBrush, $tile)
    $w = 220 * 0.86
    $h = $w * $fist.Height / $fist.Width
    $g.DrawImage($fist, [single](122 - $w / 2), [single](122 - $h / 2), [single]$w, [single]$h)

    if ($badge) {
        # Découpe transparente autour de la pastille, puis pastille sombre et écran vert.
        $g.CompositingMode = [System.Drawing.Drawing2D.CompositingMode]::SourceCopy
        $clear = [System.Drawing.SolidBrush]::new([System.Drawing.Color]::Transparent)
        $g.FillEllipse($clear, 152, 152, 104, 104)
        $g.CompositingMode = [System.Drawing.Drawing2D.CompositingMode]::SourceOver
        $disc = [System.Drawing.SolidBrush]::new([System.Drawing.Color]::FromArgb(23, 28, 37))
        $g.FillEllipse($disc, 164, 164, 80, 80)
        $pen = [System.Drawing.Pen]::new([System.Drawing.Color]::FromArgb(184, 237, 128), 7)
        $pen.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
        $pen.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
        $pen.LineJoin = [System.Drawing.Drawing2D.LineJoin]::Round
        # Glyphe « Monitor » de l'interface (grille 24) : 2,1 px par unité, centré en (204, 204).
        $s = 2.1; $ox = 204 - 12 * $s; $oy = 204 - 12.5 * $s
        $g.DrawRectangle($pen, [single]($ox + 3 * $s), [single]($oy + 4 * $s), [single](18 * $s), [single](12 * $s))
        $g.DrawLine($pen, [single]($ox + 8 * $s), [single]($oy + 21 * $s), [single]($ox + 16 * $s), [single]($oy + 21 * $s))
        $g.DrawLine($pen, [single]($ox + 12 * $s), [single]($oy + 16 * $s), [single]($ox + 12 * $s), [single]($oy + 21 * $s))
        $clear.Dispose(); $disc.Dispose(); $pen.Dispose()
    }
    $tileBrush.Dispose(); $tile.Dispose(); $g.Dispose()
    return $bmp
}

function Get-PngBytes($bmp) {
    $ms = [System.IO.MemoryStream]::new()
    $bmp.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png)
    $bytes = $ms.ToArray(); $ms.Dispose()
    return , $bytes
}

$large = New-Icon 256 $true
$large.Save((Join-Path $assets 'track.png'), [System.Drawing.Imaging.ImageFormat]::Png)

# ICO multi-tailles (entrées PNG). En 16 px la pastille serait illisible : on l'omet.
$entries = @()
foreach ($size in 256, 48, 32, 16) {
    $bmp = if ($size -eq 256) { $large } else { New-Icon $size ($size -ge 32) }
    $entries += , @($size, (Get-PngBytes $bmp))
    if ($size -ne 256) { $bmp.Dispose() }
}
$stream = [System.IO.File]::Create((Join-Path $assets 'track.ico'))
$writer = [System.IO.BinaryWriter]::new($stream)
$writer.Write([uint16]0); $writer.Write([uint16]1); $writer.Write([uint16]$entries.Count)
$offset = 6 + 16 * $entries.Count
foreach ($e in $entries) {
    $dim = if ($e[0] -ge 256) { 0 } else { $e[0] }
    $writer.Write([byte]$dim); $writer.Write([byte]$dim); $writer.Write([byte]0); $writer.Write([byte]0)
    $writer.Write([uint16]1); $writer.Write([uint16]32); $writer.Write([uint32]$e[1].Length); $writer.Write([uint32]$offset)
    $offset += $e[1].Length
}
foreach ($e in $entries) { $writer.Write($e[1]) }
$writer.Dispose(); $large.Dispose(); $fist.Dispose()
