# Verification and privacy

## What the automated tests exercise

Run the commands in [Build](BUILD.md). Android results are in `app/build/reports/tests/testDebugUnitTest/`. The test suite renders screenshots under `app/build/screens/`.

- **Launch and UI**. Robolectric launches the manifest activity with the real dependency graph, checks first-run controller and microphone state, opens the provider, glasses, transfer and WhatsApp pages, checks the access checklist, provider artwork, voice preferences and editable bottom buttons, and exercises small, large, landscape and enlarged-text layouts. The runtime simulates Android 15. These are test renders.
- **Bluetooth**. Tests cover Android discovery, identical headset names, changing audio ports, Bluetooth off and clearing a saved device. Audio uses the phone microphone and a Bluetooth media output. If the address is hidden, Prism requires one bonded, connected A2DP headset and one unambiguous media port. Tests check that standby leaves call mode, the communication device and audio focus untouched.
- **Listen on connect**. Service tests simulate Android 14, 15 and 16 with Robolectric. They check an explicit phone microphone opt-in, migration from a prior glasses-mic approval, a single matching headset, profile loss, stale ports, repeated signals, system restore, cancelled reminders, permission loss, notification actions and manual sessions ending on task removal. The connection policy tests simulate phone calls, microphone privacy, flapping links and bounded retries. Session tests use simulated audio, wake events and an offline voice to exercise a failed assistant turn, a WhatsApp prompt, disconnect and fresh start. They never open real Bluetooth or a microphone.
- **Offline English**. The optional Windows suite runs the app’s Kotlin detector, Silero endpoint detection and Kroko recogniser on generated 16 kHz speech with the matching desktop JNI build. It tests “Hey Jarvis”, “Hey Meta”, “Hey Prism”, “Hey Cody”, one-breath and paused commands, standalone wake, non-wake speech, strict “send it” parsing, local-only replies, clearing interrupted speech, timeout and the first request after 4 seconds to 30 minutes of simulated quiet. Run [Test-Wake.ps1](../scripts/Test-Wake.ps1). The fixtures are synthetic. They do not measure recognition rates in real conversations.
- **Voice**. PrismSpeechTest runs the packaged Supertonic 3 files with the matching Windows runtime. It checks six 44.1 kHz mono previews, speech preparation and level. Playback tests cover ordering and cancellation. A loopback server releases a sentence before the rest of a streamed response, exercising the fast speech path. Further tests cover word boundaries, device choice, port reuse, setup checks and confirmation for changing providers.
- **Glasses camera**. Host tests check explicit request matching, denied and missing-device cases, image conversion, orientation and metadata, a simulated one-photo turn, interrupted access, removal of image bytes and cancellation during disconnection. The actual voice transport builds the request. A local test implementation returns streamed text in place of the remote service. Android-only tests are documented in [Build](BUILD.md).
- **Local data**. Tests use synthetic accounts, a temporary key, fixture provider keys, locally signed test identity data and generated, password-protected Visor backups. They cover credential separation, sign-out, provider consent and valid, ambiguous, oversized, wrong-password and unencrypted transfers.
- **WhatsApp**. Test inputs include spoken commands, fake notifications, duplicate and expired confirmation attempts, account changes and changed conversations. The Go tests exercise request validation, local device state, logout and offline cleanup. With CGO enabled they create and reopen an isolated store using the production SQLite driver. They do not sign in to WhatsApp or send a message.
- **Installer**. Android Build Tools verify the package signature and zip alignment. Build scripts also check the expected native entry point. Prism uses RECEIVE_BOOT_COMPLETED to check whether to offer a resume notification after a restart. The receiver is disabled until opt-in. Boot never grants microphone access. The manifest restricts incoming Bluetooth events to a privileged system sender. There is no automated proof of real behaviour for the radio, headset firmware, Android speech provider, account sign-in, camera or network delivery.

## Prism 0.6.0 test run

The Windows host run passed all 198 app tests across 18 suites, including the optional speech tests. The Android instrumentation APK compiled. No real Google, Meta or ChatGPT account was used.

- **Phone Gemini** tests cover explicit app launch, missing launcher, persistent mode selection, leaving an incomplete key setup, stopping a previous listener, microphone access and support for receiving images.
- **Gemini in Prism** tests feed simulated wake events into the service, check a fresh image and streamed reply, and disconnect during a pending capture. A local fixture checks Google’s endpoint, model, headers and request body. Tests reject malformed images, revoke sharing during a reply and check that spoken errors never contain service text.
- **Photo review** tests check the second tap, Android chooser and direct share, loss of foreground, discard, camera revocation, expiry and temporary read-only access. An older ChatGPT approval never grants Google or manual preview access.
- **Device-only test** uses Meta’s mock glasses, a synthetic scene and a local response. The native camera session, share-provider byte stream and Gemini encoder test requires Android’s DataX library. It has not run on Windows.

The [Gemini home screen](images/gemini-phone.png), [Gemini options](images/gemini.png), [Prism voice home](images/active.png), [setup checklist](images/permissions.png), [wake phrase](images/wake.png), [hands-free screen](images/armed-fixture.png), [waiting screen](images/auto-standby.png), [camera settings](images/glasses-camera.png) and [voice picker](images/voices.png) were rendered under Robolectric. The accounts, routes and connection states in these screenshots are simulated.

### Speech and connection checks

Two Windows English voices at three rates generated 336 clips for the Meta preset and 240 for the new wake names. Some clips are reused with different selected names. A hit means the acoustic detector flagged a candidate. A prompt or question requires further local checks. A complete question does not measure the time to receive an answer.

| Input | Result from one desktop JNI run |
| --- | --- |
| Hey Jarvis | All 84 requests led to a prompt or question. The 12 “what am I looking at” examples retained the exact question. No activations in 156 unrelated or similar-sounding cases. |
| Hey Prism and Hey Cody | 12 of 12 accepted for each name. No activations in 36 negative cases for each. |
| First Jarvis camera request after standby | 24 of 24 one-breath questions and 24 of 24 with a separate wake and question. The test feeds up to 15 minutes of quiet samples. |
| Hey Meta | All 42 basic requests hit the detector and 40 produced the expected prompt or command. All 42 additional commands matched. |
| Negative controls | None of 138 ordinary clips woke the Meta detector. Of 60 closer matches, 14 reached local transcription and none passed it. |
| Follow-ups | Only explicit “send it” clips parsed as send confirmations across 54 local replies. There was no WhatsApp delivery. |
| Background noise | The first question was understood in four of four simulated steady-noise cases and 12 of 12 with isolated silent blocks. |

The six bundled neural voices also generate fresh speech during testing. The waveform changes on every run. The test reports exact recognition separately from detection. An assistant can miss the wake phrase or misunderstand the rest of a sentence. Keep the phone within earshot and try the one-minute offline check in the room where you plan to use it.

The service tests cover selecting a media route with the phone microphone, keeping the normal audio mode, waiting through a real call, reconnecting without duplicate listeners, losing permission, cancelling a blocked answer and clearing pending photos. Camera tests cover a stale frame, denied access, disconnection, oversized transfers and cancellation before or after the shutter. The mock provider checks one image and question with no action tools or earlier conversation.

### Android verification limits

During 0.5.0 development, an isolated ARM64 Android 13 runtime loaded Prism’s Android speech code, models and native library from a development APK. It detected a generated “Hey Jarvis” and transcribed “what am I looking at?” offline. The test supplied samples directly. The full software emulator repeatedly restarted its system services before instrumentation could run. The Android instrumentation APK compiled. The separate on-device camera test still needs a working Android environment.

No S24 Ultra or Wayfarers were connected. These tests cannot establish lock-screen reliability, Samsung audio routing, battery life, real speech latency, account access or photo capture on the glasses.

## Regression checks

Run the full suite with the Windows speech fixtures enabled. A normal build without these fixtures skips the desktop JNI checks. Run release lint separately. Verify the release certificate against the previous APK, check the version, permissions, alignment and archive contents, then rebuild the exact source ZIP with the [build instructions](BUILD.md). Check **Setup & permissions** and **Customise Prism** on a real phone as well.

## On-device checks

Use a non-sensitive test phrase and only a consenting recipient. Record the Android / One UI version, glasses firmware, chosen provider and model, audio mode and network conditions. Do not share contact names, codes, user tokens, message text or backups in bug reports.

| Check | Expected result |
| --- | --- |
| Upgrade | Install over 0.5.0. Check saved glasses, voice, names, account and automatic-listening preference. Confirm an existing ChatGPT camera link needs separate approval for Gemini. On 0.4.0 a glasses-mic grant must leave the phone mic off until a fresh opt-in. |
| Home | Check status, the main action and the four shortcuts with large text, landscape and a long name. Choose an assistant from Settings. |
| Phone Gemini | Start Prism hands-free, then select phone Gemini. Check Prism’s voice service stops. Reconnect, resume and reboot. Try Voice Match with the S24 locked and unlocked. Check which microphone responds and where replies play. |
| Manual photo | Select the preview option. Take and discard a harmless scene. Take a different picture and share with Gemini. Confirm only the reviewed picture reaches it. Test unavailable share support, revoked access, lock, disconnect and an expired preview. |
| Gemini in Prism | Use your own AI Studio key. Decline sharing, then allow it. Check a regular reply and two different scenes using a separate camera link. Confirm no phone camera permission appears. |
| Fresh install | No pairing, recording, provider sign-in or WhatsApp link starts automatically. |
| Personalisation | Set a glasses name, change colour, pin four assistants, reorder the buttons and edit reply instructions. Reopen Prism and check the saved configuration. Discard a later change. Restore the original buttons. |
| Voices | Preview all six voices. Try minimum and maximum speed. Assign separate voices to two assistants. Switch, interrupt an answer and disconnect mid-utterance. Verify nothing plays on phone speakers. |
| Bluetooth pairing | Test with a previously paired headset, then a new one. Check Android’s pair / dismiss prompt, duplicate names, missing media audio, revoked Nearby access and timeout. Forget in Prism must leave Android’s pairing intact. |
| Offline test | Turn off mobile data and Wi-Fi. Keep Bluetooth on. Stand near the phone. Use the one-minute check. Verify a spoken reply in the glasses, normal media volume, no phone call screen, and automatic mic release after the test. |
| Hands-free | Select “Hey Jarvis”. Check for a quiet standby with music still playing normally and no call volume slider. Lock the phone. Test a one-breath question and a separate wake followed by a question. Check a similar non-wake phrase, a custom name and the old name after changing it. Pause, resume and use “stop listening”. |
| Listen on connect | Save the Wayfarers. Enable automatic listening with the glasses off. Check the waiting notification and verify that the microphone indicator is off. Lock the phone, connect, wait for “Say Hey Jarvis” and ask a question near the phone. Disconnect mid-answer. Verify silence and mic release. Repeat after swiping Prism out of Recents. |
| Correct device | Connect a second headset with the same name. Neither the phone speaker nor the other headset should play a response. Toggle Media audio for the glasses off and on. With Calls off and Media audio on, Jarvis should still work. Check the single A2DP fallback and ensure ambiguous routes fail closed. |
| Calls and privacy | Answer a call. Check that Prism yields the microphone, then returns after the call. Try the system microphone toggle. Pause, disconnect and reconnect. Verify the mic stays off until Resume. Turn off from the notification and verify no further starts on reconnection. |
| Interrupted turn | Disable internet, ask a question, restore internet and ask again. Verify the previous request is never sent automatically. Disconnect during a WhatsApp prompt. A reply or confirmation after reconnect must require a new command. |
| System restart | Restart the phone, unlock it and reconnect. If the connection reminder appears, the mic must stay off until you tap Resume listening. Reopen Prism if Samsung blocks the notification. A saved, enabled monitor can resume during a visible launch. Pause and Turn off must survive this. Force-stop must require a manual restart. |
| WhatsApp by voice | Try one complete message, then say “Hey Jarvis, send a WhatsApp message” and follow both prompts. Check the readback before cancelling. Try expiry, interruption and a disconnected link. No model output or expired command should authorise sending. |
| Stock controls | Verify “Hey Meta”, the physical capture button, short video, import and WhatsApp in Meta AI before using Prism. |
| ChatGPT | Sign in through the browser, review sharing, verify that an available model is selected and check your account's usage. Sign out and verify new plan requests stop. |
| Meta AI | Choose Meta AI with the consumer app absent. Enter a Meta Model API key, review sharing and test a question. Verify this choice leaves the controller mode and phone assistant unchanged. |
| Glasses camera | Try “Hey Jarvis, what am I looking at?” before setup. Expect a useful explanation, no photo and no phone camera prompt. With separate approval, try an innocuous coloured object and change it before asking again. Verify a new view each time. Cover the phone camera to confirm the source. Disconnect during capture. Test denied permission and turning off the camera link. |
| Phone and glasses | In Talk, select Phone, then the Wayfarers. Confirm both use the phone mic and send replies only to the selected output. Disconnect the headset mid-turn. Talk should end. Automatic listening should wait for the same pair. |
| Voice controls | Try Mute, Interrupt, End session and the notification action. Lock and unlock. Start a call in another app to test interruption. Try the tile with a different headset. It should open a picker. |
| Switching | Configure two assistants. Say “Switch to Gemini”, cancel, then repeat and confirm. Check the next answer and verify past Talk context is absent. An unconfigured assistant should not replace the current one. |
| Standard vs Live | Use several short questions on a stable network. Record first-turn and warm-turn timings separately. Compare time to first audible sound with the in-app transcription-to-synthesis measurement. Check that Live discloses its provider and costs. |
| Official draft | Use your own number. Review and cancel in Prism. Next open a draft and confirm it still needs Send in WhatsApp. |
| Notification | Use one recent, reply-capable notification. Cancel first. Remove the notification before a second confirmation and verify that the stale reply does not go out. |
| Optional linked device | Verify the phone number and Linked devices entry. Try Cancel, expiration and an intentional text to your own test account. Check the recipient and delivery inside WhatsApp. Revoke the device. |
| Direct mode | Back up media first. Follow [setup](SETUP.md#optional-direct-control). Inspect the connection, test a short question, one visual question, camera, video, import and Return to Bluetooth. Re-check stock WhatsApp and camera. |

## Where data goes

**Phone Gemini** stops Prism’s listener and clears its automatic start grant. Google handles Voice Match, speech and account access independently. Prism can launch the installed app without extras. A standalone launcher and a JPEG receiver are checked separately. Settings in Google and Samsung determine whether a response plays in the glasses.

**Listen on connect** is an optional foreground service that keeps a notification visible. The app saves a target address and a local approval token. Connecting the saved media device starts local wake detection with the phone mic. Disconnecting or pausing releases the mic, cancels the session and clears its short conversation history. Turn off revokes this choice. Taking off the glasses can leave them connected. Upgrading from 0.4.0 needs one fresh opt-in because the microphone has changed.

**Hands-free** listens for the selected name locally. A two-second rolling buffer helps preserve the first words. After a hit, the beginning of the current utterance can be checked a second time in memory. General questions and up to five previous exchanges can go to the approved provider as text along with reply instructions. The one-minute test, clock, date and microphone check work locally. Supertonic 3 renders the English reply on the phone. A local follow-up can take a name, message or confirmation with a 12-second wait. Unrecognised follow-ups stay local. Nearby speech can trigger a question. Pause for privacy. For a manual session, Mute discards incoming samples. End that session to release the mic.

**Standard Talk** uses the phone microphone. English uses bundled speech models. Other languages may use networked Android speech services. The approved assistant receives recognised questions and up to five recent Talk exchanges. Local WhatsApp and switching commands have priority. A misheard command could become a general question. Talk has no model-operated messaging tools.

**Glasses camera** needs separate approval for the pair and a single recipient. In Bluetooth mode an explicit visual request for Gemini in Prism or ChatGPT opens a short [standalone camera session](https://github.com/meta/meta-wearables-dat-android/blob/main/plugins/mwdat-android/skills/camera-capture/SKILL.md). Prism resizes and re-encodes the JPEG without the original metadata. The question and photo travel separately from text history, without tools or a video stream. ChatGPT requests specify storage off. Google’s API policies apply to Gemini. Prism never imports this photo into its gallery. Turn the link off under Glasses camera.

**Manual preview** in phone Gemini mode captures on a tap and never calls the Gemini API. A second tap shares the JPEG with the resolved Gemini app or Android’s share panel. A private content provider serves one random URI with temporary read access for up to 90 seconds. The unshared preview expires in a minute or on pause, loss of access or discard. The receiving app controls its own copy.

**Live** sends phone microphone audio to the chosen live provider after manual start. A muted live connection sends silence. End the session to close the connection. Provider charges, storage and retention policies vary.

**Direct control** has a separate Visor-derived assistant, diary, settings, optional tools and media features. Its questions may include photos, audio, saved memories, system instructions, device actions and conversation context depending on settings. Review these before enabling integrations. Some inherited features may contact Meta for device information or other services you enable. Provider changes restrict automatic conversation context and day summaries. Review saved memories separately. A direct digital assistant's camera and stored media have different data handling from a Bluetooth voice session.

**Permissions** are managed from Setup & permissions. The manifest includes features inherited from Visor such as optional location, local Wi-Fi, nearby discovery, contacts, notifications, phone calls, SMS, calendar and camera. Grant only the features you intend to use. Android notification access covers other apps too. Android Keystore protects assistant credentials. If protection is unavailable, Prism warns that settings may be temporary. The transfer screen uses the system file picker, requires an encrypted Visor backup and writes only one pairing to the identity store after review.

**Linked device** stores the local session in the app's private no-backup directory. The SQLite store contains keys and may include account metadata. Android's sandbox protects it. Treat the phone and this session like any linked computer. Automatic history download is disabled. Pairing and confirmed sends still involve the WhatsApp network. The library can receive account data during a connection. The linked session survives a restart until removed. Revoke it using Linked devices in WhatsApp. No separate message relay, Cody service or automation is required.
