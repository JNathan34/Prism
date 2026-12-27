# SPDX-License-Identifier: AGPL-3.0-only
# These are build dependencies. Prism does no runtime model downloads.
[CmdletBinding()]
param(
    [string]$Cache = (Join-Path $env:LOCALAPPDATA 'Prism\WakeTools'),
    [switch]$HostTests
)

$ErrorActionPreference = 'Stop'
$dest = Join-Path (Split-Path -Parent $PSScriptRoot) '.prism-deps'
$assets = Join-Path $dest 'assets\voice'
$speech = Join-Path $dest 'assets\speech'
foreach ($folder in @($Cache, $dest, "$assets\wake", "$assets\english", $speech)) {
    New-Item -ItemType Directory -Force -Path $folder | Out-Null
}

function Get-VoiceArtifact([string]$Tag, [string]$FileName, [string]$Hash) {
    $path = Join-Path $Cache $FileName
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
        $uri = "https://github.com/k2-fsa/sherpa-onnx/releases/download/$Tag/$FileName"
        Write-Host "Downloading $FileName"
        & curl.exe --fail --silent --show-error --location --retry 3 --output "$path.part" $uri
        if ($LASTEXITCODE -or (Get-FileHash -Algorithm SHA256 -LiteralPath "$path.part").Hash -ne $Hash) {
            throw "Download or checksum failure for $FileName"
        }
        Move-Item -LiteralPath "$path.part" -Destination $path
    }
    if ((Get-FileHash -Algorithm SHA256 -LiteralPath $path).Hash -ne $Hash) {
        throw "Checksum mismatch in $path. Replace the cached download."
    }
    return $path
}

function Copy-VoiceArtifact([string]$Source, [string]$Target) {
    if ((Test-Path -LiteralPath $Target) -and
        (Get-FileHash -LiteralPath $Source).Hash -eq (Get-FileHash -LiteralPath $Target).Hash) { return }
    Copy-Item -LiteralPath $Source -Destination $Target -Force
}

$engine = Get-VoiceArtifact 'v2.0.4' 'sherpa-onnx-static-link-onnxruntime-2.0.4.aar' '0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087'
$vad = Get-VoiceArtifact 'asr-models' 'silero_vad.onnx' '9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6'
$kw = 'sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01'
$asr = 'sherpa-onnx-streaming-zipformer-en-kroko-2025-08-06'
$keywords = Get-VoiceArtifact 'kws-models' "$kw.tar.bz2" 'f170013b4716e41b62b9bfd809687c207cef798ef9bc6534d524e17af9b6561a'
$english = Get-VoiceArtifact 'asr-models' "$asr.tar.bz2" 'c8676e5ff9ac2a85296e53ee0fd4d5fb1db6770e7a7647166eeafe349ade6834'
Copy-VoiceArtifact $engine "$dest\sherpa-onnx-2.0.4.aar"
Copy-VoiceArtifact $vad "$assets\silero_vad.onnx"
# Extract only the files used by the app, outside the Gradle assets tree.
$stage = Join-Path $dest 'extracted'
New-Item -ItemType Directory -Force -Path $stage | Out-Null
$ending = '-epoch-12-avg-2-chunk-16-left-64.int8.onnx'
$parts = @('encoder','decoder','joiner')
$files = @("$kw/tokens.txt") + @($parts | ForEach-Object { "$kw/$_$ending" })
& tar.exe -xjf $keywords -C $stage @files
if ($LASTEXITCODE) { throw 'Could not unpack wake model.' }
$files = @("$asr/tokens.txt") + @($parts | ForEach-Object { "$asr/$_.onnx" })
& tar.exe -xjf $english -C $stage @files
if ($LASTEXITCODE) { throw 'Could not unpack transcription model.' }
foreach ($part in $parts) {
    Copy-VoiceArtifact "$stage\$kw\$part$ending" "$assets\wake\$part.onnx"
    Copy-VoiceArtifact "$stage\$asr\$part.onnx" "$assets\english\$part.onnx"
}
Copy-VoiceArtifact "$stage\$kw\tokens.txt" "$assets\wake\tokens.txt"
Copy-VoiceArtifact "$stage\$asr\tokens.txt" "$assets\english\tokens.txt"
# Supertone's Supertonic 3 (int8). Model terms are included in assets/licenses/supertonic.txt.
$voice = 'sherpa-onnx-supertonic-3-tts-int8-2026-05-11'
$tts = Get-VoiceArtifact 'tts-models' "$voice.tar.bz2" '82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427'
$models = @('duration_predictor.int8.onnx','text_encoder.int8.onnx','vector_estimator.int8.onnx',
    'vocoder.int8.onnx','tts.json','unicode_indexer.bin','voice.bin')
$files = @($models | ForEach-Object { "$voice/$_" })
& tar.exe -xjf $tts -C $stage @files
if ($LASTEXITCODE) { throw 'Could not unpack voice synthesis model.' }
foreach ($model in $models) {
    Copy-VoiceArtifact "$stage\$voice\$model" "$speech\$model"
}
if ($HostTests) {
    $jni = Get-VoiceArtifact 'v2.0.4' 'sherpa-onnx-v2.0.4-win-x64-jni.tar.bz2' '354d7c1e67cdedfb7f2e1b32470dcd4538c663e94264bf192f5282f8687e3132'
    & tar.exe -xjf $jni -C $dest
    if ($LASTEXITCODE) { throw 'Could not unpack the native test runner.' }
}
Write-Host 'Verified and prepared the offline voice models.'
