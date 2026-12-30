param(
    [Parameter(Mandatory = $true)][string]$ServerExe,
    [Parameter(Mandatory = $true)][string]$MapRoot,
    [Parameter(Mandatory = $true)][string]$MapName,
    [int]$Port = 19130
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$scriptDir = Join-Path $repoRoot 'engine-res-main\Script\g1001_g1030\JailBreak\src'
$commonDir = Join-Path $repoRoot 'engine-res-main\Script\Common'
$mapRootPath = (Resolve-Path -LiteralPath $MapRoot).Path
$mapDir = Join-Path (Join-Path $mapRootPath 'map') $MapName

if (-not (Test-Path -LiteralPath $ServerExe -PathType Leaf)) {
    throw "GameServer executable not found: $ServerExe"
}
if (-not (Test-Path -LiteralPath (Join-Path $scriptDir 'ScriptMain.lua') -PathType Leaf)) {
    throw "JailBreak ScriptMain.lua not found under $scriptDir"
}
if (-not (Test-Path -LiteralPath $mapDir -PathType Container)) {
    throw "Map folder not found: $mapDir"
}

$requiredMapConfigs = @(
    'config.yml', 'criminal.yml', 'police.yml', 'chest.yml', 'merchant.yml',
    'produce.yml', 'block.yml', 'location.yml', 'vehicle.yml', 'door.yml',
    'damage.yml', 'strongbox.yml', 'rankNpc.yml', 'transferGate.yml'
)
$missing = @($requiredMapConfigs | Where-Object { -not (Test-Path -LiteralPath (Join-Path $mapDir $_) -PathType Leaf) })
if ($missing.Count -gt 0) {
    throw "JailBreak map config is incomplete at $mapDir. Missing: $($missing -join ', '). The mode needs these map-provided YAML files."
}

$config = @{
    ip = '0.0.0.0'
    port = $Port
    mapdir = $mapRootPath
    testgamedatadir = $mapRootPath
    name = $MapName
    id = 'g_local_jailbreak'
    gtype = 'g1014'
    maxplayer = 8
    isDebug = $false
    testscriptdir = $scriptDir
    testscriptcommondir = $commonDir
} | ConvertTo-Json -Compress

Write-Host "Starting JailBreak server on UDP $Port using map $mapDir"
& $ServerExe $config
exit $LASTEXITCODE
