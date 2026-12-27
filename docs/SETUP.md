# Prism 0.3.0 on the Galaxy S24 Ultra

**No Visor installation or backup is required for Bluetooth, “Hey Meta”, ChatGPT or WhatsApp.** Your phone recognises the phrase while you run a hands-free session. The glasses keep their original firmware.

**Already paired and signed in?** Open **Glasses → Hands-free → Listen on connect → Turn on**. Keep the ongoing notification. Wait for the ready tone each time the glasses connect. [How this works](#listen-on-connect)

## Pair the glasses

1. Copy **Prism-0.3.0.apk** to the phone and open it in My Files. Install over Prism 0.1.0 or 0.2.0 to keep your settings. Automatic listening is off until you turn it on. If prompted, grant temporary installer permission to that file manager and remove it afterwards. Respect device management and protection warnings. No root, factory reset or USB debugging is needed.
2. Choose **Pair glasses with Prism**. Allow Nearby devices. If the glasses already work with your phone, turn them on and select them under **Connected for calls**. Keep your existing pairing.
3. For a new connection, power on the glasses and put them in the open charging case. Hold the button on the back for about five seconds until the light flashes blue. Tap **Search nearby** if a scan is not running. Choose the glasses you recognise and accept Android’s pairing prompt. Take the glasses out and put them on.
4. If Prism says **Waiting for call audio**, open **Bluetooth settings**. On Samsung, tap the gear beside the glasses and enable **Calls** and **Audio**. Return to Prism and select their connected audio device. The Bluetooth call address can differ from the pairing address. If Android hides the address, disconnect any other Bluetooth headsets and select the glasses again after leaving the screen or granting permissions. This choice lasts one session.
5. Brand-new glasses may need [Ray-Ban’s initial setup in Meta AI](https://www.ray-ban.com/usa/v/how-to-set-up-ray-ban-meta-glasses). Keep Meta AI for updates, photo and video imports and its own WhatsApp integration. **Forget in Prism** clears your preference and one-tap shortcut without removing the phone’s Bluetooth pairing.

## Say “Hey Meta” to ChatGPT

1. Open **Glasses → Hands-free**. To avoid two replies, turn off Meta’s own wake phrase in Meta AI. Prism cannot change that setting for you. End any calls or other voice sessions.
2. For a first check, tap **Test “Hey Meta” offline**, grant microphone and notification permissions if prompted, then tap the test again. Wait for the ready tone. Say **“Hey Meta, can you hear me?”** Check the words on the screen and the spoken reply through your glasses. The one-minute test needs no account and cannot send a message. If prompted, install an offline English voice in Android’s text-to-speech settings.
3. Tap **ChatGPT → Sign in with ChatGPT**. Sign in on OpenAI’s page and approve plan sharing if offered. Switch back to Prism if the browser stays on a completion page. Review the sharing prompt and let the models load. Choose **Use on glasses**.
4. Return to **Glasses → Hands-free**. Choose **Listen on connect** for automatic use. Grant microphone and notification access if prompted, then select the row again and tap **Turn on**. For one manual session instead, select **30 min**, **1 hour** or **Until stopped** and tap **Start listening**.
5. Wait for the tone or the **Say “Hey Meta”** screen. Lock your phone. Try **“Hey Meta, what’s the capital of France?”** You can also say just **“Hey Meta”**, wait for the tone, then ask. Speak English. Use the phrase again for each new question. For messages, see [WhatsApp](#whatsapp) below.
6. To stop from the glasses, say **“Hey Meta, stop listening.”** This also turns off automatic listening. To return to the original assistant, stop Prism, choose **Meta AI** and switch the native wake phrase back on.

### Listen on connect

Prism starts a visible background service when you tap **Turn on**. You can put the phone away, lock it or swipe Prism out of Recents. Keep the voice notification. It tells you when the mic is active. You do not need to make Prism the phone’s default assistant.

| What you do | What Prism does |
| --- | --- |
| Connect the saved glasses | Waits for their Bluetooth call audio, opens the mic and plays a short ready tone. If they’re already connected, this happens immediately after setup. |
| Disconnect or switch off the glasses | Closes the mic, stops spoken replies, cancels pending voice confirmations and returns to **Waiting for glasses**. The mic stays off in standby. Each reconnection starts a fresh conversation. |
| Lose internet during a question | Reports the problem locally and returns to “Hey Meta”. No automatic retry. Ask again when the connection returns. |
| Answer a phone call | Yields the audio route and waits for the call to end before trying again. |
| Tap **Pause** | Releases the microphone and stays paused across disconnects. Tap **Resume** to allow listening again. |
| Tap **Turn off** in the notification or **Turn off auto-listening** in Prism | Stops the service, cancels automatic starts and disables connection reminders. Turn it on again from Hands-free when you want it. |

**Bluetooth connection is the trigger.** Taking the glasses off may leave them connected and listening. Pause or disconnect for privacy. Call audio consumes battery and may pause music. The automatic mode has no 30-minute cutoff. It applies only to Hands-free, never to Live audio. The Quick Settings Talk tile stops auto-listening if tapped while it is active.

**If the mic stays off**, check **Calls** in the Samsung Bluetooth settings, end other calls and make sure the glasses are selected under **Connected for calls**. If Android hides the Bluetooth address you must pick the glasses manually. Prism cannot safely match them by name. If the call audio keeps failing, use **Retry** in the session screen or reconnect.

**After Android stops Prism or the phone restarts**, the next recognised connection can show **Glasses connected · Mic off**. Tap **Resume listening** on that notification. [Android limits when background apps can start the microphone](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start). Prism does not start recording from a reboot or Bluetooth broadcast. If there is no prompt or you force-stopped the app, open Hands-free and turn the feature on again. If Samsung frequently suspends Prism, check **Settings → Battery → Background usage limits** and optionally add Prism to [Never sleeping apps](https://www.samsung.com/us/support/answer/ANS10003442/). Menu names vary by One UI version. This can increase battery use.

### What you share

Recognition runs on the phone. General question text and up to five recent exchanges go to the approved assistant. The keyword detector uses a short rolling audio buffer in memory. Recognition can make mistakes. Anyone near the glasses could speak a command. Mute or stop for private conversations. No camera input goes to the assistant in Hands-free.

### Quick Settings

Once ready, tap **Start from Quick Settings** in Hands-free. Add the Talk tile. Samsung may put it on the last panel or under Edit. After unlocking, tap the tile to start with the selected duration and the same Bluetooth device. Tap again to end. If the address is hidden or the device has changed, choose manually. **Add a Talk shortcut** on the Talk page changes the tile back to opening the picker with the microphone off.

### Standard Talk

Use **Talk to ChatGPT** to chat without a wake phrase. Choose the glasses or explicitly select **Phone** to try the assistant without a headset. Android speech services may use the network. Talk ends after 90 seconds idle or 15 minutes total. **Set up one-tap Talk** replaces any hands-free tile preference.

The time shown for a reply starts when transcription finishes and ends when Android begins synthesising the response. It excludes recognition time and the headset’s playback delay. Network and provider response times vary.

## Other assistants and billing

- **ChatGPT** uses [OpenAI's sign-in for open-source apps](https://developers.openai.com/siwc/token-sharing-open-source/sign-in). Check [Usage](https://chatgpt.com/settings/usage) if plan sharing is denied or capped. The plan can share limits with Codex. OpenAI decides which models and allowance are available. ChatGPT history and saved account context stay separate.
- **Gemini** accepts a Google AI Studio API key. **Open Gemini on Android** is a separate shortcut to Google's own app, which has [its own WhatsApp requirements](https://support.google.com/gemini/answer/15574928).
- **Claude** accepts an Anthropic API key. The app does not sign you in to your Claude web subscription.
- **OpenAI API**, **Grok**, **Groq** and **OpenRouter** use their respective provider keys. Keys and API calls can have separate costs. Never paste a key into chat, a bug report or your repository.
- **Custom server** needs the full API base URL and model ID. Use HTTPS. Avoid private content on an unencrypted network. An unauthenticated local endpoint may need Android's local network permission.
- **Live** is optional for supported providers, including Gemini and OpenAI API. Choose the live model and voice in advanced settings. Live streams microphone audio and incurs the provider's API charges. It has no WhatsApp or assistant-switch commands. End Live and select **Talk** for those.

In Hands-free, start with **“Hey Meta”**. In all three command modes, say **“Which assistant am I using?”** or **“Switch to Gemini.”** Wait for the prompt, then say **“Confirm switch”** within 25 seconds. The target must already have a usable model and permission. Say **“Cancel”** to stay where you are. Provider names can sound similar, so listen to the name before confirming. A provider change clears recent conversation context. Separately saved direct-assistant memories have their own settings.

## WhatsApp

For the stock integration, stop Prism’s session, turn Meta’s wake phrase back on and use the WhatsApp link in Meta AI. Prism cannot use Meta’s private account link. Choose one of the following for messages during a Prism session.

| Method | Setup | What happens |
| --- | --- | --- |
| Official draft | Install WhatsApp or WhatsApp Business. Allow contacts only for name lookup. | Use **WhatsApp** in Prism, review a recipient and text, then open the draft. Tap **Send** in WhatsApp. |
| Notification reply | Grant Android notification access only if comfortable. This permission can expose notifications from other apps. | With one matching reply-capable notification, say “Reply to Alex on WhatsApp saying I'm on my way.” Verify the readback and say “send it” or “cancel”. |
| Optional linked device | Use **WhatsApp → Link my WhatsApp** and review the warning. | Sends one-to-one text from your own linked number after confirmation. No separate server or Cody account is required. |

**The linked device is unofficial.** It uses [Whatsmeow](https://github.com/tulir/whatsmeow). A linked device can receive account data and act as you. [WhatsApp may restrict the use of unofficial clients](https://faq.whatsapp.com/378279804439436). Leave this option off if you want only the official app.

To opt in, enter your own full phone number starting with + and the country code. Request a code in Prism. In WhatsApp, open **Linked devices → Link a device → Link with phone number instead**. Enter only the code you requested yourself. Never give a code to another person. The library identifies the client as **Chrome (Android)**. Check the new entry yourself.

To dictate a contact name, open **WhatsApp → Use contact names** in Prism and allow Contacts. Save the full phone number with its country code for the most reliable match.

For a step-by-step message, say **“Hey Meta, send a WhatsApp message.”** Wait for the name prompt, then the message prompt. For a single request, try **“Hey Meta, WhatsApp Alex saying I'm on my way.”** If multiple contacts match, use the exact name or an international number. Listen to the recipient, number ending and message. Wait for the tone in Hands-free. Say **“send it”** only when correct. Hands-free waits up to 12 seconds for a reply after the readback, then cancels. No extra wake phrase is needed. The underlying voice draft expires after 45 seconds including playback time. For an unclear command, repeat it from the beginning with the wake phrase. An official-app or manually composed draft lasts two minutes. Confirmation is tied to its source, draft and destination. A model's answer cannot authorise a send. Check WhatsApp before repeating an uncertain send. An accepted send does not establish delivery.

Use **Unlink device** to ask WhatsApp to sign out. Also check **Linked devices** in WhatsApp and revoke the entry there if necessary. **Forget local session** removes only the local data. Revoke the entry before clearing Prism's data or uninstalling.

## Optional direct control

Use this section only for experimental camera access and hardware control inside Prism. The Bluetooth hands-free setup above does not require it. [Visor documents one active controller](https://github.com/macedonga/visor/blob/5a0525f2fbf21a1f806d998bfa961c0c296efa41/README.md#L182). Switching may require reconnecting or re-pairing. A first-time Meta sign-in for direct pairing is unavailable in this build. Prism cannot guarantee every stock feature while acting as controller.

1. Import pending media in Meta AI first. Record which account manages the glasses. Keep the official app for firmware and recovery. Set up and test the assistant in Prism before switching.
2. If you already have a working pairing in the [published Visor Android app](https://github.com/macedonga/visor/releases/latest), select your Wayfarers there. Otherwise read its setup requirements and decide whether changing the pairing is worth it. Stop if you cannot risk disrupting the current pairing or losing unimported media.
3. In Visor, open **Back up and restore**, turn on **Include keys and accounts**, then make a password-protected backup to a private local folder. This file may contain sensitive credentials. Keep the password and file private. Disconnect Visor before proceeding.
4. In Prism, choose **Glasses → Advanced device control → Use a Visor pairing**. Choose your encrypted backup, enter its passphrase and review the serial ending. **Save pairing** only when the selected glasses are yours. Prism saves the active glasses pairing, omitting account logins, other devices and provider keys. This does not yet switch the controller. Remove the temporary file and empty its recycle bin when finished with it.
5. Close competing glasses connections. Choose **Switch to Prism**, confirm and grant Nearby devices. Wait for the direct connection. Check that the assistant is enabled. Try a short “Hey Meta” question before testing visual questions or recording. Firmware, language and voice settings affect behaviour. Use the physical capture button and the gallery of the app in control. Respect other people's privacy.
6. To return, end live sessions, let imports finish and select **Meta AI** on Prism's home screen. Reconnect in Meta AI if prompted. Use its WhatsApp settings to verify the original link. It may need to be linked again.

If direct control fails, return to Bluetooth pairing and use Hands-free or Talk. Do not reset the glasses as a first troubleshooting step.
