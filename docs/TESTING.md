# Verifying Prism 0.7.0

Prism targets an ARM64 Galaxy S24 Ultra and Ray-Ban Meta Wayfarer Gen 2 frames. This release was built on Windows. The Android test environment runs real Compose, storage, intent, notification and service code with simulated Android services. It cannot validate the radio link, the frames’ firmware or the physical indicators.

## What the automated checks cover

The complete host run for this version passed **100 tests** on 27 December 2026. That includes 85 app tests and 15 assistant tests, with zero skips. The debug application and instrumentation APKs both compiled. The optional speech fixtures were enabled. The separate Go module passed module verification, unit tests, vet and two race-enabled runs.

| Area | Evidence |
| --- | --- |
| First launch and layout | Production MainActivity and Hilt graph under Robolectric. Settings, account returns, permissions, assistant selection, notifications, Gallery, Chats and WhatsApp navigation. Compact, large-text, landscape and tablet layouts plus both colour schemes. [Screen renders](SCREENS.md) |
| Controller | An existing direct pairing survives upgrade. An old Bluetooth preference cannot activate a controller. Empty, redacted and unrelated device addresses are rejected. Removing and recreating the association with the same address is covered. Manual disconnect is persisted. |
| Power and privacy | Background start checks, disabled route, revoked permissions, ongoing notification flags, no full-screen intent, quick buttons and no fabricated battery levels. The merged Android package blocks microphone, camera and audio-routing permissions. |
| Wake | Three samples travel over the controller. A starved stream fails. A late training result does not complete a new request. Tests cover cancellation, the reported name, the built-in phrase switch, a rejected change and a different pair taking over. |
| Audio | Tests split real-format microphone records across packets using a substitute decoder. They ignore unrelated PCM, drop cancelled text, check silence and retained audio, and verify that malformed packet contents stay out of logs. Optional x64 JNI tests transcribe generated English audio and render the six local voices. |
| Gemini and camera | Controlled transports exercise the real streaming request encoder, answer parser, approval checks, single-photo request, early speech segmentation, camera acknowledgement timeout, credential change and invalid-key handling. No personal provider key, live Google generation or real photo was used. |
| Other providers and messages | Tests cover account isolation, signed browser returns, credential storage failures, routing, unconfirmed drafts, expiry and duplicate confirmations. Native Go checks cover the linked-device library offline. No WhatsApp was sent. |

The native test recognizer heard “What am I looking at?” from each of the six bundled voices and “What time is it?” in all six Windows SAPI fixtures. These tests start **after** a wake event. They cannot measure wake sensitivity, sound quality on the glasses, or end-to-end response latency. The firmware does the wake detection.

## Repeat the checks

Prepare the SDK, Go library and speech models as described in [Build](BUILD.md). From PowerShell at the project root, run the following.

~~~powershell
.\scripts\Test-Wake.ps1
$env:PRISM_VOICE_FIXTURES = Join-Path $env:LOCALAPPDATA 'Prism\WakeTools\frame-commands-v1'
.\gradlew.bat :core:assistant:testAndroidHostTest :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest --max-workers=3 --console=plain
.\gradlew.bat :app:lintRelease --no-parallel --max-workers=1 --no-configuration-cache --console=plain
.\scripts\Write-Setup.ps1
~~~

The host test XML is under `app/build/test-results/testDebugUnitTest` and `core/assistant/build/test-results/testAndroidHostTest`. Screens are written to `app/build/screens`. The installed-device suite is a separate target. See [AndroidAssistantTest](../app/src/androidTest/kotlin/com/macedonga/visor/prism/AndroidAssistantTest.kt).

For a release, verify the update signature against the previous Prism installer, the app ID, version code, ARM64 libraries, 16 KB alignment, exact source archive and checksums. A release build should only declare the connected-device foreground service type. The release script rejects bundled phone wake assets and phone capture permissions.

## Checks requiring the actual phone and glasses

No Android handset or working Android emulator was attached to this build environment. The instrumentation APK was built, but these physical checks remain open.

1. **Upgrade and pairing.** Update Prism without uninstalling. Keep the existing pairing, or import an encrypted Visor backup using [the setup guide](SETUP.md#pair-the-glasses). Confirm that your pair reconnects after you close the competing controller.
2. **Glasses only.** Keep a second Bluetooth headset connected and selected for media. Check Home, My glasses, Permissions and the notification. No other accessory should appear. After the glasses wake, speak through the frames with the phone in your pocket. The headset and phone should stay silent.
3. **Wake report.** Try the phrase you already trained. Observe the indicator and look for **Last wake** if your firmware supplies it. Confirm a local “Test my voice” reply. Train a replacement only when you want to change the existing phrase.
4. **Gemini.** Connect a personal key, approve sharing and check the account. Lock the phone and ask an ordinary question. Verify the selected voice, no call indicator or Ask Gemini sheet, and no microphone privacy indicator for Prism. Compare a cold turn with several warm turns. Measure from the end of the question to the first audible reply.
5. **Photo freshness.** Use a non-sensitive object. Ask “What am I looking at?” Change the object and ask again. Check the physical camera indicator, content, single capture per turn and behaviour when Visual questions is off. Confirm that an unsuccessful request never reuses an older photo.
6. **Reconnect.** Close the arms or move out of range during a question. Verify that no answer spills to another device. Put the frames back on and try the wake phrase. Repeat after restarting and unlocking the phone. Manually disconnect in Prism and confirm that it stays paused.
7. **Battery.** Check glasses only, case only, both and off. Check missing readings, charging, case updates and Last seen. Tap both shortcuts. Hide the optional information and confirm the assistant still works. Check One UI’s own foreground-service notice separately.
8. **Media.** Capture one photo and a short video with the physical controls. Import in Gallery, disconnect and reopen the saved items. Check that the original video still contains its sound. Test Live view separately from a visual question.

Collect only non-sensitive failure details. Firmware, Android version, the screen state and which step failed are usually sufficient. Keep account keys, paired addresses, private messages and backups out of screenshots and logs.
