# Prism for Android

Prism puts the glasses and your choice of assistant on one screen. It is a personal Android companion for Ray-Ban Meta Wayfarer Gen 2 (RW4012), designed for the Samsung Galaxy S24 Ultra. This independent fork of [Visor](https://github.com/macedonga/visor) uses [AGPL v3](LICENSE).

<img src="docs/images/active.png" alt="Prism ready for Hey Jarvis, with the phone mic and Wayfarer audio" width="248"> <img src="docs/images/permissions.png" alt="Voice permissions, glasses and account setup" width="248"> <img src="docs/images/voices.png" alt="Preview six on-device voices and set the speed" width="248">

Android app screens rendered under Robolectric. The connected example uses a simulated headset and account.

**[Set up your phone and glasses](docs/SETUP.md)** · [Build and verify](docs/BUILD.md) · [Privacy and hardware checks](docs/TESTING.md) · [Source and credits](docs/THIRD-PARTY.md)

## Put the glasses on and ask

**Updating an existing installation?** Install **Prism 0.5.0** over the old version and enable listening once in **Setup & permissions**. Your old choice covered the glasses microphone. This version uses the S24 microphone to avoid opening the Bluetooth call channel.

1. Set up voice permissions, select the glasses under **Connected for media** and keep them selected in Samsung’s **Media output**.
2. Try **Test “Hey Jarvis” offline**. Pick **ChatGPT → Sign in with ChatGPT** or choose a provider and enter its key. Review the sharing prompt.
3. Tap **Enable auto-listening** once. Keep the phone within earshot and say **“Hey Jarvis, can you hear me?”** or **“Hey Jarvis, what’s the capital of France?”**

Prism watches the saved Bluetooth media device and keeps the Android microphone notification. Disconnection stops the recorder. Reconnecting reopens it while monitoring runs. Taking the glasses off can leave them connected, so use **Pause** for privacy. Real calls take priority. Your default phone assistant stays the same. [Android background microphone restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) can require a tap after a restart or system stop.

## Make it yours

<img src="docs/images/customise.png" alt="Preview a colour, name and shortcuts" width="248"> <img src="docs/images/buttons.png" alt="Assign each of four bottom buttons" width="248"> <img src="docs/images/providers.png" alt="Assistant picker and account types" width="248">

- **Wake phrase** lets you select Jarvis, Meta, Prism or a custom English name. “Hey Meta” can also trigger the firmware assistant.
- **Customise Prism** controls the name, colour, listening tones, four assistant shortcuts, four bottom buttons and reply instructions.
- **Voice and speed** offers six on-device English AI voices, with optional settings per assistant. English Hands-free and standard Talk use offline speech recognition and synthesis. Approved questions go to your chosen model as text. Optional Live audio uses a provider connection.
- **All assistants** includes ChatGPT, Meta AI via the Meta Model API, Gemini, Claude, Grok, OpenAI API, Groq, OpenRouter and compatible servers. Configure an assistant before switching by voice. Say **“Hey Jarvis, switch to Gemini”**, check the name and say **“Confirm switch.”**
- [ChatGPT sign-in](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) uses the secure system browser and eligible shared plan usage. OpenAI controls the allowance and available models. Other providers use in-app API keys with their own billing. The [Meta Model API](https://dev.meta.ai/docs/authentication) needs a developer key.
- **Setup & permissions** keeps optional device and [WhatsApp access](docs/SETUP.md#whatsapp) separate from voice setup. The default messaging route opens a draft for review in WhatsApp. The linked-device option uses an unofficial client.

## Ask about what you see

In **Glasses → Glasses camera**, link an authorized camera and use ChatGPT. Say **“Hey Jarvis, what am I looking at?”** An explicit visual request sends one freshly encoded photo from the glasses with the question. The Bluetooth route uses Meta’s experimental [standalone photo capture](https://github.com/meta/meta-wearables-dat-android/blob/main/plugins/mwdat-android/skills/camera-capture/SKILL.md), without opening a video stream. No phone camera or gallery fallback. Ordinary Bluetooth audio can’t provide images.

- **Voice only** works with activated glasses and Prism alone. [Initial product activation](https://www.ray-ban.com/usa/v/how-to-set-up-ray-ban-meta-glasses) and firmware management may require Meta AI.
- **Glasses camera alongside Bluetooth** uses [Meta’s Android Device Access Toolkit](https://github.com/meta/meta-wearables-dat-android) with an existing Meta AI installation, Developer Mode and explicit permission in this test build. Leave the camera off if you prefer a voice-only setup.
- **[Direct control](docs/SETUP.md#optional-direct-control)** can use an existing encrypted Android controller pairing backup without another app. It can displace another controller. [Visor’s source](https://github.com/macedonga/visor#build-from-source) omits the credentials for initial owner enrolment. This APK contains none. Direct mode uses the glasses’ own wake settings and has separate history controls.

This is a personal ARM64 test release for Android 12 or newer, package `uk.plexpoint.prism`. Samsung media routing, locked-phone reconnection, voice quality, account sign-in, camera capture, direct control and message delivery still require [device checks](docs/TESTING.md). Prism is unaffiliated with Meta, Ray-Ban, WhatsApp and the model providers. Keep the source archive, licences and notices with any copy of the APK.
