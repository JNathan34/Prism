# Prism for Android

A personal companion for Ray-Ban Meta Wayfarer Gen 2 (RW4012) on the Samsung Galaxy S24 Ultra. Home shows the glasses, their connection and one next action. Choose your assistant in **Settings → Assistant**.

**[Download the latest signed APK](https://github.com/JNathan34/Prism/releases/latest)** · [Set up Prism](docs/SETUP.md) · [Build](docs/BUILD.md) · [Tests and privacy](docs/TESTING.md) · [Credits](docs/THIRD-PARTY.md)

<img src="docs/images/gemini-phone.png" alt="Prism home with connected Wayfarers and the phone’s Hey Google wake phrase" width="248"> <img src="docs/images/settings.png" alt="Settings with assistant and glasses options" width="248"> <img src="docs/images/gemini.png" alt="Choices for the existing Gemini app or API access" width="248">

Android screens rendered with simulated connections. This personal test build needs Android 12 or later and an ARM64 device. Install 0.6.0 over a signed Prism installation to keep your settings.

## Use Gemini

| If you want to… | Choose | How it works |
| --- | --- | --- |
| Use the account already signed in on your phone | **Gemini → Use phone Gemini** | Say **“Hey Google”** near your S24 with Voice Match enabled. Select the glasses in Samsung’s **Media output**. Google handles the voice session. Prism stops its listener and needs no API key. |
| Ask about what you see without touching the phone | **Gemini → Set up with an API key** | Use a [Google AI Studio key](https://aistudio.google.com/apikey), allow question sharing and enable auto-listening. Link the [glasses camera](docs/SETUP.md#glasses-camera), then say **“Hey Jarvis, what am I looking at?”** API charges may apply. |

Prism leaves your phone’s default assistant alone. Google’s [headphone controls](https://support.google.com/gemini/answer/15456140?hl=en) depend on the accessory. A Google account can’t install Gemini on these frames or replace their built-in wake phrase. [The glasses firmware controls the indicator](https://github.com/facebook/meta-wearables-dat-ios/discussions/170).

## Camera access

Bluetooth media carries sound. In this build the camera link needs Meta AI, Developer Mode and approval for the same glasses through [Meta’s Android toolkit](https://github.com/meta/meta-wearables-dat-android). With activated glasses, basic Bluetooth voice works without this link.

- **Gemini in Prism and ChatGPT** each require their own approval. An explicit visual question sends one fresh glasses photo with that question. Prism skips the phone camera, gallery, previous images and conversation history.
- **Phone Gemini** lets you take and review a photo through the approved camera link. Tap **Share with Gemini** if available, or choose a recipient in Android’s share panel. Ask your question in the receiving app.
- **[Direct control](docs/SETUP.md#optional-direct-control)** can use an existing encrypted controller pairing backup. It may displace the other controller. [Visor’s public source](https://github.com/macedonga/visor#build-from-source) omits the initial enrolment credentials. This APK contains none.

## Make it yours

<img src="docs/images/active.png" alt="Listening for Hey Jarvis" width="248"> <img src="docs/images/customise.png" alt="Custom colours, name and controls" width="248"> <img src="docs/images/buttons.png" alt="Choose the four bottom buttons" width="248">

- **Setup & permissions** walks through Bluetooth first. **All permissions** keeps optional access together.
- **Hands-free** listens for the wake phrase on the phone while the saved headset is connected. Prism uses media playback and leaves call audio alone. Pause from Home or the notification. Removing the glasses may leave Bluetooth connected. Android may require a tap after reboot.
- **Customise Prism** changes the colour, glasses name and four bottom buttons. Add **Camera** for quick access. With Prism voice you can also change the wake name, preview six voices and switch assistants by voice.
- **Assistant** includes [ChatGPT sign-in](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) for eligible plans, Gemini, [Meta’s model API](https://dev.meta.ai/docs/authentication), Claude, Grok, OpenAI API, Groq, OpenRouter and compatible servers.
- **[WhatsApp](docs/SETUP.md#whatsapp)** opens a draft for review by default. The linked-device option uses an unofficial client.

Samsung audio routing, real account requests, background reliability and physical capture still need [handset checks](docs/TESTING.md#on-device-checks).

Prism is an independent [AGPL v3](LICENSE) fork of [Visor](https://github.com/macedonga/visor). It is unaffiliated with Meta, Ray-Ban, WhatsApp and the model providers. Keep the matching source archive, licences and notices with any copy of the APK. The package ID is `uk.plexpoint.prism`.
