<div align="center">

# Prism

**An Android companion for Ray-Ban Meta Wayfarer Gen 2**

Keep your phone in your pocket. Use the phrase your glasses know, ask about what you see, and hear the answer through the frames.

[**Download Prism 0.7.0**](https://github.com/JNathan34/Prism/releases/download/v0.7.0/Prism-0.7.0.apk) &nbsp; · &nbsp; [Set up your glasses](docs/SETUP.md) &nbsp; · &nbsp; [Release and voice samples](https://github.com/JNathan34/Prism/releases/tag/v0.7.0)

<img width="245" src="docs/images/home-light.png" alt="Light Home with Wayfarers and one wake prompt"> <img width="245" src="docs/images/wake-training.png" alt="Recording the second of three Hey Jarvis samples"> <img width="245" src="docs/images/home-dark.png" alt="Dark Home showing glasses and case battery levels">

<sub>Android UI test renders. The connection, training progress, wake phrase and battery readings above are simulated.</sub>

</div>

## Start with your glasses

Prism uses [Visor’s controller](https://github.com/macedonga/visor) to talk directly to the frames. The glasses detect the wake phrase. Prism handles the question in the background and returns speech over the same link. There is no phone microphone permission, call audio session or Gemini app launch for an assistant turn.

1. **Connect once.** Install the ARM64 APK on Android 12 or later. An existing direct Prism pairing carries over. Otherwise use **Set up glasses → Import pairing** and your encrypted Visor backup. [Make a backup](docs/SETUP.md#pair-the-glasses) if you need one.
2. **Choose Gemini.** In **Settings → Assistant**, connect a [Google AI Studio key](https://aistudio.google.com/apikey), review sharing and tap **Use on glasses**. Your phone’s default assistant stays as it is. Gemini API usage has its own limits and possible charges.
3. **Try the phrase the frames already recognise.** Say “Hey Jarvis, what time is it?” Then try “Hey Jarvis, what am I looking at?” If the frames still use “Hey Meta”, use that instead or open **Settings → Wake phrase** to train another phrase on supported firmware.

> **First pairing** · A Bluetooth media pairing alone cannot unlock the microphones or camera. The [public Visor source](https://github.com/macedonga/visor#build-from-source) omits private first-pairing credentials. With no saved controller or backup, you need a one-time setup in the [official Android release of Visor](https://github.com/macedonga/visor/releases). Keep only one controller running. The official Meta AI app is unnecessary for the imported connection.

## Make it yours

<div align="center">
<img width="235" src="docs/images/settings-dark.png" alt="Eight Settings rows in dark mode"> <img width="235" src="docs/images/voice.png" alt="Local voice choices and pace"> <img width="235" src="docs/images/notifications.png" alt="Choose frames, case or both for Android battery status">
</div>

| In Settings | What you can change |
| --- | --- |
| **Assistant** | Select Gemini, ChatGPT, another supported provider or a compatible server. Choose a voice, set the pace and decide whether to allow visual questions. |
| **Wake phrase** | Check the last wake the frames reported, train a phrase with three samples or switch back to Hey Meta. Availability depends on firmware and language. |
| **Notifications** | Show glasses, case or both, add shortcuts to Gallery and Glasses, or turn battery details off. Android controls the underlying service notice. |
| **Appearance** | Follow the phone theme or choose light or dark. Customise the finish and the four Home buttons. |
| **Permissions** | Grant nearby access, enable automatic reconnection and review optional permissions together. |

## What reaches the AI

For a supported visual request, Prism waits for a fresh photo from the glasses. The fast Gemini and ChatGPT visual paths send the approved provider one image and the question. A missing picture ends that request. Prism never substitutes a phone photo or an old Gallery item. The six bundled English voices run locally. Provider answers need a network connection.

The application is an independent Android project. Hardware behaviour depends on your firmware, ownership state and Android background restrictions. [Verification notes](docs/TESTING.md) distinguish host and simulated tests from tests that still need a physical pair.

[All screens](docs/SCREENS.md) · [Setup and troubleshooting](docs/SETUP.md) · [Build and sign](docs/BUILD.md) · [Acknowledgements](docs/THIRD-PARTY.md) · [GNU AGPL v3](LICENSE)
