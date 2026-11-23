$scriptDir = "E:\Web DACN"
Set-Location $scriptDir

$backendSrc = Join-Path $scriptDir "backend\src\main\java"
$backendLib = Join-Path $scriptDir "backend\lib"
$buildDir = Join-Path $scriptDir "backend\build\classes"

if (-not (Test-Path $buildDir)) {
    New-Item -ItemType Directory -Path $buildDir -Force | Out-Null
}

$javaFiles = Get-ChildItem -Path $backendSrc -Recurse -Filter "*.java" | ForEach-Object {
    '"' + $_.FullName.Replace('\', '/') + '"'
}

$sourcesFile = Join-Path $scriptDir "backend\build\sources.txt"
[System.IO.File]::WriteAllLines($sourcesFile, $javaFiles, [System.Text.UTF8Encoding]::new($false))

$cp = "$backendLib\servlet-api.jar;$backendLib\mysql-connector-j.jar"
& javac -encoding UTF-8 -cp $cp -d $buildDir "@$sourcesFile"
$code = $LASTEXITCODE
Write-Host "Javac exit code: $code"

if (Test-Path $sourcesFile) {
    Remove-Item -Force $sourcesFile
}

exit $code
