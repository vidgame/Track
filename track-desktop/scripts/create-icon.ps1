Add-Type -AssemblyName System.Drawing
$taskAssets = Join-Path $PSScriptRoot '../assets'
New-Item -ItemType Directory -Path $taskAssets -Force | Out-Null
$taskBitmap = [System.Drawing.Bitmap]::new(256,256)
$taskGraphics = [System.Drawing.Graphics]::FromImage($taskBitmap)
$taskGraphics.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$taskGraphics.Clear([System.Drawing.Color]::FromArgb(11,14,20))
$taskBrush = [System.Drawing.SolidBrush]::new([System.Drawing.Color]::FromArgb(184,237,128))
$taskPath = [System.Drawing.Drawing2D.GraphicsPath]::new()
$taskPath.AddArc(20,20,68,68,180,90)
$taskPath.AddArc(168,20,68,68,270,90)
$taskPath.AddArc(168,168,68,68,0,90)
$taskPath.AddArc(20,168,68,68,90,90)
$taskPath.CloseFigure()
$taskGraphics.FillPath($taskBrush,$taskPath)
$taskPen = [System.Drawing.Pen]::new([System.Drawing.Color]::FromArgb(24,38,20),18)
$taskPen.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
$taskPen.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
$taskGraphics.DrawLine($taskPen,79,177,177,79)
$taskGraphics.DrawLine($taskPen,116,79,177,79)
$taskGraphics.DrawLine($taskPen,177,79,177,140)
$taskPng = Join-Path $taskAssets 'track.png'
$taskBitmap.Save($taskPng,[System.Drawing.Imaging.ImageFormat]::Png)
$taskBytes = [System.IO.File]::ReadAllBytes($taskPng)
$taskStream = [System.IO.File]::Create((Join-Path $taskAssets 'track.ico'))
$taskWriter = [System.IO.BinaryWriter]::new($taskStream)
$taskWriter.Write([uint16]0); $taskWriter.Write([uint16]1); $taskWriter.Write([uint16]1)
$taskWriter.Write([byte]0); $taskWriter.Write([byte]0); $taskWriter.Write([byte]0); $taskWriter.Write([byte]0)
$taskWriter.Write([uint16]1); $taskWriter.Write([uint16]32); $taskWriter.Write([uint32]$taskBytes.Length); $taskWriter.Write([uint32]22)
$taskWriter.Write($taskBytes)
$taskWriter.Dispose(); $taskGraphics.Dispose(); $taskBitmap.Dispose(); $taskBrush.Dispose(); $taskPen.Dispose(); $taskPath.Dispose()
