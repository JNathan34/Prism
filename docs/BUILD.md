# Build a personal Android package

The repository contains the Android app, the common Visor modules it uses, the native linked-device source and PowerShell build scripts. The desktop and iOS apps are outside this build. The signing identity, Android SDK, toolchains, caches and user data stay outside the source.

## Prerequisites

- Windows with Git and Java. Use PowerShell 7.2+ for the HTML guide and an x64 Windows desktop with an English SAPI voice for the optional speech fixtures. The tested JDK is the JetBrains runtime bundled with Android Studio (Java 25). The app targets Java 17 bytecode.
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
.\gradlew.bat :core:assistant:testAndroidHostTest :app:testDebugUnitTest :app:assembleRelease --console=plain --max-workers=4
.\gradlew.bat :app:lintRelease --no-parallel --max-workers=1 --no-configuration-cache --console=plain
```

Run **Prepare-Voice** before opening a fresh checkout in Android Studio. It uses curl.exe and tar.exe to fetch the Android inference engine, Silero, the English recognizer and the voice model. It checks the SHA-256 digest of every download and stages the selected files in .prism-deps. Gradle packages only the named speech files. The download cache in %LOCALAPPDATA%\Prism\WakeTools survives a Gradle clean. The release script prepares these assets automatically.

For the optional speech tests run **.\scripts\Test-Wake.ps1**. The script generates spoken questions using Windows SAPI and verifies the Windows JNI package before loading it. FrameEnglishTest exercises transcription of post-wake questions, complete and interrupted utterances and silence. PrismSpeechTest renders six samples to app/build/voice-samples and checks the audio. Neither test needs a microphone or a provider account. They are enabled in the full suite when PRISM_VOICE_FIXTURES points to the generated frame-commands-v1 directory. Run **.\scripts\Write-Setup.ps1** after generating samples to build the illustrated HTML guide in build/release.

The host suite uses simulated Android devices, controlled AI transports and synthetic frames. Android instrumentation exercises the installed app’s native components on device. Use a disposable Android 12+ test device with a supported ABI, no personal accounts and no paired glasses. The following two commands build the packages and run the installed-device tests.

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest --console=plain --max-workers=4
.\gradlew.bat :app:connectedDebugAndroidTest --console=plain --max-workers=4
```

A release build can use a pairing imported by the wearer. As [upstream documents](https://github.com/macedonga/visor#build-from-source), a public source build does not contain Meta’s private first-pairing credentials. Do not add credentials, keys or exported user backups to the repository.

With CGO enabled and a Windows C compiler such as LLVM-MinGW on PATH, the Go suite also runs an offline SQLite lifecycle test. For that host test use `$env:CGO_ENABLED = "1"` and `$env:CC = "clang.exe"` before running `go test`. Also run `go test -race -count=2 ./...` inside the Go module to check for concurrency problems.

Run lint separately. Simultaneous analysis of the same Kotlin files by the regular and release lint tasks can encounter a disposed Kotlin analysis pointer. The standalone command runs the detectors with no added suppressions.

The native build generates `app/build/prismJni` for ARM64 and x86-64. A Gradle clean removes these files. Re-run the native build after cleaning or changing Go sources. After Prepare-Voice, a checkout built with `gradlew.bat :app:assembleDebug` can use drafts and notification replies without Go. The linked-device option needs the native library. Development builds can record protocol frames and expose test controls. Keep them off personal accounts.

Go dependency notices are checked in. When changing the dependency graph, run `scripts/Write-WhatsAppNotices.ps1` after downloading the pinned modules and review the updated notices.

## Keep the GitHub pictures current

Run **.\scripts\Refresh-Screens.ps1** to regenerate the Android UI tests and copy just the PNGs listed in [the screen guide](SCREENS.md). Review the pictures before committing. The script reads local test output and does not publish anything. After a full host run, **.\scripts\Refresh-Screens.ps1 -FromLastRun -Check** compares the published images without writing. Rebuild the illustrated HTML with **.\scripts\Write-Setup.ps1** after changing the guide, screenshots or voice samples.

## Sign a release

For a **new** signing identity, run the following after a successful build.

```powershell
.\scripts\Build-Release.ps1 -UseExistingBuild -CreateKey
```

This writes the installer and its SHA-256 checksum under `build/release`. A fresh key creates a separate Android update identity. The default key store and its user-bound Windows DPAPI password file live together in `%LOCALAPPDATA%\Prism\Signing`. Preserve both privately on this Windows account. A different key cannot update an existing install. Losing access may require uninstalling and losing local data. Never commit or distribute these files.

For subsequent builds, run `scripts/Build-Release.ps1` without switches. It compiles the ARM64 library, runs the host tests for the app and assistant and builds the release before signing. `-UseExistingBuild` skips compilation and assumes current outputs. `-IncludeSource` adds a matching source ZIP from a clean Git commit. It needs a Git checkout. A source archive without the Git metadata can still build and sign without this switch. Use `-Output` to choose the destination folder.

The script checks the application ID, signature, 16 KB ZIP alignment, packaged speech models, native libraries and merged manifest. It rejects phone microphone, camera and audio-routing permissions. This release is 0.7.0, code 7, ARM64, minimum API 31, target API 37. Only the selected glasses supply assistant speech and photos. The built-in English voice runs locally. No account, provider token or Meta app secret is required to compile.

## Update

Keep `uk.plexpoint.prism` and the signing identity. Increment the version in `app/build.gradle.kts`. Rebuild and verify the APK before distributing it alongside the exact source, notices and licence. Use the matching release key when updating a test phone. Upstream Visor APKs do not update Prism.
