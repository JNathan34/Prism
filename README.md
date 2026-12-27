# Prism for Android

Prism is a personal Android companion for Ray-Ban Meta smart glasses. It is designed around the Samsung Galaxy S24 Ultra and Wayfarer Gen 2 (RW4012). It is an independent, modified build of [Visor](https://github.com/macedonga/visor), licensed under [GNU AGPL v3](LICENSE).

<img src="docs/images/launch.png" alt="Prism home with Meta AI selected" width="255"> <img src="docs/images/providers.png" alt="Choose an assistant" width="255"> <img src="docs/images/glasses.png" alt="Glasses controller options" width="255">

These screens come from launching the Android app with simulated display metrics. They don't demonstrate a radio connection or an account sign-in.

**[Set up your phone and glasses](docs/SETUP.md)** · [Build and verify](docs/BUILD.md) · [Privacy and hardware checks](docs/TESTING.md) · [Source and credits](docs/THIRD-PARTY.md)

## Choose how you want to use the glasses

| Setting | Who hears “Hey Meta” | What to use it for |
| --- | --- | --- |
| Meta AI, the default | Meta AI | The existing pairing, WhatsApp link, capture, imports and firmware updates |
| Another assistant in Talk | Meta AI | Keep the above setup and start a conversation over Bluetooth from Prism or its Quick Settings tile |
| Prism direct control, experimental | The selected Prism assistant on compatible firmware | Hands-free questions, visual questions, direct capture and the Prism gallery using a transferred pairing |

The [glasses accept one controller session at a time](https://github.com/macedonga/visor/blob/5a0525f2fbf21a1f806d998bfa961c0c296efa41/README.md#L182). A Bluetooth voice session uses Android's call audio route. It does not replace the stock wake word. Direct control uses the Visor connection and can displace Meta AI. A handoff may require pairing again. Finish imports before changing controllers. There is no firmware patch.

The supplied APK contains no Meta app credentials. For direct control, the optional local import reads the active pairing of your own encrypted Visor Android backup. It does not import your account logins. No backup is needed for ordinary Talk.

## Voice and messaging

- Choose ChatGPT, Gemini, Claude, OpenAI API, Grok, Groq, OpenRouter or your own OpenAI-compatible server. Prism stores separate provider settings. Use **All assistants** to see them.
- **Sign in with ChatGPT** requests permission for eligible plan usage. Account eligibility, model availability and limits come from OpenAI. This does not open ChatGPT history or guarantee a separate Codex allowance. Live API calls use separate keys and may cost money.
- **Talk** uses Android speech recognition and speech synthesis. It can start reading a sentence while the rest arrives. Say “Switch to Gemini” followed by “Confirm switch” to use an already configured assistant. An assistant change starts a new context for recent exchanges.
- **Live** streams two-way audio with supported API models. A Live call does not execute local commands. Talk and Live are foreground microphone sessions that start only with user action.
- **WhatsApp** starts with the official app draft flow. Reply to a matching notification with optional notification access. An optional, unofficial linked device can send confirmed one-to-one texts from your number. See the [account warning](docs/SETUP.md#whatsapp) first.

## Status

This is a signed, personal test release for ARM64. Bluetooth audio, real-time latency, provider sign-ins, firmware behaviour, direct imports and WhatsApp delivery still require a real phone and accounts. The [verification guide](docs/TESTING.md) separates local tests from those checks. The Android package is `uk.plexpoint.prism`. It can coexist with the official Meta AI app and the upstream Visor package.

Prism is unaffiliated with Meta, Ray-Ban, WhatsApp and the AI providers. The software comes without warranty. Keep the source archive and notices with any copy of the APK.
