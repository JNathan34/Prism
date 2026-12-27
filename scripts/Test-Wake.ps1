# SPDX-License-Identifier: AGPL-3.0-only
# Exercise Prism's Kotlin audio pipeline against generated Windows voices. No microphone or accounts.
[CmdletBinding()]
param([string]$Cache = (Join-Path $env:LOCALAPPDATA 'Prism\WakeTools'))

$ErrorActionPreference = 'Stop'
$previous = $env:PRISM_VOICE_FIXTURES
$root = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $root
try {
    & (Join-Path $PSScriptRoot 'Prepare-Voice.ps1') -Cache $Cache -HostTests
    $speaker = New-Object -ComObject SAPI.SpVoice
    $voices = $speaker.GetVoices()
    # The glasses wake before sending a command. Exercise that command without a second wake phrase.
    $folder = Join-Path $Cache 'frame-commands-v1'
    New-Item -ItemType Directory -Path $folder -Force | Out-Null
    $index = 0
    for ($i = 0; $i -lt $voices.Count; $i++) {
        $token = $voices.Item($i)
        if ($token.GetDescription() -notmatch 'English') { continue }
        Write-Output $token.GetDescription()
        $speaker.Voice = $token
        foreach ($rate in @(-1,0,2)) {
            $speaker.Rate = $rate
            $file = Join-Path $folder ("{0}_{1}_time.wav" -f $index,$rate)
            $recording = New-Object -ComObject SAPI.SpFileStream
            $audio = New-Object -ComObject SAPI.SpAudioFormat
            $audio.Type = 18 # signed 16-bit mono at 16 kHz
            $recording.Format = $audio
            $recording.Open($file,3,$false)
            try {
                $speaker.AudioOutputStream = $recording
                [void]$speaker.Speak('What time is it?',0)
            } finally { $recording.Close() }
        }
        $index++
    }
    if ($index -eq 0) { throw 'Install one English Windows desktop speech voice for this optional test.' }
    $env:PRISM_VOICE_FIXTURES = $folder
    & .\gradlew.bat :app:testDebugUnitTest --tests '*FrameEnglishTest*' --tests '*PrismSpeechTest*' --console=plain --max-workers=3
    if ($LASTEXITCODE) { throw 'The Kotlin speech suite failed.' }
    Select-String -Path 'app/build/test-results/testDebugUnitTest/*FrameEnglishTest*.xml' -Pattern 'Frame ' |
        ForEach-Object { Write-Output $_.Line }
    Select-String -Path 'app/build/test-results/testDebugUnitTest/*PrismSpeechTest*.xml' -Pattern 'Prism voice ' |
        ForEach-Object { Write-Output $_.Line }
    Write-Host 'Listen to the generated samples in app/build/voice-samples.'
} finally {
    $env:PRISM_VOICE_FIXTURES = $previous
    Pop-Location
}
