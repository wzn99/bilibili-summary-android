param([switch]$SkipTests)
$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $projectRoot
try {
    $bundledJdk = Join-Path $projectRoot '.toolchain\jdk-17.0.18+8'
    if (-not $env:JAVA_HOME -and (Test-Path -LiteralPath $bundledJdk)) { $env:JAVA_HOME = $bundledJdk }
    $bundledSdk = Join-Path $projectRoot '.toolchain\sdk'
    if (-not $env:ANDROID_HOME -and (Test-Path -LiteralPath $bundledSdk)) { $env:ANDROID_HOME = $bundledSdk }
    if (-not $env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME = Join-Path $projectRoot '.toolchain\gradle-home' }
    $gradle = Join-Path $projectRoot '.toolchain\gradle-8.11.1\bin\gradle.bat'
    if (-not (Test-Path -LiteralPath $gradle)) { $gradle = Join-Path $projectRoot 'gradlew.bat' }
    $tasks = @('assembleDebug')
    if (-not $SkipTests) { $tasks += @('testDebugUnitTest', 'lintDebug') }
    & $gradle --no-daemon --console=plain @tasks
    if ($LASTEXITCODE -ne 0) { throw 'Android build or checks failed.' }
    New-Item -ItemType Directory -Force 'release' | Out-Null
    Copy-Item -LiteralPath 'app\build\outputs\apk\debug\app-debug.apk' -Destination 'release\bili-summary-1.1.0-debug.apk'
    Copy-Item -LiteralPath 'app\build\outputs\apk\debug\app-debug.apk' -Destination 'release\bili-summary-latest-debug.apk'
    Write-Output 'APK: release\bili-summary-1.1.0-debug.apk'
} finally { Pop-Location }
