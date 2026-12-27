# Prism for Android

Prism puts the glasses and your choice of assistant on one screen. It is a personal Android companion for Ray-Ban Meta Wayfarer Gen 2 (RW4012), designed for the Samsung Galaxy S24 Ultra. This independent fork of [Visor](https://github.com/macedonga/visor) uses [AGPL v3](LICENSE).

<img src="docs/images/active.png" alt="Prism home with ChatGPT listening on the Wayfarers" width="248"> <img src="docs/images/permissions.png" alt="Voice permissions, glasses and account setup" width="248"> <img src="docs/images/voices.png" alt="Preview six on-device voices and set the speed" width="248">

Android app screens rendered under Robolectric. The connected example uses a simulated headset and account.

**[Set up your phone and glasses](docs/SETUP.md)** · [Build and verify](docs/BUILD.md) · [Privacy and hardware checks](docs/TESTING.md) · [Source and credits](docs/THIRD-PARTY.md)

## Put the glasses on and ask

1. Install **Prism 0.4.0** and tap **Set up Prism**. Allow Nearby devices, Microphone and Notifications. Choose **Find my glasses** and select your Wayfarers under **Connected for calls**. Prism can also search and pair through Android.
2. Use **Test “Hey Meta” offline** to check the microphone and the voice. Pick **ChatGPT → Sign in with ChatGPT** or choose a provider and enter its API key. Review what will be shared.
3. Tap **Continue setup → Enable auto-listening** once. Wait for the ready tone and say **“Hey Meta, what’s the capital of France?”** If the stock assistant also answers, disable its wake phrase.

Prism keeps a visible notification and watches the saved Bluetooth call device. The recorder stops when the glasses disconnect and starts again on reconnection while monitoring is running. Your phone assistant stays as it is. Taking the glasses off may leave them connected. Use **Pause** for privacy. [Android limits background microphone starts](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start), so after a restart or a system stop you may need **Resume listening** or to reopen Prism.

## Make it yours

<img src="docs/images/customise.png" alt="Preview a colour, name and shortcuts" width="248"> <img src="docs/images/buttons.png" alt="Assign each of four bottom buttons" width="248"> <img src="docs/images/providers.png" alt="Assistant picker and account types" width="248">

- **Customise Prism** controls the name, colour, listening tones, four assistant shortcuts, four bottom buttons and reply instructions.
- **Voice and speed** offers six on-device English AI voices, with optional settings per assistant. English Hands-free and standard Talk use offline speech recognition and synthesis. Approved questions go to your chosen model as text. Optional Live audio uses a provider connection.
- **All assistants** includes ChatGPT, Meta AI via the Meta Model API, Gemini, Claude, Grok, OpenAI API, Groq, OpenRouter and compatible servers. Configure an assistant before switching by voice. Say **“Hey Meta, switch to Gemini”**, check the name and say **“Confirm switch.”**
- [ChatGPT sign-in](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) uses the secure system browser and eligible shared plan usage. OpenAI controls the allowance and available models. Other providers use in-app API keys with their own billing. The [Meta Model API](https://dev.meta.ai/docs/authentication) needs a developer key.
- **Setup & permissions** keeps optional device and [WhatsApp access](docs/SETUP.md#whatsapp) separate from voice setup. The default messaging route opens a draft for review in WhatsApp. The linked-device option uses an unofficial client.

## What the Bluetooth connection can do

Prism uses the glasses as a headset and runs “Hey Meta” on the phone. Already activated glasses need no Visor or Meta AI installation for this connection. [Initial product activation](https://www.ray-ban.com/usa/v/how-to-set-up-ray-ban-meta-glasses) and firmware management may still require Meta AI. Listening keeps the call audio path open, uses battery and can interrupt media. The physical capture button is unchanged. Plain Bluetooth provides no camera feed, media import or access to the stock WhatsApp link.

[Optional direct control](docs/SETUP.md#optional-direct-control) can use an existing encrypted Android pairing backup to access the Visor camera, gallery and device features. It can displace another controller. This build includes no proprietary Meta enrolment credentials. Picking Meta AI in the assistant list changes the model within Prism. The firmware and original wake handler stay on the glasses.

This is a personal ARM64 test release for Android 12 or newer, package `uk.plexpoint.prism`. Real call audio, locked-phone reconnection, voice quality, account sign-in, direct control and message delivery still require [device checks](docs/TESTING.md). Prism is unaffiliated with Meta, Ray-Ban, WhatsApp and the model providers. Keep the source archive, licences and notices with any copy of the APK.
