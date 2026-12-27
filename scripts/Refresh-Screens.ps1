#Requires -Version 7.2
# SPDX-License-Identifier: AGPL-3.0-only
# Regenerate the repository screenshots using the test activity and its simulated glasses.
[CmdletBinding()]
param(
    [switch]$FromLastRun,
    [switch]$Check
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $root
try {
    $started = [DateTime]::UtcNow
    if (-not $FromLastRun) {
        & .\gradlew.bat :app:testDebugUnitTest --rerun --tests '*AppLaunchTest' --tests '*PrismScreenTest' --max-workers=3 --console=plain
        if ($LASTEXITCODE) { throw 'Screen tests failed. No pictures were copied.' }
    }

    # Only include images listed on the curated screen guide, never personal photos or an entire build folder.
    $guide = Get-Content -LiteralPath 'docs\SCREENS.md' -Raw
    $names = [regex]::Matches($guide, '<img\b[^>]*\bsrc="images/([a-z0-9-]+\.png)"') |
        ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique
    if (-not $names) { throw 'No PNG images are referenced from docs/SCREENS.md.' }
    $changes = foreach ($name in $names) {
        $image = Get-Item -LiteralPath (Join-Path 'app\build\screens' $name)
        if (-not $FromLastRun -and $image.LastWriteTimeUtc -lt $started) {
            throw "The tests did not refresh $name."
        }
        $header = [byte[]]::new(24)
        $file = $image.OpenRead()
        try { $size = $file.Read($header, 0, $header.Length) } finally { $file.Dispose() }
        if ($size -ne 24 -or [Convert]::ToHexString($header[0..7]) -ne '89504E470D0A1A0A') {
            throw "Unexpected PNG file for $name."
        }
        $target = Join-Path 'docs\images' $name
        if (-not (Test-Path -LiteralPath $target -PathType Leaf) -or
                (Get-FileHash -LiteralPath $image.FullName).Hash -ne (Get-FileHash -LiteralPath $target).Hash) {
            [PSCustomObject]@{ File = $image.FullName; Target = $target }
        }
    }
    if ($Check -and $changes) { throw ('Changed screenshots: ' + ($changes.Target -join ', ')) }
    foreach ($item in $changes) {
        Copy-Item -LiteralPath $item.File -Destination $item.Target -Force
    }
    Write-Output ("Checked {0} Prism screens. Updated {1}." -f $names.Count, @($changes).Count)
} finally {
    Pop-Location
}
