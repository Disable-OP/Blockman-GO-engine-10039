param(
    [Parameter(Mandatory = $true)]
    [string]$ZipPath,

    # Existing files are preserved by default. Pass -OverwriteExisting only
    # after reviewing the package and accepting that files may be replaced.
    [switch]$OverwriteExisting
)

$ErrorActionPreference = "Stop"
$repoRoot = (Get-Location).Path
$projectRoot = Join-Path $repoRoot "engine-main\client\Shells\Android\Blockmango"
if (-not (Test-Path (Join-Path $projectRoot "app\build.gradle"))) {
    throw "Run this script from the repository root (the folder containing engine-main)."
}
if (-not (Test-Path $ZipPath -PathType Leaf)) { throw "ZIP not found: $ZipPath" }

$tempRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("bmg-package-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $tempRoot | Out-Null
try {
    Expand-Archive -LiteralPath (Resolve-Path $ZipPath).Path -DestinationPath $tempRoot

    # Include the extraction directory itself: ZIPs often place assets/res/lib
    # directly at their root rather than inside a wrapper directory.
    $candidates = @($tempRoot) + @(
        Get-ChildItem -LiteralPath $tempRoot -Directory -Recurse | ForEach-Object { $_.FullName }
    )
    $packageRoot = $candidates | Where-Object {
        (Test-Path -LiteralPath (Join-Path $_ "assets") -PathType Container) -and
        (Test-Path -LiteralPath (Join-Path $_ "res") -PathType Container) -and
        (Test-Path -LiteralPath (Join-Path $_ "lib") -PathType Container)
    } | Select-Object -First 1

    if (-not $packageRoot) {
        $topLevel = (Get-ChildItem -LiteralPath $tempRoot -Force |
            Select-Object -ExpandProperty Name) -join ", "
        throw "This ZIP does not contain a decoded Android package root with assets/, res/, and lib/. Top-level entries: $topLevel. A compiled APK contents ZIP (for example classes.dex + resources.arsc only) is not sufficient; provide the decoded package export."
    }

    $targets = @(
        @{ Source = (Join-Path $packageRoot "assets"); Destination = (Join-Path $projectRoot "app\src\main\assets"); Label = "assets" },
        @{ Source = (Join-Path $packageRoot "res"); Destination = (Join-Path $projectRoot "app\src\main\bmg-import\res"); Label = "res (staged for selective merge)" },
        @{ Source = (Join-Path $packageRoot "lib"); Destination = (Join-Path $projectRoot "libs"); Label = "lib" }
    )

    foreach ($target in $targets) {
        New-Item -ItemType Directory -Path $target.Destination -Force | Out-Null
        $files = Get-ChildItem -LiteralPath $target.Source -File -Recurse |
            Where-Object { $_.FullName -notmatch '(?i)discord' }
        $count = 0
        $skipped = 0
        foreach ($file in $files) {
            $relative = $file.FullName.Substring($target.Source.Length).TrimStart([char[]]@('\', '/'))
            $destinationFile = Join-Path $target.Destination $relative
            if ((Test-Path -LiteralPath $destinationFile -PathType Leaf) -and -not $OverwriteExisting) {
                $skipped++
                continue
            }
            New-Item -ItemType Directory -Path (Split-Path -Parent $destinationFile) -Force | Out-Null
            Copy-Item -LiteralPath $file.FullName -Destination $destinationFile -Force
            $count++
        }
        Write-Host ("Imported {0}: {1} copied, {2} existing files preserved (Discord-named paths excluded)" -f $target.Label, $count, $skipped)
    }

    $arm64 = Join-Path $projectRoot "libs\arm64-v8a"
    if (Test-Path $arm64) {
        $nativeCount = (Get-ChildItem -LiteralPath $arm64 -Filter "*.so" -File).Count
        Write-Host ("ARM64 native libraries present: {0}" -f $nativeCount)
    } else {
        Write-Warning "No libs\arm64-v8a directory found after import."
    }
    Write-Host ""
    Write-Host "Import finished. Files are copied locally only; this script does not commit or upload proprietary assets to GitHub."
    if (-not $OverwriteExisting) {
        Write-Host "Existing files were preserved. Review the copied files before rebuilding."
    }
}
finally {
    Remove-Item -LiteralPath $tempRoot -Recurse -Force -ErrorAction SilentlyContinue
}
