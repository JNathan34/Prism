# Prism 0.4.0 on the Galaxy S24 Ultra

**Already signed in and paired?** Install over your current Prism, open **Settings → Setup & permissions** and check your saved glasses. If auto-listening was off, tap **Enable auto-listening**. Keep the voice notification. If it was already on, check the status on the home screen.

With activated glasses, all you need for Bluetooth voice is Prism and your phone’s normal browser for ChatGPT sign-in. Keep your current phone assistant. There is no Visor installation, firmware change or shop.

## Pair the glasses

1. Open **Prism-0.4.0.apk** on the phone in My Files. Install it over the previous signed Prism to keep your settings. If Android asks for installer access, grant it only to the file manager you trust and remove that access afterwards. Respect device management and protection warnings.
2. Tap **Set up Prism** or **Continue setup**. In **Setup & permissions**, tap **Allow voice permissions**. Allow Nearby devices, Microphone and Notifications. Android may show separate system prompts. Optional permissions can stay off.
3. Tap **Find my glasses** or **Pair glasses**. Already paired with your phone? Put the glasses on and select them under **Connected for calls**. Keep your existing pairing.
4. For a new connection, place the powered glasses in the open charging case. Hold the button on the back for about five seconds until the light flashes blue. Tap **Search nearby**, select your pair, accept Android’s pairing request and put them on.
5. If you see **Waiting for call audio**, open **Bluetooth settings**. Tap the gear beside the glasses and enable **Calls** and **Audio**. In Prism, select the call device and continue setup.

Brand-new glasses may first need [Ray-Ban’s activation flow](https://www.ray-ban.com/usa/v/how-to-set-up-ray-ban-meta-glasses). Bluetooth voice works after activation without a Meta AI installation. Use the official app for its firmware management and the original media and WhatsApp integrations. **Forget in Prism** clears Prism’s preference and keeps the phone’s Bluetooth pairing.

## Say “Hey Meta” to ChatGPT

1. End other calls. If the built-in assistant also responds to “Hey Meta”, turn off its wake phrase in Meta’s settings. Prism cannot switch off the firmware listener.
2. Try **Test “Hey Meta” offline** from **Setup & permissions**. Wait for the ready tone. Say **“Hey Meta, can you hear me?”** Check the words and the spoken response. This one-minute check needs no account and cannot send messages. Stop the test before continuing.
3. Tap **ChatGPT → Sign in with ChatGPT**. Sign in on OpenAI’s page in the secure browser and approve sharing your plan if offered. Choose **Return to Prism** if needed. Review what the assistant receives and choose **Allow** if you agree. Wait for Prism to find a fast model.
4. Tap **Continue setup → Enable auto-listening**. This starts the ongoing voice notification. When you see **Say “Hey Meta”**, try locking your phone and asking **“Hey Meta, what’s the capital of France?”**
5. Use “Hey Meta” before each new question. You can also say it alone, wait for the prompt, then ask. Speak English. Say **“Hey Meta, stop listening”** to turn automatic listening off.

## Listen on connect

Your first approval lets Prism monitor one saved Bluetooth call device. While the service is running, you can lock the phone or swipe Prism out of Recents. Keep its notification. **Removing the glasses can leave Bluetooth connected and the microphone listening.** Pause or disconnect for privacy.

| When this happens | What to expect |
| --- | --- |
| The saved pair connects for calls | Prism opens that mic and plays a ready tone if enabled. There is no timer in automatic mode. |
| The pair disconnects | Recording and replies stop. Pending confirmations clear. The notification shows **Waiting for glasses**. The next connection starts a fresh conversation. |
| A call takes over or the system mutes recording | Prism yields the route and checks for availability again. |
| Your assistant needs attention | The microphone stays off until the connection and sharing approval are ready. Review **Settings → Account & model**. |
| You lose internet | Local recognition can still work. Ask your question again when the connection returns. |
| You tap **Pause** | The mic stays off across reconnections until you tap **Resume**. |
| You tap **Turn off** | Monitoring and reconnect reminders stop. Enable them again in **Setup & permissions**. |

**If it stays silent**, check **Calls** and **Connected for calls**. End other voice sessions. Disconnect other headsets and reselect your Wayfarers under **Glasses → Bluetooth pairing**. When Android hides an address, Prism checks the connected Bluetooth hands-free profile for a single matching route. If identification is still ambiguous, only a one-time session is available. Prism never chooses a microphone by name alone. Use **Retry** in the session or reconnect if call audio fails.

**After a reboot, app update or system stop**, look for **Glasses connected · Mic off** and tap **Resume listening**. [Android restricts background microphone starts](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start). A boot or Bluetooth broadcast cannot by itself start recording here. If there is no prompt or the app was force-stopped, open Prism once. A previously enabled, unpaused monitor can resume when Prism is visible. Check **Settings → Setup & permissions** if access has changed.

**Battery and audio** — Keeping a call mic open uses battery and may pause music. If Samsung suspends Prism, open **Setup & permissions → Background activity**, then **Battery → Unrestricted** in App info. You can also check [Samsung’s sleeping apps settings](https://www.samsung.com/us/support/answer/ANS10003442/). Menu names vary by One UI version.

## Choose a voice

Open **Voice and speed** on the home screen. Press play to preview a voice. Tap its name to use it. Adjust speaking speed from 80% to 125%. Turn on **Separate voice for ChatGPT** or the selected provider to give it its own sound. Turn that switch off to follow the shared default again.

Iris and Jasper have British voices. June, Hazel, Ellis and Max have American voices. English Hands-free and standard English Talk use these on-device AI voices. See **Voice model terms** in Prism for [Supertonic 3’s use restrictions](https://huggingface.co/Supertone/supertonic-3/blob/main/LICENSE). Live audio has separate provider voices.

## Make it yours

Tap the sliders at the top of the home screen or **Settings → Customise Prism**. Pick a colour, give your glasses a display name and choose whether to hear listening tones. Tap assistant names in order to pin four. If the active assistant is outside those four it temporarily takes the fourth spot. Add instructions such as “Keep it brief and use British English.” Tap **Save changes**.

Choose **Bottom buttons** to put Glasses, Gallery, WhatsApp, Chats, Talk, Assistants, Voice or Setup in any of the four positions. Tap a position and choose the feature. Selecting one already on the bar swaps positions. These changes save immediately. **Restore original buttons** brings back the default four. Features you remove from the bar stay in Settings.

## Assistants and billing

Tap a shortcut or **All assistants**. Select your account, enter a key if needed and tap **Save connection**. Use **Advanced settings** to select the model or language. Decide which assistants can receive your questions. You can return to the previous assistant if you leave setup unfinished.

- **ChatGPT** uses [OpenAI’s sign-in for open-source apps](https://developers.openai.com/siwc/token-sharing-open-source/sign-in). Eligible usage can share limits with Codex. The plan, models and allowance depend on OpenAI. Check [Usage](https://chatgpt.com/settings/usage) if denied or capped. Your ChatGPT conversations stay separate.
- **Meta AI** uses the [Meta Model API](https://dev.meta.ai/docs/authentication) with a developer key for Muse. Picking it keeps you in Prism. It provides no access to a consumer Meta AI account or the original glasses controller.
- **Gemini** uses a Google AI Studio key. **Claude** uses an Anthropic API key. **Grok** uses an xAI key. **OpenAI API**, **Groq** and **OpenRouter** each use their own keys. API charges are separate from consumer subscriptions.
- **Custom server** needs an OpenAI-compatible API base URL and model ID. Use HTTPS, which is required when sending a key. A local endpoint can require Android’s local network permission.

Enter keys only in the app’s account fields. **Get an API key** opens the provider’s own site. Never paste keys into chat, bug reports or the repository.

### Switch by voice

Ask **“Hey Meta, which assistant am I using?”** or **“Hey Meta, list my shortcuts.”** Say **“Hey Meta, switch to Gemini”** or **“Hey Meta, switch to assistant two.”** The numbers follow your home screen. Configure the target account and approve sharing first. Listen for the name and say **“Confirm switch”** or **“Cancel”** without another wake phrase. Respond promptly. Hands-free waits up to 12 seconds after speaking and the switch request expires after 25 seconds. A switch clears recent conversation context.

### Talk and Live

End auto-listening before starting another session. **Talk** lets you chat without saying the wake phrase. Select the glasses or choose **Phone** explicitly. English recognition runs locally. Other languages may use networked Android speech services. Standard Talk ends after 90 seconds idle or 15 minutes total. Response timing excludes recognition and headset playback delay.

**Live** streams microphone audio to supported models, including Gemini, OpenAI API and Grok. Choose the live model and voice in advanced settings. API charges may apply. Live does not execute local WhatsApp or assistant-switch commands.

For a timed alternative, open **Glasses → Hands-free → One-time session**. Choose a duration or **Start from Quick Settings**. The optional Talk tile can stop an active session, including auto-listening.

### What you share

Wake detection uses a short rolling buffer in phone memory. English speech recognition and voice rendering work offline. General questions, reply instructions and up to five recent exchanges go to the approved provider as text. Bluetooth Hands-free sends no camera feed. Live audio and optional direct-control features work differently. Anyone close enough to be heard could issue a command. Pause for private conversations.

## WhatsApp

For the stock integration, stop Prism’s session, turn Meta’s wake phrase back on and use the WhatsApp link in Meta AI. Prism cannot use Meta’s private account link. Choose one of the following for messages during a Prism session.

| Method | Setup | What happens |
| --- | --- | --- |
| Official draft | Install WhatsApp or WhatsApp Business. Allow contacts only for name lookup. | Use **WhatsApp** in Prism, review a recipient and text, then open the draft. Tap **Send** in WhatsApp. |
| Notification reply | Grant Android notification access only if comfortable. This permission can expose notifications from other apps. | With one matching reply-capable notification, say “Reply to Alex on WhatsApp saying I'm on my way.” Verify the readback and say “send it” or “cancel”. |
| Optional linked device | Use **WhatsApp → Link my WhatsApp** and review the warning. | Sends one-to-one text from your own linked number after confirmation. No separate server or Cody account is required. |

**The linked device is unofficial.** It uses [Whatsmeow](https://github.com/tulir/whatsmeow). A linked device can receive account data and act as you. [WhatsApp may restrict the use of unofficial clients](https://faq.whatsapp.com/378279804439436). Leave this option off if you want only the official app.

To opt in, enter your own full phone number starting with + and the country code. Request a code in Prism. In WhatsApp, open **Linked devices → Link a device → Link with phone number instead**. Enter only the code you requested yourself. Never give a code to another person. The library identifies the client as **Chrome (Android)**. Check the new entry yourself.

Open **Settings → Setup & permissions → Optional permissions** for Contacts or notification access. Allow Contacts only for name lookup. Save the full phone number with its country code for the most reliable match.

For a step-by-step message, say **“Hey Meta, send a WhatsApp message.”** Wait for the name prompt, then the message prompt. For a single request, try **“Hey Meta, WhatsApp Alex saying I'm on my way.”** If multiple contacts match, use the exact name or an international number. Listen to the recipient, number ending and message. Wait for the tone in Hands-free. Say **“send it”** only when correct. Hands-free waits up to 12 seconds for a reply after the readback, then cancels. No extra wake phrase is needed. The underlying voice draft expires after 45 seconds including playback time. For an unclear command, repeat it from the beginning with the wake phrase. An official-app or manually composed draft lasts two minutes. Confirmation is tied to its source, draft and destination. A model's answer cannot authorise a send. Check WhatsApp before repeating an uncertain send. An accepted send does not establish delivery.

Use **Unlink device** to ask WhatsApp to sign out. Also check **Linked devices** in WhatsApp and revoke the entry there if necessary. **Forget local session** removes only the local data. Revoke the entry before clearing Prism's data or uninstalling.

## Optional direct control

The physical capture button works independently of Prism’s Bluetooth voice. Bluetooth alone does not provide a camera feed, new media imports or the original Meta WhatsApp link. For the firmware assistant, turn off Prism listening and re-enable the stock wake phrase in Meta’s settings. Picking **Meta AI** in Prism only changes the model.

If you already have a password-protected Visor Android backup of your own working controller pairing, you can try direct control. [Visor documents a single active controller](https://github.com/macedonga/visor/blob/5a0525f2fbf21a1f806d998bfa961c0c296efa41/README.md#L182). The public source omits proprietary initial enrolment credentials. Direct control can disrupt another session and may require pairing again.

1. Finish imports and test your assistant first. Keep your existing recovery options. You can skip this entire section for Bluetooth voice.
2. Open **Glasses → Advanced device control → Import pairing backup**. Select the encrypted backup made with **Include keys and accounts**. Keep it and its passphrase private. Tap **Review pairing**, check the serial ending, then **Save pairing**. Prism keeps only the active glasses pairing. Your logins, other devices and provider keys stay as they are. Remove temporary copies of sensitive backups when finished.
3. Close competing controller sessions. Choose **Connect directly → Continue** and review the requested access. Check the connection before trying **Camera and live view** or **Photos and videos**. Follow local recording rules and respect people’s privacy.
4. To return, end active sessions, let imports finish and open **Settings → Glasses → Return to Bluetooth**. Review your hands-free setup. If you also use Meta AI, check its original pairing and WhatsApp link. Avoid a factory reset as a troubleshooting shortcut.
