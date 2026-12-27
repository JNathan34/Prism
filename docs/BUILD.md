# Build a personal Android package

The repository contains the Android app, the common Visor modules it uses, the native linked-device source and PowerShell build scripts. The desktop and iOS apps are outside this build. The signing identity, Android SDK, toolchains, caches and user data stay outside the source.

## Prerequisites

- Windows with Git and Java. Use PowerShell 7 for the optional HTML guide and Windows PowerShell 5.1 for the optional SAPI fixtures. The tested JDK is the JetBrains runtime bundled with Android Studio (Java 25). The app targets Java 17 bytecode.
- Android SDK platform 37, Build Tools 36.0.0 and platform-tools. Use Android Studio's SDK Manager. Set `ANDROID_HOME` to the SDK directory.
- Android NDK r29 and Go 1.27.5 for the optional WhatsApp client. Set `ANDROID_NDK_HOME` and add Go to PATH. The script uses the Windows x64 host toolchain.
- Internet access for the first Gradle, Go, speech model and Robolectric dependency downloads. There is no custom build server. The Gradle wrapper and version catalogue select dependencies.

Example environment for Android Studio's default folders, assuming the NDK was installed from its SDK Manager.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$env:ANDROID_NDK_HOME = Join-Path $env:ANDROID_HOME 'ndk\29.0.14206865'
$env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:Path"
go version
java -version
```

## Build and test

Run these commands from the repository root.

```powershell
Push-Location -LiteralPath 'native\whatsapp'
try {
    go mod verify
    go test -count=1 ./...
    go vet ./...
} finally {
    Pop-Location
}
.\scripts\Prepare-Voice.ps1
.\scripts\Build-WhatsApp.ps1
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease --console=plain --max-workers=4
.\gradlew.bat :app:lintRelease --no-parallel --max-workers=1 --no-configuration-cache --console=plain
```

Run **Prepare-Voice** before opening a fresh checkout in Android Studio. The script uses Windows curl.exe and tar.exe to fetch the Android speech engine and four model packages from public releases. SHA-256 digests are checked before extraction. Only the Android library and selected runtime data enter the APK. The checked dependencies are cached in %LOCALAPPDATA%\Prism\WakeTools and staged under .prism-deps. Gradle clean preserves them. The release script performs this step automatically. The phone needs no model downloads from Prism. The ~145 MB Supertonic neural voice files account for much of the extra size in 0.4.0. Read the [model use restrictions](../app/src/main/assets/licenses/supertonic.txt) before using the voice engine.

To test actual speech, run **.\scripts\Test-Wake.ps1** in Windows PowerShell 5.1 on an x64 machine with at least one installed English desktop voice. It uses SAPI to generate synthetic recordings locally and loads the matching verified Windows native runtime into the optional OfflineWakeTest and PrismSpeechTest. It exercises “Hey Jarvis”, “Hey Meta”, alternate names, single-breath and two-part questions, utterance endpoints, transcription, confirmation and wake detection after extended simulated quiet and reconnection. It also renders each of the six voice samples to `app/build/voice-samples` and checks the output level, duration and sample rate. It never opens the microphone or accesses a real provider. The normal Gradle suite skips those native tests unless `PRISM_VOICE_FIXTURES` is set to the generated fixture directory. You can run `pwsh -File scripts/Write-Setup.ps1` after generating samples to build a self-contained HTML guide under `build/release`. Its screenshots are the checked-in Android test renders.

The normal suite uses simulated Android devices and a local stand-in for the ChatGPT Responses transport. The Android-only tests use the installed APK’s native speech engine and Meta’s MockDeviceKit with a generated test image. Use a disposable Android 12+ test device with a supported ABI and no personal accounts or paired glasses. Run these separately from the host tests.

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest --console=plain --max-workers=4
.\gradlew.bat :app:connectedDebugAndroidTest --console=plain --max-workers=4
```

The personal build resolves Meta Wearables DAT core and camera 1.2.0 from Maven. The optional camera path uses Developer Mode with an existing Meta AI pairing. The toolkit’s mock device library is excluded from the app’s release dependencies. See [third-party terms](THIRD-PARTY.md) before distributing builds.

With CGO enabled and a Windows C compiler such as LLVM-MinGW on PATH, the Go suite also runs an offline SQLite lifecycle test. For that host test use `$env:CGO_ENABLED = "1"` and `$env:CC = "clang.exe"` before running `go test`. Also run `go test -race -count=2 ./...` inside the Go module to check for concurrency problems.

Run lint separately. Simultaneous analysis of the same Kotlin files by the regular and release lint tasks can encounter a disposed Kotlin analysis pointer. The standalone command runs the detectors with no added suppressions.

The native build generates `app/build/prismJni` for ARM64 and x86-64. A Gradle clean removes these files. Re-run the native build after cleaning or changing Go sources. After Prepare-Voice, a checkout built with `gradlew.bat :app:assembleDebug` can use drafts and notification replies without Go. The linked-device option needs the native library. Development builds can record protocol frames and expose test controls. Keep them off personal accounts.

Go dependency notices are checked in. When changing the dependency graph, run `scripts/Write-WhatsAppNotices.ps1` after downloading the pinned modules and review the updated notices.

## Sign a release

For a **new** signing identity, run the following after a successful build.

```powershell
.\scripts\Build-Release.ps1 -UseExistingBuild -CreateKey
```

This writes the installer and its SHA-256 checksum under `build/release`. A fresh key creates a separate Android update identity. The default key store and its user-bound Windows DPAPI password file live together in `%LOCALAPPDATA%\Prism\Signing`. Preserve both privately on this Windows account. A different key cannot update an existing install. Losing access may require uninstalling and losing local data. Never commit or distribute these files.

For subsequent builds, run `scripts/Build-Release.ps1` without switches. It compiles the ARM64 library, runs the Android tests and builds the release before signing. `-UseExistingBuild` skips compilation and assumes current outputs. `-IncludeSource` adds a matching source ZIP from a clean Git commit. It needs a Git checkout. A source archive without the Git metadata can still build and sign without this switch. Use `-Output` to choose the destination folder.

The script checks the application ID, signature, 16 KB zip alignment and presence of the native WhatsApp and offline speech components. The release has code 5, version 0.5.0, minimum API level 31 and target API level 37. English Hands-free and standard English Talk use the bundled models. Talk in other languages depends on Android speech services. No provider tokens or Meta app setup credentials are needed to compile the default package.

## Update

Keep `uk.plexpoint.prism` and the signing identity. Increment the version in `app/build.gradle.kts`. Rebuild and verify the APK before distributing it alongside the exact source, notices and licence. Use the matching release key when updating a test phone. Upstream Visor APKs do not update Prism.
