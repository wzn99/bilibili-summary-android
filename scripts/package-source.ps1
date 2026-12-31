$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$outputDir = Join-Path $projectRoot 'release'
New-Item -ItemType Directory -Force $outputDir | Out-Null
$output = Join-Path $outputDir 'bili-summary-1.1.3-source.zip'
$files = @()
foreach ($name in @('.gitignore', 'AGENTS.md', 'README.md', 'build.gradle', 'settings.gradle', 'gradle.properties', 'gradlew', 'gradlew.bat', 'app\build.gradle', 'app\proguard-rules.pro')) {
    $files += Get-Item -LiteralPath (Join-Path $projectRoot $name)
}
foreach ($dir in @('app\src', 'docs', 'scripts', 'gradle')) {
    $files += Get-ChildItem -LiteralPath (Join-Path $projectRoot $dir) -Recurse -File
}
$stream = [IO.File]::Open($output, [IO.FileMode]::Create)
$zip = New-Object IO.Compression.ZipArchive($stream, [IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($file in $files) {
        $entry = $file.FullName.Substring($projectRoot.Length + 1).Replace('\', '/')
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $file.FullName, ('bili-summary-android/' + $entry), [IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
} finally { $zip.Dispose(); $stream.Dispose() }
Write-Output $output
