# Verification and privacy

## What the automated tests exercise

Run the commands in [Build](BUILD.md). Android results are in `app/build/reports/tests/testDebugUnitTest/`. The test suite renders screenshots under `app/build/screens/`.

- **Launch and UI**. Robolectric launches the manifest activity with the real dependency graph, checks first-run controller and microphone state, opens the provider, glasses, transfer and WhatsApp pages, and exercises small, large, landscape and enlarged-text layouts. The runtime simulates Android 15. These are test renders.
- **Voice**. A loopback server releases a sentence before the rest of a streamed response, exercising the fast speech path. Further tests cover word boundaries, device choice, port reuse, setup checks and confirmation for changing providers.
- **Local data**. Tests use synthetic accounts, a temporary key, fixture provider keys, locally signed test identity data and generated, password-protected Visor backups. They cover credential separation, sign-out, provider consent and valid, ambiguous, oversized, wrong-password and unencrypted transfers.
- **WhatsApp**. Test inputs include spoken commands, fake notifications, duplicate and expired confirmation attempts, account changes and changed conversations. The Go tests exercise request validation, local device state, logout and offline cleanup. With CGO enabled they create and reopen an isolated store using the production SQLite driver. They do not sign in to WhatsApp or send a message.
- **Installer**. Android Build Tools verify the package signature and zip alignment. Build scripts also check the expected native entry point. There is no automated proof of real behaviour for the radio, headset firmware, Android speech provider, account sign-in, camera or network delivery.

## On-device checks

Use a non-sensitive test phrase and only a consenting recipient. Record the Android / One UI version, glasses firmware, chosen provider and model, audio mode and network conditions. Do not share contact names, codes, user tokens, message text or backups in bug reports.

| Check | Expected result |
| --- | --- |
| Fresh install | No pairing, recording, provider sign-in or WhatsApp link starts automatically. |
| Stock controls | Verify “Hey Meta”, the physical capture button, short video, import and WhatsApp in Meta AI before using Prism. |
| ChatGPT | Sign in in the browser, review sharing, verify that an available model is selected and check your account's usage. Sign out and verify new plan requests stop. |
| Phone and glasses | Try Phone first, then select the Wayfarers. Confirm both the microphone and playback use the intended device. Disconnect the headset mid-turn. The session should end. |
| Voice controls | Try Mute, Interrupt, End session and the notification action. Lock and unlock. Start a call in another app to test interruption. Try the tile with a different headset. It should open a picker. |
| Switching | Configure two assistants. Say “Switch to Gemini”, cancel, then repeat and confirm. Check the next answer and verify past Talk context is absent. An unconfigured assistant should not replace the current one. |
| Standard vs Live | Use several short questions on a stable network. Record first-turn and warm-turn timings separately. Compare time to first audible sound with the in-app transcription-to-synthesis measurement. Check that Live discloses its provider and costs. |
| Official draft | Use your own number. Review and cancel in Prism. Next open a draft and confirm it still needs Send in WhatsApp. |
| Notification | Use one recent, reply-capable notification. Cancel first. Remove the notification before a second confirmation and verify that the stale reply does not go out. |
| Optional linked device | Verify the phone number and Linked devices entry. Try Cancel, expiration and an intentional text to your own test account. Check the recipient and delivery inside WhatsApp. Revoke the device. |
| Direct mode | Back up media first. Follow [setup](SETUP.md#optional-direct-control). Inspect the connection, test a short question, one visual question, camera, video, import and return to Meta AI. Re-check stock WhatsApp and camera. |

## Where data goes

**Standard Talk** uses Android microphone routing, speech recognition and synthesis. Android's speech services can use the network. Prism prefers on-device recognition when available. Recognised questions and up to five recent Talk exchanges go to the approved model. Talk has no camera, automatic contact upload or model-operated message tools. Local WhatsApp and switching commands are handled ahead of general questions. If speech recognition mishears a command as a general question it may be sent as a question.

**Live** sends microphone audio to the chosen live provider after explicit start. It is a separate call path. A muted live connection sends silence. End the session to close the connection. Provider charges, storage and retention policies vary.

**Direct control** has a separate Visor-derived assistant, diary, settings, optional tools and media features. Its questions may include photos, audio, saved memories, system instructions, device actions and conversation context depending on settings. Review these before enabling integrations. Some inherited features may contact Meta for device information or other services you enable. Provider changes restrict automatic conversation context and day summaries. Review saved memories separately. A direct digital assistant's camera and stored media have different data handling from a Bluetooth voice session.

**Permissions**. The manifest includes features inherited from Visor such as optional location, local Wi-Fi, nearby discovery, contacts, notifications, phone calls, SMS, calendar and camera. Grant only the features you intend to use. Android notification access covers other apps too. Android Keystore protects assistant credentials. If protection is unavailable, Prism warns that settings may be temporary. The transfer screen uses the system file picker, requires an encrypted Visor backup and writes only one pairing to the identity store after review.

**Linked device**. Prism keeps the local device session in the app's private no-backup directory. The SQLite store contains keys and may include account metadata. Android's sandbox protects it. Treat the phone and this session like any linked computer. Automatic history download is disabled. Pairing and confirmed sends still involve the WhatsApp network. The library can receive account data during a connection. The linked session survives a restart until removed. Revoke it using Linked devices in WhatsApp. No separate message relay, Cody service or automation is required.
