# SPDX-License-Identifier: AGPL-3.0-only
# Build an arm64 package, sign it outside Gradle, and verify the installer.
[CmdletBinding()]
param(
    [string]$Output = (Join-Path (Split-Path -Parent $PSScriptRoot) 'build\release'),
    [string]$SigningDirectory = (Join-Path $env:LOCALAPPDATA 'Prism\Signing'),
    [string]$BuildToolsVersion = '36.0.0',
    [switch]$CreateKey,
    [switch]$UseExistingBuild,
    [switch]$IncludeSource
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr' }
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$buildTools = Join-Path $env:ANDROID_HOME "build-tools\$BuildToolsVersion"
$signer = Join-Path $buildTools 'lib\apksigner.jar'
$aapt = Join-Path $buildTools 'aapt2.exe'
$align = Join-Path $buildTools 'zipalign.exe'
$keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
foreach ($file in @($aapt,$align,$signer,$keytool)) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing Android or Java tool at $file" }
}
$store = Join-Path $SigningDirectory 'Prism-android.p12'
$protectedFile = Join-Path $SigningDirectory 'password.dpapi'
$alias = 'prism-android'
$outputDir = (New-Item -ItemType Directory -Path $Output -Force).FullName
Push-Location -LiteralPath $root
try {
    if ($IncludeSource) {
        $state = git status --porcelain
        if ($LASTEXITCODE -or $state) { throw 'Commit the source before requesting an exact source archive.' }
    }
    if (-not $UseExistingBuild) {
        & (Join-Path $PSScriptRoot 'Prepare-Voice.ps1')
        & (Join-Path $PSScriptRoot 'Build-WhatsApp.ps1') -Abi 'arm64-v8a'
        & .\gradlew.bat :core:assistant:testAndroidHostTest :app:testDebugUnitTest :app:assembleRelease --console=plain --max-workers=3
        if ($LASTEXITCODE) { throw 'Android build or tests failed.' }
    }
    $metadata = Get-Content -LiteralPath 'app\build\outputs\apk\release\output-metadata.json' -Raw | ConvertFrom-Json
    $entry = $metadata.elements[0]
    $unsigned = Join-Path $root ('app\build\outputs\apk\release\' + $entry.outputFile)
    if ($metadata.applicationId -ne 'uk.plexpoint.prism' -or $entry.versionName -notmatch '^[0-9.]+$' -or
            -not $entry.outputFile.EndsWith('-unsigned.apk')) { throw 'Expected a Prism unsigned release build.' }
    $name = 'Prism-' + $entry.versionName
    $apk = Join-Path $outputDir "$name.apk"
    $source = Join-Path $outputDir "$name-source.zip"
    if ((Test-Path -LiteralPath $store) -ne (Test-Path -LiteralPath $protectedFile)) {
        throw 'Only part of the local signing identity exists. Restore its other file before signing.'
    }
    if (-not (Test-Path -LiteralPath $store)) {
        if (-not $CreateKey) { throw 'Use -CreateKey only for a new installation identity.' }
        New-Item -ItemType Directory -Path $SigningDirectory -Force | Out-Null
        $bytes = New-Object byte[] 36
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
        $env:PRISM_LOCAL_SIGNING_PASSWORD = [Convert]::ToBase64String($bytes)
        [Array]::Clear($bytes,0,$bytes.Length)
        $secret = ConvertTo-SecureString -String $env:PRISM_LOCAL_SIGNING_PASSWORD -AsPlainText -Force
        $locked = ConvertFrom-SecureString -SecureString $secret
        $secret.Dispose()
        [IO.File]::WriteAllText($protectedFile,$locked,[Text.Encoding]::ASCII)
        & $keytool -genkeypair -alias $alias -keystore $store -storetype PKCS12 -storepass:env PRISM_LOCAL_SIGNING_PASSWORD -keyalg RSA -keysize 3072 -sigalg SHA256withRSA -validity 10950 -dname 'CN=Prism Android, OU=Personal Builds'
        if ($LASTEXITCODE) { throw 'Signing identity creation failed.' }
    } else {
        $secret = ConvertTo-SecureString -String ([IO.File]::ReadAllText($protectedFile).Trim())
        $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
        try { $env:PRISM_LOCAL_SIGNING_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) }
        finally {
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
            $secret.Dispose()
        }
    }
    & java --enable-native-access=ALL-UNNAMED -jar $signer sign --ks $store --ks-key-alias $alias --ks-pass env:PRISM_LOCAL_SIGNING_PASSWORD --v4-signing-enabled false --out $apk $unsigned
    if ($LASTEXITCODE) { throw 'APK signing failed.' }
    [Environment]::SetEnvironmentVariable('PRISM_LOCAL_SIGNING_PASSWORD',$null,'Process')
    & java --enable-native-access=ALL-UNNAMED -jar $signer verify --verbose --print-certs $apk
    if ($LASTEXITCODE) { throw 'Signature verification failed.' }
    & $align -c -P 16 4 $apk
    if ($LASTEXITCODE) { throw 'APK is not 16 KB page aligned.' }
    $identity = & $aapt dump badging $apk
    if ($LASTEXITCODE -or -not ($identity -match "package: name='uk.plexpoint.prism'") -or
            ($identity -match '^application-debuggable') -or -not ($identity -match "^native-code: 'arm64-v8a'\s*$")) {
        throw 'Unexpected package, debug mode or ABI.'
    }
    # Verify the merged package, including requests contributed by dependencies.
    $manifest = & $aapt dump xmltree --file AndroidManifest.xml $apk
    if ($LASTEXITCODE -or -not ($manifest -match 'GlassesService')) { throw 'Missing direct controller service.' }
    if ($manifest -match 'android\.permission\.(RECORD_AUDIO|CAMERA|MODIFY_AUDIO_SETTINGS|FOREGROUND_SERVICE_MICROPHONE)\b|TalkService|GlassesPhotoProvider|com\.meta\.wearable') {
        throw 'This build must use the glasses for voice and camera.'
    }
    $identity | Where-Object { $_ -match '^(package:|native-code:|minSdkVersion:|targetSdkVersion:|launchable-activity:|application-label:)' }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($apk)
    try {
        if ($zip.Entries.FullName -match '^assets/voice/(wake/|keywords\.txt|name-pieces\.tsv)|/libdatax_jni_local\.so$') {
            throw 'Unexpected phone wake or Wearables DAT files in APK.'
        }
        foreach ($required in @('lib/arm64-v8a/libprismwa.so', 'assets/licenses/agpl-3.0.txt',
                'assets/licenses/inter-ofl.txt', 'assets/licenses/linked-device.txt', 'assets/licenses/voice.txt',
                'lib/arm64-v8a/libsherpa-onnx-jni.so', 'assets/voice/silero_vad.onnx',
                'assets/voice/english/encoder.onnx', 'assets/voice/english/decoder.onnx',
                'assets/voice/english/joiner.onnx', 'assets/voice/english/tokens.txt',
                'assets/licenses/supertonic.txt', 'assets/licenses/brands.txt',
                'assets/speech/duration_predictor.int8.onnx', 'assets/speech/text_encoder.int8.onnx',
                'assets/speech/vector_estimator.int8.onnx', 'assets/speech/vocoder.int8.onnx',
                'assets/speech/unicode_indexer.bin', 'assets/speech/voice.bin', 'assets/speech/tts.json')) {
            $asset = $zip.GetEntry($required)
            if ($null -eq $asset -or $asset.Length -le 0) { throw "Missing or empty file in APK: $required" }
            if ($required -match '^assets/(speech|voice)/.+\.(onnx|bin)$' -and $asset.CompressedLength -ne $asset.Length) {
                throw "The app needs uncompressed model data in the APK: $required"
            }
        }
    } finally { $zip.Dispose() }
    $deliverables = @($apk)
    if ($IncludeSource) {
        & git archive --format=zip "--prefix=$name/" "--output=$source" HEAD
        if ($LASTEXITCODE) { throw 'Source archive failed.' }
        $deliverables += $source
        Write-Output ('Source revision ' + (git rev-parse HEAD))
    }
    foreach ($path in $deliverables) {
        $sum = (Get-FileHash -Algorithm SHA256 -LiteralPath $path).Hash.ToLowerInvariant()
        [IO.File]::WriteAllText("$path.sha256", $sum + '  ' + [IO.Path]::GetFileName($path) + [Environment]::NewLine, [Text.Encoding]::ASCII)
        Write-Output "$sum  $path"
    }
} finally {
    [Environment]::SetEnvironmentVariable('PRISM_LOCAL_SIGNING_PASSWORD',$null,'Process')
    Pop-Location
}
