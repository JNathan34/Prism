# Build the opt-in WhatsApp client from the locked sources. No account is needed.
[CmdletBinding()]
param(
    [string]$Ndk = $env:ANDROID_NDK_HOME,
    [ValidateSet('arm64-v8a','x86_64')][string[]]$Abi = @('arm64-v8a','x86_64')
)
$ErrorActionPreference = 'Stop'
if (-not $Ndk) { $Ndk = Join-Path $env:ANDROID_HOME 'ndk\29.0.14206865' }
$bin = Join-Path $Ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin'
$compiler = Join-Path $bin 'clang.exe'
if (-not (Test-Path -LiteralPath $compiler)) { throw 'Set ANDROID_NDK_HOME to an installed Android NDK r29.' }
$root = Split-Path -Parent $PSScriptRoot
$vars = @('CGO_ENABLED','GOOS','GOARCH','CC','CXX','GOTOOLCHAIN')
$old = @{}
foreach ($key in $vars) { $old[$key] = [Environment]::GetEnvironmentVariable($key) }
Push-Location -LiteralPath (Join-Path $root 'native\whatsapp')
try {
    $env:GOTOOLCHAIN = 'local'
    go mod verify
    if ($LASTEXITCODE) { throw 'Module verification failed' }
    $env:CGO_ENABLED = '1'
    $env:GOOS = 'android'
    foreach ($name in $Abi) {
        $arch = if ($name -eq 'arm64-v8a') { 'aarch64' } else { 'x86_64' }
        $env:GOARCH = if ($name -eq 'arm64-v8a') { 'arm64' } else { 'amd64' }
        $env:CC = '"' + $compiler + '" --target=' + $arch + '-linux-android31'
        $env:CXX = '"' + (Join-Path $bin 'clang++.exe') + '" --target=' + $arch + '-linux-android31'
        $out = Join-Path $root "app\build\prismJni\$name"
        New-Item -ItemType Directory -Force -Path $out | Out-Null
        $lib = Join-Path $out 'libprismwa.so'
        go build -p 5 -mod=readonly -buildvcs=false -trimpath -buildmode=c-shared '-ldflags=-s -w -extldflags=-Wl,-z,max-page-size=16384' -o $lib .
        if ($LASTEXITCODE) { throw "Could not build the $name library" }
        $symbols = & (Join-Path $bin 'llvm-nm.exe') --dynamic --defined-only $lib
        if (-not ($symbols -match 'Java_com_macedonga_visor_prism_WhatsAppNative_command')) { throw "JNI entry point missing in $name" }
        Write-Output "Built $lib"
    }
} finally {
    Pop-Location
    foreach ($key in $vars) { [Environment]::SetEnvironmentVariable($key, $old[$key], 'Process') }
}
