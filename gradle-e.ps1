param([Parameter(ValueFromRemainingArguments=$true)][string[]]$Tasks)
$ErrorActionPreference = 'Stop'
if ((Get-Item $PSScriptRoot).PSDrive.Name -ne 'E') { throw 'Run this project on E:' }
$baseDir = Split-Path (Split-Path $PSScriptRoot)
$env:GRADLE_USER_HOME = Join-Path $baseDir '.gradle-home'
$env:TMPDIR = $env:TEMP = $env:TMP = Join-Path $baseDir '.tmp'
$env:JAVA_HOME = 'C:\Program Files\Java\latest\jdk-25'
$env:GRADLE_OPTS = "-Djava.io.tmpdir=$env:TEMP -Dmaven.repo.local=$baseDir\.m2\repository"
$env:JAVA_TOOL_OPTIONS = "-Djava.io.tmpdir=$env:TEMP -Duser.home=$baseDir\.ie-home"
$env:PYTHONDONTWRITEBYTECODE = '1'
New-Item -Type Directory -Force -Path $env:TEMP,"$baseDir\.ie-home" | Out-Null
Push-Location $PSScriptRoot
try {
    if (!$Tasks) { $Tasks = @('build') }
    & "$baseDir\.tools\gradle-9.9.3\bin\gradle.bat" --offline --console=plain @Tasks
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
