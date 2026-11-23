Add-Type -AssemblyName System.Drawing
$i = [System.Drawing.Image]::FromFile('E:\Web DACN\frontend\public\images\banners\banner1.jpg')
Write-Host "Banner1 size: $($i.Width) x $($i.Height)"
$i.Dispose()
