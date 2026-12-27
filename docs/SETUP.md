# Prism 0.6.0 on the Galaxy S24 Ultra

**Already using Gemini on your phone?** Open **Settings → Assistant → Gemini → Use phone Gemini**. Keep your existing Google account and Voice Match. Choose the Wayfarers in Samsung’s **Media output** and say **“Hey Google”** near the phone.

**Want to ask about your view by voice?** Use [Gemini in Prism](#gemini-in-prism) or [ChatGPT](#say-hey-jarvis-to-chatgpt) with an authorised glasses camera. Voice-only setup works on activated glasses without that camera link.

## Pair the glasses

1. Install **Prism-0.6.0.apk** over your signed Prism to keep your settings. Open Prism once after updating. If you were already using 0.5.0, check the existing connection before pairing again.
2. On Home, tap **Set up Prism**, **Link glasses** or **Continue setup**. You can also open **Settings → Setup & permissions**. Allow **Nearby devices** for Bluetooth. The microphone stays off.
3. Tap **Find my glasses**. If the glasses are already paired, put them on and select them under **Connected for media**. Keep your existing pairing.
4. For a new pairing, put the powered glasses in the open charging case. Hold the button on the back for about five seconds until the light flashes blue. Tap **Search nearby**, select the pair, accept Android’s request and put the glasses on.
5. In **Settings → Connections → Bluetooth**, tap the gear beside the glasses and enable **Audio**. From Samsung’s quick panel, choose **Media output** and select the glasses alone. Use Media volume for replies. Keep the Calls setting as you prefer for real calls.

Brand-new glasses may need [Ray-Ban’s activation flow](https://www.ray-ban.com/usa/v/how-to-set-up-ray-ban-meta-glasses) first. **Forget in Prism** clears Prism’s preference and automatic listening approval and keeps the phone’s Bluetooth pairing.

## Phone Gemini

1. Tap the gear on Home, then **Assistant → Gemini → Use phone Gemini**. This ends any Prism voice session and switches off Prism auto-listening. Prism keeps your other saved accounts.
2. On the S24, keep Gemini as your Google assistant and **Hey Google & Voice Match** enabled. Select your glasses in **Media output**. If the phone is locked, Google may require you to unlock it.
3. Say **“Hey Google, what’s the weather?”** near the S24. Your existing Gemini app handles listening, account access and replies. **Open Gemini** launches the installed app. If there’s no separate launcher, use **Gemini settings** to check your phone’s assistant.
4. For a picture, see [Glasses camera](#glasses-camera). This option needs you to review and share the photo yourself.

No Prism microphone access, API key or second Google sign-in is needed for this option. Google controls [Bluetooth voice and supported accessory features](https://support.google.com/gemini/answer/15456140?hl=en). Pairing through Prism lets it show the saved connection. It cannot install Gemini on the frames or move Voice Match onto them. The [glasses firmware controls the light](https://github.com/facebook/meta-wearables-dat-ios/discussions/170).

## Gemini in Prism

Choose this option for spoken questions about what you see. Google AI Studio uses separate [API keys](https://ai.google.dev/gemini-api/docs/api-key) and [pricing](https://ai.google.dev/gemini-api/docs/pricing). The Gemini app and its chat history stay separate.

1. Open **Settings → Assistant → Gemini → Set up with an API key**. If you have already saved one, choose **Use Gemini in Prism** or **Manage Gemini key**.
2. **Open Google AI Studio** takes you to Google. Create or choose your own key. Paste it into Prism’s **API key** field and tap **Save connection**. Prism uses [Gemini 3.5 Flash-Lite](https://ai.google.dev/gemini-api/docs/models/gemini-3.5-flash-lite) by default. Existing model choices stay saved.
3. Review what goes to Google. **Not now** leaves sharing off. You can return to **Review sharing permission** later. Saving a key doesn’t test it or send a photo.
4. Tap **Continue setup**, or open **Settings → Hands-free**. Select your glasses if needed, allow the phone microphone and notifications, and tap **Enable auto-listening**. Say **“Hey Jarvis, can you hear me?”** near your phone. This short check works offline. Try a general question to check Google access.
5. Link [Glasses camera](#glasses-camera) separately for Gemini. Say **“Hey Jarvis, what am I looking at?”** One fresh photo goes with this question.

## Say “Hey Jarvis” to ChatGPT

1. Open **Settings → Assistant → ChatGPT → Sign in with ChatGPT**. Approve eligible plan sharing in the browser, then return to Prism and review question sharing.
2. Choose **Continue setup**. Allow the phone mic and notifications. Try **Test “Hey Jarvis” offline** with the glasses connected or go straight to **Enable auto-listening**.
3. Say **“Hey Jarvis, tell me an interesting fact.”** Say the name before each new question. You can speak in one breath or pause for the tone.
4. To change the name, use **Settings → Wake phrase**. Choose **Hey Jarvis**, **Hey Meta**, **Hey Prism** or a custom English name. “Hey Meta” can trigger the glasses’ own assistant at the same time.

## Listen on connect

For **Gemini in Prism**, **ChatGPT** and other Prism assistants, you can lock the phone or swipe Prism out of Recents. Keep the voice notification enabled. The phone listens for the phrase locally while the saved pair is connected for media. **Taking the glasses off can leave Bluetooth connected and the phone mic listening.** Pause or disconnect for privacy.

| When this happens | What to expect |
| --- | --- |
| The saved glasses connect for media | Prism checks the connection and starts local wake detection on the phone. Idle listening takes no audio focus. |
| The pair disconnects | Recording and replies stop. Pending confirmations clear. **Waiting for glasses** appears. The next connection starts a fresh conversation. |
| A real call starts or another app mutes recording | Prism releases the mic and checks again when the phone is available. |
| Sign-in or sharing needs attention | The mic stays off. Review **Settings → Assistant**. |
| You lose internet | The wake detector, offline test, time, date and “Can you hear me?” can still work when configured. Ask online questions again later. |
| You tap **Pause** | Monitoring stays paused across reconnects until you choose **Resume**. |
| You choose **Turn off auto-listening** | Monitoring ends. Tap **Enable auto-listening** to start again. |

**After a reboot, app update or system stop**, look for the mic-off notification and tap **Resume listening** if offered. [Android restricts background microphone starts](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start). A boot or Bluetooth broadcast alone cannot start recording in Prism. If there is no prompt or the app was force-stopped, open Prism once. A previously enabled, unpaused monitor can resume when Prism is visible.

**Battery and music.** Background wake detection uses phone battery. Music may dip while Prism replies. If Samsung suspends Prism, open **Settings → Setup & permissions → All permissions → Background activity** and choose **Battery → Unrestricted** in App info. Check [Samsung’s sleeping app settings](https://www.samsung.com/us/support/answer/ANS10003442/) if needed. Names vary by One UI version.

## Check the voice

- For **phone Gemini**, check your S24’s Voice Match settings, unlock the phone and check its media output. Prism leaves the wake word to Google.
- For **Prism hands-free**, if the wake phrase does nothing, check the notification for the chosen name. Keep the S24 near you and uncovered. Try the offline test in a quiet room. Try a preset if your custom name sounds like ordinary speech.
- If you hear a different assistant, keep “Hey Jarvis” selected so the firmware wake phrase stays separate. Use **Hands-free** for wake detection. **Talk** and **Live** are manually started conversations.
- If Prism hears you but you hear nothing, end any real call. Select only the glasses in **Media output** and check **Media volume**. Run a preview under **Voice and speed**. A preview during active auto-listening uses the saved pair.
- If the offline reply works but your provider fails, check internet access and the selected assistant. If no speakable answer arrives within 15 seconds of asking the provider, Prism cancels the request. Ask again with your wake phrase. There’s no automatic replay. Review **Settings → Assistant** if the message mentions sign-in, model access or limits.

## Glasses camera

Bluetooth media only provides audio. For an automatic answer about your view you need **Gemini in Prism** or **ChatGPT** and a camera connection. The phone camera, your gallery and previous captures are never substitutes for a current view.

### Link a camera alongside Bluetooth

1. Pair your Wayfarers with Meta AI. This test build uses [Meta’s Android toolkit](https://github.com/meta/meta-wearables-dat-android). In Meta AI settings, open **App info**, tap the app version five times and enable **Developer Mode** if available. Meta may require account verification.
2. Select your assistant in Prism, then open **Settings → Glasses camera → Link with Meta AI**. Approve Prism in Meta AI and allow camera access. Without access you can keep using voice. [Direct control](#optional-direct-control) is a separate option for people with an existing pairing backup.
3. Choose the **same pair** for Bluetooth audio and camera. Check the recipient shown before approving. If you change between ChatGPT, Gemini and preview, you must select the camera again to replace that approval. An existing 0.5.0 camera link is for ChatGPT only.
4. To remove access, open **Glasses camera → Turn off glasses camera**. To remove the toolkit link too, use **Unlink from Meta AI** while linked.

### Ask hands-free

With Prism auto-listening on, say **“Hey Jarvis, what am I looking at?”** A visual request opens a short [still-photo session](https://github.com/meta/meta-wearables-dat-android/blob/main/plugins/mwdat-android/skills/camera-capture/SKILL.md). Prism sends one fresh photo and your question to the approved assistant without a video stream, other photos, personal instructions or prior chat. Keep the glasses connected. If the connection drops or access changes, ask again for a new photo.

### Share with the phone app

To share a picture with **phone Gemini**, use the Meta AI camera link above. Tap **Take a glasses photo**. You can **Discard photo** or **Share with Gemini**. If the app has no compatible image handler, tap **Share photo…** and choose Gemini if listed. Ask your question there. “Hey Google” alone cannot trigger the Ray-Ban camera. To put a shortcut on Home, choose **Settings → Customise Prism → Bottom buttons → Camera**.

An unshared preview expires after one minute or when you leave the page. On sharing, Prism gives Android temporary read access for up to 90 seconds. The receiving app can keep its own copy. Check the image before sharing and respect other people’s privacy.

## Choose a voice

For Prism voice, open **Settings → Voice and speed**. Phone Gemini uses Google’s own voice settings. Press play to preview a voice. Tap its name to use it. Adjust speaking speed from 80% to 125%. Turn on **Separate voice for ChatGPT** or the selected provider to give it its own sound. Turn that switch off to follow the shared default again.

Iris and Jasper have British voices. June, Hazel, Ellis and Max have American voices. English Hands-free and standard English Talk use these on-device AI voices. See **Voice model terms** in Prism for [Supertonic 3’s use restrictions](https://huggingface.co/Supertone/supertonic-3/blob/main/LICENSE). Live audio has separate provider voices.

## Make it yours

Open **Settings → Customise Prism**. Pick a colour and give your glasses a display name. In Prism voice mode, you can also change listening tones and add instructions such as “Keep it brief and use British English.” Tap **Save changes**.

Choose **Bottom buttons** to put Glasses, Gallery, WhatsApp, Chats, Camera, Talk, Assistants, Voice or Setup in any of the four positions. Tap a position and choose the feature. Selecting one already on the bar swaps positions. These changes save immediately. **Restore original buttons** brings back the default four. Features you remove from the bar stay in Settings.

## Assistants and billing

Open **Settings → Assistant**. Tap **More assistants** for the full list. Select your account, enter a key if needed and tap **Save connection**. Use **Advanced settings** to select the model or language. Decide which assistants can receive your questions. You can return to the previous assistant if you leave setup unfinished.

- **ChatGPT** uses [OpenAI’s sign-in for open-source apps](https://developers.openai.com/siwc/token-sharing-open-source/sign-in). Eligible usage can share limits with Codex. The plan, models and allowance depend on OpenAI. Check [Usage](https://chatgpt.com/settings/usage) if denied or capped. Your ChatGPT conversations stay separate.
- **Meta AI** uses the [Meta Model API](https://dev.meta.ai/docs/authentication) with a developer key for Muse. Picking it keeps you in Prism. It provides no access to a consumer Meta AI account or the original glasses controller.
- **Phone Gemini** keeps your existing sign-in. **Gemini in Prism** uses a Google AI Studio key. **Claude** uses an Anthropic API key. **Grok** uses an xAI key. **OpenAI API**, **Groq** and **OpenRouter** each use their own keys. API charges are separate from consumer subscriptions.
- **Custom server** needs an OpenAI-compatible API base URL and model ID. Use HTTPS, which is required when sending a key. A local endpoint can require Android’s local network permission.

Enter keys only in the app’s account fields. **Get an API key** opens the provider’s own site. Never paste keys into chat, bug reports or the repository.

### Switch by voice

Ask **“Hey Jarvis, which assistant am I using?”** or **“Hey Jarvis, list my shortcuts.”** Say **“Hey Jarvis, switch to Gemini”** or **“Hey Jarvis, switch to assistant two.”** Set the four numbers under **Settings → Customise Prism → Voice shortcuts**. Say “list my shortcuts” to check the order. The spoken Gemini shortcut selects the API connection. Configure the target account and approve sharing first. Listen for the name and say **“Confirm switch”** or **“Cancel”** without another wake phrase. Respond promptly. Hands-free waits up to 12 seconds after speaking and the switch request expires after 25 seconds. A switch clears recent conversation context.

### Talk and Live

End auto-listening before starting another session. Open **Settings → More features → Talk and Live**. **Talk** lets you chat without saying the wake phrase. Choose the glasses or **Phone** for replies. Both use the phone microphone. English recognition runs locally. Other languages may use networked Android speech services. Standard Talk ends after 90 seconds idle or 15 minutes total. Response timing excludes recognition and headset playback delay.

**Live** is off by default. When started manually, it streams phone microphone audio to supported models, including Gemini, OpenAI API and Grok. Choose the live model and voice in advanced settings. API charges may apply. Live does not execute local WhatsApp or assistant-switch commands.

For a timed alternative, open **Settings → More features → Timed listening**. Choose a duration or **Start from Quick Settings**. The optional Talk tile can stop an active session, including auto-listening.

### What you share

Wake detection uses a short rolling buffer in phone memory. English speech recognition and voice rendering work offline. General questions, reply instructions and up to five recent exchanges go to the approved provider as text. For a visual question, an explicitly linked glasses camera can share one photo with the approved ChatGPT or Gemini service. Prism Hands-free sends neither continuous audio nor a video stream to that service. Live audio and optional direct-control features work differently. Anyone close enough to be heard could issue a command. Pause for private conversations.

## WhatsApp

For the stock integration, stop Prism’s session, turn Meta’s wake phrase back on and use the WhatsApp link in Meta AI. Prism cannot use Meta’s private account link. Choose one of the following for messages during a Prism session.

| Method | Setup | What happens |
| --- | --- | --- |
| Official draft | Install WhatsApp or WhatsApp Business. Allow contacts only for name lookup. | Use **WhatsApp** in Prism, review a recipient and text, then open the draft. Tap **Send** in WhatsApp. |
| Notification reply | Grant Android notification access only if comfortable. This permission can expose notifications from other apps. | With one matching reply-capable notification, say “Reply to Alex on WhatsApp saying I'm on my way.” Verify the readback and say “send it” or “cancel”. |
| Optional linked device | Use **WhatsApp → Link my WhatsApp** and review the warning. | Sends one-to-one text from your own linked number after confirmation. No separate server or Cody account is required. |

**The linked device is unofficial.** It uses [Whatsmeow](https://github.com/tulir/whatsmeow). A linked device can receive account data and act as you. [WhatsApp may restrict the use of unofficial clients](https://faq.whatsapp.com/378279804439436). Leave this option off if you want only the official app.

To opt in, enter your own full phone number starting with + and the country code. Request a code in Prism. In WhatsApp, open **Linked devices → Link a device → Link with phone number instead**. Enter only the code you requested yourself. Never give a code to another person. The library identifies the client as **Chrome (Android)**. Check the new entry yourself.

Open **Settings → Setup & permissions → All permissions → Optional permissions** for Contacts or notification access. Allow Contacts only for name lookup. Save the full phone number with its country code for the most reliable match.

For a step-by-step message, say **“Hey Jarvis, send a WhatsApp message.”** Wait for the name prompt, then the message prompt. For a single request, try **“Hey Jarvis, WhatsApp Alex saying I'm on my way.”** If multiple contacts match, use the exact name or an international number. Listen to the recipient, number ending and message. Wait for the tone in Hands-free. Say **“send it”** only when correct. Hands-free waits up to 12 seconds for a reply after the readback, then cancels. No extra wake phrase is needed. The underlying voice draft expires after 45 seconds including playback time. For an unclear command, repeat it from the beginning with the wake phrase. An official-app or manually composed draft lasts two minutes. Confirmation is tied to its source, draft and destination. A model's answer cannot authorise a send. Check WhatsApp before repeating an uncertain send. An accepted send does not establish delivery.

Use **Unlink device** to ask WhatsApp to sign out. Also check **Linked devices** in WhatsApp and revoke the entry there if necessary. **Forget local session** removes only the local data. Revoke the entry before clearing Prism's data or uninstalling.

## Optional direct control

The physical capture button works independently of Prism’s Bluetooth voice. Bluetooth alone does not provide a camera feed, new media imports or the original Meta WhatsApp link. For the firmware assistant, turn off Prism listening and re-enable the stock wake phrase in Meta’s settings. Picking **Meta AI** in Prism only changes the model.

If you already have a password-protected Visor Android backup of your own working controller pairing, you can try direct control. [Visor documents a single active controller](https://github.com/macedonga/visor/blob/5a0525f2fbf21a1f806d998bfa961c0c296efa41/README.md#L182). The public source omits proprietary initial enrolment credentials. Direct control can disrupt another session and may require pairing again.

1. Finish imports and test your assistant first. Keep your existing recovery options. You can skip this entire section for Bluetooth voice.
2. Open **Glasses → Direct control → Import pairing backup**. Select the encrypted backup made with **Include keys and accounts**. Keep it and its passphrase private. Tap **Review pairing**, check the serial ending, then **Save pairing**. Prism keeps only the active glasses pairing. Your logins, other devices and provider keys stay as they are. Remove temporary copies of sensitive backups when finished.
3. Close competing controller sessions. Choose **Connect directly → Continue** and review the requested access. Check the connection before trying **Camera and live view** or **Photos and videos**. Follow local recording rules and respect people’s privacy.
4. To ask about your view in direct mode, choose **Gemini in Prism** with a key or **ChatGPT** and turn on **Glasses camera → Visual questions**. Say **“Hey Meta, what am I looking at?”** with the glasses’ own wake phrase enabled. A visual request needs a new photo. Video, photo imports and other direct features have separate history settings.
5. To return, end active sessions, let imports finish and open **Settings → Glasses → Direct control → Return to Bluetooth**. Review your hands-free setup. If you also use Meta AI, check its original pairing and WhatsApp link. Avoid a factory reset as a troubleshooting shortcut.
