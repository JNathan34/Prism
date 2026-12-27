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
    $folder = Join-Path $Cache 'english-fixtures-v2'
    New-Item -ItemType Directory -Path $folder -Force | Out-Null
    $lines = @(
        'Hey Meta', 'Hey Meta, what time is it?', 'Hey Meta what is the capital of France?',
        'Hey Meta WhatsApp Alex saying I am on my way', 'Hey Meta. Send a WhatsApp message to Alex saying hello.',
        'Hey Meta what do I need to remember?', 'Hey Meta switch to Gemini',
        'Hello there, how is your day?', 'What time is it?', 'Hey there', 'Hey mate, how are you today?',
        'Hey man, can you help me?', 'It does not matter', 'Hello Meta', 'Hey Google', 'Hey Siri',
        'I met a friend on the bus', 'I heard about those Meta glasses', 'The weather is good today',
        'Send it', 'Nothing was sent', 'Hey Matthew', 'A metre to the right', 'Hey Michael, come here',
        'Hey Alexa', 'Open WhatsApp', 'Hey, may I ask a question?', 'Hey Mel, when will you be ready?',
        'What is a meta analysis?', 'Play metal music',
        'Hey Meta, stop listening.', 'Hey Meta, send a WhatsApp message.', 'Hey Meta, which assistant am I using?',
        'Hey Meta, WhatsApp Alex.', 'Hey Meta, reply to Alex on WhatsApp saying I will be there soon.',
        'Hey Meta, send Alex a WhatsApp message saying I am late.', 'Hey Meta, can you hear me?',
        'Cancel.', 'Send it.', 'Confirm switch.', 'Alex.', 'Never mind.', 'No, do not send it.',
        'Send it or cancel.', 'He said send it.', 'Don''t send it.',
        'Hey Metallica, what is your name?', 'Hey meter, how far?', 'Hey me too!', 'They met a man in Paris.',
        'He met a woman yesterday.', 'Hey, may I ask you something?', 'Hey Mateo, can you hear me?',
        'The metaverse is interesting.', 'Hello there.', 'Hey mate, are you free?'
    )
    function Write-PrismFixtureSet([string]$Directory, [string[]]$Phrases) {
        New-Item -ItemType Directory -Path $Directory -Force | Out-Null

        $index = 0
        for ($i = 0; $i -lt $voices.Count; $i++) {
            $token = $voices.Item($i)
            if ($token.GetDescription() -notmatch 'English') { continue }
            Write-Output $token.GetDescription()
            $speaker.Voice = $token
            foreach ($rate in @(-1,0,2)) {
                $speaker.Rate = $rate
                for ($j = 0; $j -lt $Phrases.Count; $j++) {
                    $file = Join-Path $Directory ("{0}_{1}_{2}.wav" -f $index,$rate,$j)
                    $recording = New-Object -ComObject SAPI.SpFileStream
                    $audio = New-Object -ComObject SAPI.SpAudioFormat
                    $audio.Type = 18 # signed 16-bit mono at 16 kHz
                    $recording.Format = $audio
                    $recording.Open($file,3,$false)
                    try {
                        $speaker.AudioOutputStream = $recording
                        [void]$speaker.Speak($Phrases[$j],0)
                    } finally { $recording.Close() }
                }
            }
            $index++
        }
        if ($index -eq 0) { throw 'Install one English Windows desktop speech voice for this optional test.' }
    }
    Write-PrismFixtureSet $folder $lines
    Write-PrismFixtureSet (Join-Path $Cache 'jarvis-v5') @(
        'Hey Jarvis',
        'Hey Jarvis, what time is it?',
        'Hey Jarvis what am I looking at?',
        'Hey Jarvis, what am I looking at?',
        'Hey Jarvis, what can you see?',
        'Hey Jarvis describe what''s in front of me',
        'Hey Jarvis, can you hear me?',
        'Hey Jarvis, which assistant am I using?',
        'Hey Jarvis read this sign',
        'Hey Jarvis what is the capital of France?',
        'Hey Jarvis switch to Chat G P T',
        'Hey Jarvis, stop listening',
        'Hey Jarvis, identify this',
        'Hey Jarvis, what is this?',
        'Hey Meta, what am I looking at?',
        'Hey Meta what am I looking at?',
        'Hey Prism what am I looking at?',
        'Hey Prism, what time is it?',
        'Hey Cody, what am I looking at?',
        'Hey Cody, what time is it?',
        'Hey Joseph, how are you?',
        'Hey Charlie, describe the picture',
        'Jarvis, what time is it?',
        'Hey Jack, can you hear me?',
        'Hey Travis, what time is it?',
        'Hey James what am I looking at?',
        'I saw Jarvis on TV.',
        'Hey, are these new?',
        'Jarvis Avenue is next',
        'A jar of this please',
        'Hey Jareth are you listening?',
        'I said Hey Jarvis what am I looking at?',
        'What''s that on the table?',
        'Hey Chris, can you hear me?',
        'Hey Marvin, can you hear me?',
        'Hey Jar of this, what is this?',
        'They are just starting to look at the picture now.',
        'What am I looking at?',
        'The meeting starts at eleven',
        'Hey mate, what time is it?'
    )
    $env:PRISM_VOICE_FIXTURES = $folder
    & .\gradlew.bat :app:testDebugUnitTest --tests '*OfflineWakeTest*' --tests '*PrismSpeechTest*' --console=plain --max-workers=3
    if ($LASTEXITCODE) { throw 'The Kotlin speech suite failed.' }
    Select-String -Path 'app/build/test-results/testDebugUnitTest/*OfflineWakeTest*.xml' -Pattern 'Kotlin synthetic test|Voice check hits|Jarvis hits|Prism hits|Cody hits|Jarvis standby|Jarvis synthesis hits' |
        ForEach-Object { Write-Output $_.Line }
    Select-String -Path 'app/build/test-results/testDebugUnitTest/*PrismSpeechTest*.xml' -Pattern 'Prism voice ' |
        ForEach-Object { Write-Output $_.Line }
    Write-Host 'Listen to the generated samples in app/build/voice-samples.'
} finally {
    $env:PRISM_VOICE_FIXTURES = $previous
    Pop-Location
}
