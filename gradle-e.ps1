param(
    [switch]$Online,
    [switch]$PackageLocal,
    [Parameter(Position=0, ValueFromRemainingArguments=$true)][string[]]$Tasks
)
$ErrorActionPreference = 'Stop'
if ((Get-Item $PSScriptRoot).PSDrive.Name -ne 'E') { throw 'Run this project on E:' }
$baseDir = Split-Path (Split-Path $PSScriptRoot)
$gradle = Join-Path $baseDir '.tools\gradle-9.9.3\bin\gradle.bat'
if (!(Test-Path -LiteralPath $gradle)) { throw "Gradle 9.9.3 is required at $gradle" }
if (!(Test-Path -LiteralPath "$PSScriptRoot\..\src\api\java\blusunrize\immersiveengineering\api\EnumMetals.java")) {
    throw 'Extract this project inside the upstream Immersive Engineering checkout. See README.md.'
}
if ($PackageLocal -and $Tasks) { throw 'Use -PackageLocal without additional Gradle tasks.' }
$env:GRADLE_USER_HOME = Join-Path $baseDir '.gradle-home'
$env:TMPDIR = $env:TEMP = $env:TMP = Join-Path $baseDir '.tmp'
if (!$env:JAVA_HOME -or !(Test-Path -LiteralPath "$env:JAVA_HOME\bin\javac.exe")) {
    $env:JAVA_HOME = 'C:\Program Files\Java\latest\jdk-25'
}
if (!(Test-Path -LiteralPath "$env:JAVA_HOME\bin\javac.exe")) { throw 'Set JAVA_HOME to your JDK 25 directory.' }
$env:GRADLE_OPTS = "-Djava.io.tmpdir=$env:TEMP -Dmaven.repo.local=$baseDir\.m2\repository"
$env:JAVA_TOOL_OPTIONS = "-Djava.io.tmpdir=$env:TEMP -Duser.home=$baseDir\.ie-home"
$env:PYTHONDONTWRITEBYTECODE = '1'
New-Item -Type Directory -Force -Path $env:TEMP,"$baseDir\.ie-home" | Out-Null
Push-Location $PSScriptRoot
try {
    if ($PackageLocal) { $Tasks = @('build', 'classpathFile') }
    if (!$Tasks) { $Tasks = @('build') }
    $gradleOptions = @('--console=plain')
    if (!$Online) { $gradleOptions += '--offline' }
    & $gradle @gradleOptions @Tasks
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    if ($PackageLocal) { & python -B tools/package_local.py }
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
