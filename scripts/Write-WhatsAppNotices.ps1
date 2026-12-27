# SPDX-License-Identifier: AGPL-3.0-only
# Recreate the bundled third-party notices from the verified release dependency graph.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$licenses = Join-Path $root 'app\src\main\assets\licenses'
New-Item -ItemType Directory -Path $licenses -Force | Out-Null
$before = @{}
foreach ($name in @('GOOS','GOARCH','CGO_ENABLED')) { $before[$name] = [Environment]::GetEnvironmentVariable($name) }
Push-Location -LiteralPath (Join-Path $root 'native\whatsapp')
try {
    $env:GOOS = 'android'
    $env:GOARCH = 'arm64'
    $env:CGO_ENABLED = '1'
    $modules = go list -mod=readonly -deps -f '{{with .Module}}{{if .Version}}{{.Path}}|{{.Version}}|{{.Dir}}{{end}}{{end}}' . | Sort-Object -Unique
    if ($LASTEXITCODE -or -not $modules) { throw 'Could not resolve Android module graph.' }
    $sections = New-Object 'System.Collections.Generic.List[string]'
    $sections.Add("Prism linked-device library`nSource versions and copyright notices`nGo runtime`nhttps://go.dev/")
    $sections.Add([IO.File]::ReadAllText((Join-Path (go env GOROOT) 'LICENSE')))
    foreach ($line in $modules) {
        if (-not $line) { continue }
        $module, $version, $folder = $line.Split('|')
        $files = Get-ChildItem -LiteralPath $folder -File | Where-Object { $_.Name -match '^(licen[cs]e|copying|notice)(\.[^.]+)?$' }
        if (-not $files) { throw "Missing notice for $module" }
        $sections.Add("==========`n$module $version`nhttps://pkg.go.dev/$module@$version")
        foreach ($file in $files) { $sections.Add([IO.File]::ReadAllText($file.FullName)) }
    }
    $value = (($sections -join [Environment]::NewLine) -replace '\r\n',"`n") -replace '(?m)[ \t]+$',''
    [IO.File]::WriteAllText((Join-Path $licenses 'linked-device.txt'),$value.Trim() + "`n",[Text.UTF8Encoding]::new($false))
} finally {
    Pop-Location
    foreach ($name in $before.Keys) { [Environment]::SetEnvironmentVariable($name, $before[$name], 'Process') }
}
