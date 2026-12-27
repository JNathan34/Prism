# Verification and privacy

## What the automated tests exercise

Run the commands in [Build](BUILD.md). Android results are in `app/build/reports/tests/testDebugUnitTest/`. The test suite renders screenshots under `app/build/screens/`.

- **Launch and UI**. Robolectric launches the manifest activity with the real dependency graph, checks first-run controller and microphone state, opens the provider, glasses, transfer and WhatsApp pages, and exercises small, large, landscape and enlarged-text layouts. The runtime simulates Android 15. These are test renders.
- **Bluetooth**. Tests cover Android discovery, selecting a saved address when names collide, changing audio ports, turning Bluetooth off and clearing a quick shortcut. A simulated advertisement or headset cannot establish physical compatibility.
- **Listen on connect**. Service tests simulate Android 14, 15 and 16 with Robolectric. They check an explicit opt-in, a single matching headset, profile loss, stale ports, repeated signals, system restore, cancelled reminders, permission loss, notification actions and manual sessions ending on task removal. The connection policy tests simulate phone calls, microphone privacy, flapping links and bounded retries. Session tests use simulated audio, wake events and an offline voice to exercise a failed assistant turn, a WhatsApp prompt, disconnect and fresh start. They never open real Bluetooth or a microphone.
- **Offline English**. The optional Windows suite runs the app’s Kotlin detector, Silero endpoint detection and Kroko recogniser on generated 16 kHz speech with the matching desktop JNI build. It tests one-breath and paused commands, standalone wake, non-wake speech, strict “send it” parsing, local-only replies, timeout and the first request after 4 seconds to 30 minutes of simulated quiet. Run [Test-Wake.ps1](../scripts/Test-Wake.ps1). The fixtures are synthetic. They do not measure recognition rates in real conversations.
- **Voice**. A loopback server releases a sentence before the rest of a streamed response, exercising the fast speech path. Further tests cover word boundaries, device choice, port reuse, setup checks and confirmation for changing providers.
- **Local data**. Tests use synthetic accounts, a temporary key, fixture provider keys, locally signed test identity data and generated, password-protected Visor backups. They cover credential separation, sign-out, provider consent and valid, ambiguous, oversized, wrong-password and unencrypted transfers.
- **WhatsApp**. Test inputs include spoken commands, fake notifications, duplicate and expired confirmation attempts, account changes and changed conversations. The Go tests exercise request validation, local device state, logout and offline cleanup. With CGO enabled they create and reopen an isolated store using the production SQLite driver. They do not sign in to WhatsApp or send a message.
- **Installer**. Android Build Tools verify the package signature and zip alignment. Build scripts also check the expected native entry point. The 0.3.0 APK requests the same Android permissions as 0.2.0. The manifest restricts incoming Bluetooth events to a privileged system sender. There is no automated proof of real behaviour for the radio, headset firmware, Android speech provider, account sign-in, camera or network delivery.

## Prism 0.3.0 test run

The Android suite passed 104 tests, including the two optional speech tests. The [pairing page](images/bluetooth.png), [automatic setup](images/auto-setup.png), [waiting screen](images/auto-standby.png) and [listening screen](images/armed-fixture.png) were rendered under Robolectric. Device, model and session details are simulated. No S24 Ultra or Wayfarers were connected for this run.

Two Windows English voices at three speaking rates produced 336 synthetic clips. These samples help catch regressions. Real voices, Bluetooth compression, background noise and microphone placement can change the results.

| Speech test | Observation |
| --- | --- |
| 42 basic wake requests | All 42 produced the expected prompt or command. |
| 42 additional commands | 41 matched. One “WhatsApp Alex” became “what’s up Alex?” and the command parser requested clearer wording. |
| 138 ordinary negative clips | None triggered the detector. |
| 60 similar-sounding negative clips | 14 reached the transcription check. All were rejected before a question or follow-up prompt. |
| 54 local follow-ups | Only explicit “send it” clips parsed as send confirmations. No WhatsApp connection was used. |

In a separate diagnostic, the same recordings followed 12 seconds of simulated silence. Prism detected all 42 basic requests and understood 41. It understood 40 of the 42 additional commands and rejected all 198 non-wake examples before a question or prompt. A second test fed 30 minutes of accelerated low-level noise before the first spoken question. The recogniser returned the expected words. Repeatedly closing and reopening the detector also worked.

Another diagnostic used synthetic narrowband audio with added hiss. The detector heard 39 of 42 wake requests and 34 produced the full expected result. None of 138 ordinary negative clips triggered it. Prism rejected a distorted “send it” as unclear. Check the readback and repeat an unclear request. These figures do not predict speed or accuracy on the Wayfarers.

## On-device checks

Use a non-sensitive test phrase and only a consenting recipient. Record the Android / One UI version, glasses firmware, chosen provider and model, audio mode and network conditions. Do not share contact names, codes, user tokens, message text or backups in bug reports.

| Check | Expected result |
| --- | --- |
| Fresh install | No pairing, recording, provider sign-in or WhatsApp link starts automatically. |
| Bluetooth pairing | Test with a previously paired headset, then a new one. Check Android’s pair / dismiss prompt, duplicate names, missing Calls profile, revoked Nearby access and timeout. Forget in Prism must leave Android’s pairing intact. |
| Offline test | Turn off mobile data and Wi-Fi while leaving Bluetooth enabled. Use the one-minute check. Test the mic from a distance with the phone out of earshot. Verify a spoken test reply through the glasses and confirm that the session ends. |
| Hands-free | Disable the native wake phrase. Start in Prism and wait for the tone. Lock the screen. Test a question in one breath and a separate wake followed by a question. Test a similar non-wake phrase. Check mute, automatic timeout, “stop listening”, notification stop, an incoming call and a mid-session disconnect. |
| Listen on connect | Save the Wayfarers. Enable automatic listening with the glasses off. Check the waiting notification and verify that the microphone indicator is off. Lock the phone, connect, wait for the tone and ask a question. Disconnect mid-answer. Verify silence and mic release. Repeat after swiping Prism out of Recents. |
| Correct device | Connect an unrelated headset, including one with the same name. The phone and other headset must stay silent. Toggle the glasses’ Calls profile off and on. If Android hides the device address, automatic start must remain unavailable for that device. |
| Calls and privacy | Answer a call. Check that Prism yields the microphone, then returns after the call. Try the system microphone toggle. Pause, disconnect and reconnect. Verify the mic stays off until Resume. Turn off from the notification and verify no further starts on reconnection. |
| Interrupted turn | Disable internet, ask a question, restore internet and ask again. Verify the previous request is never sent automatically. Disconnect during a WhatsApp prompt. A reply or confirmation after reconnect must require a new command. |
| System restart | Restart the phone, unlock it and reconnect. If the connection reminder appears, the mic must stay off until you tap Resume listening. Reopen Hands-free if Samsung blocks the notification. Force-stop must require a manual restart. |
| WhatsApp by voice | Try one complete message, then say “Hey Meta, send a WhatsApp message” and follow both prompts. Check the readback before cancelling. Try expiry, interruption and a disconnected link. No model output or expired command should authorise sending. |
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

**Listen on connect** is an optional, ongoing foreground service. It waits with no audio capture while the saved call device is away. The app saves the target address and a local permission token. Automatic listening releases the mic and cancels the current voice session on disconnect or Pause. Turn off revokes this choice. Taking the glasses off may leave their call connection active. The Android microphone indicator and the notification show when the mic is in use.

**Hands-free** requires microphone access, visible voice notifications and either a manual start or a matching connection after opt-in. While waiting for “Hey Meta”, only the local keyword model runs on speech. A two-second rolling buffer holds samples in RAM so the first words after a trigger are available. Speech after detection is transcribed on the phone. The one-minute test gives a fixed local spoken response. During ordinary hands-free use, the assistant receives question text and up to five recent exchanges. Android speaks the reply with an offline English voice. Standard and Live recognition are disabled for the session. A local follow-up can take a name, message or confirmation, with a 12-second wait for speech. Unrecognised follow-ups stay local. An ambient voice or false trigger could still result in a question being transmitted. In a manual session Mute discards incoming samples while the session retains the audio route. End the session to release the microphone.

**Standard Talk** uses Android microphone routing, speech recognition and synthesis. Android's speech services can use the network. Prism prefers on-device recognition when available. Recognised questions and up to five recent Talk exchanges go to the approved model. Talk has no camera, automatic contact upload or model-operated message tools. Local WhatsApp and switching commands are handled ahead of general questions. If speech recognition mishears a command as a general question it may be sent as a question.

**Live** sends microphone audio to the chosen live provider after explicit start. It is a separate call path. A muted live connection sends silence. End the session to close the connection. Provider charges, storage and retention policies vary.

**Direct control** has a separate Visor-derived assistant, diary, settings, optional tools and media features. Its questions may include photos, audio, saved memories, system instructions, device actions and conversation context depending on settings. Review these before enabling integrations. Some inherited features may contact Meta for device information or other services you enable. Provider changes restrict automatic conversation context and day summaries. Review saved memories separately. A direct digital assistant's camera and stored media have different data handling from a Bluetooth voice session.

**Permissions**. The manifest includes features inherited from Visor such as optional location, local Wi-Fi, nearby discovery, contacts, notifications, phone calls, SMS, calendar and camera. Grant only the features you intend to use. Android notification access covers other apps too. Android Keystore protects assistant credentials. If protection is unavailable, Prism warns that settings may be temporary. The transfer screen uses the system file picker, requires an encrypted Visor backup and writes only one pairing to the identity store after review.

**Linked device**. Prism keeps the local device session in the app's private no-backup directory. The SQLite store contains keys and may include account metadata. Android's sandbox protects it. Treat the phone and this session like any linked computer. Automatic history download is disabled. Pairing and confirmed sends still involve the WhatsApp network. The library can receive account data during a connection. The linked session survives a restart until removed. Revoke it using Linked devices in WhatsApp. No separate message relay, Cody service or automation is required.
