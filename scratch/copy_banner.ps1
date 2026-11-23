$source = 'C:\Users\Oanhh\.gemini\antigravity\brain\49963e49-cb13-4a29-89d7-37e9e76d4f56\banner1_nov_1795407160531.jpg'

if (Test-Path $source) {
    Copy-Item -Path $source -Destination 'E:\Web DACN\frontend\public\images\banners\banner1.jpg' -Force
    Copy-Item -Path $source -Destination 'E:\Web DACN\frontend\public\images\banners\banner1_nov.jpg' -Force
    Copy-Item -Path $source -Destination 'E:\Web DACN\src\main\webapp\images\banners\banner1.jpg' -Force
    Copy-Item -Path $source -Destination 'E:\Web DACN\src\main\webapp\images\banners\banner1_nov.jpg' -Force
    Write-Host "Banner copied successfully. New banner1.jpg size: $((Get-Item 'E:\Web DACN\frontend\public\images\banners\banner1.jpg').Length) bytes."
} else {
    Write-Host "Source file not found: $source"
}
