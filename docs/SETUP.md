# Prism 0.5.0 on the Galaxy S24 Ultra

**Updating from 0.4.0?** Install over your current Prism. Open **Settings → Setup & permissions** and tap **Enable auto-listening** once. The previous approval was for the glasses mic. This version listens on the **phone mic** and plays replies on **Bluetooth media** to avoid holding a call open. Keep the phone within earshot.

With activated glasses, Bluetooth voice uses Prism and your normal browser for ChatGPT sign-in. Your phone’s default assistant stays in place. Camera access is optional and needs a separate authorization. See [Glasses camera](#glasses-camera).

## Pair the glasses

1. Open **Prism-0.5.0.apk** on the phone. Install over your signed Prism to keep your settings. Use a trusted file manager and respect Android’s protection and device management warnings.
2. Tap **Set up Prism** or **Continue setup**. In **Setup & permissions**, tap **Allow voice permissions**. Allow Nearby devices, Microphone and Notifications. Android displays the permission prompts. Optional permissions can stay off.
3. Tap **Find my glasses**. If the glasses are already paired, put them on and select them under **Connected for media**. Keep your existing pairing.
4. For a new pairing, put the powered glasses in the open charging case. Hold the button on the back for about five seconds until the light flashes blue. Tap **Search nearby**, select the pair, accept Android’s request and put the glasses on.
5. In **Settings → Connections → Bluetooth**, tap the gear beside the glasses and enable **Audio**. From Samsung’s quick panel, choose **Media output** and select the glasses alone. Use Media volume for replies. Keep the Calls setting as you prefer for real calls.

Brand-new glasses may need [Ray-Ban’s activation flow](https://www.ray-ban.com/usa/v/how-to-set-up-ray-ban-meta-glasses) first. **Forget in Prism** clears Prism’s preference and automatic listening approval and keeps the phone’s Bluetooth pairing.

## Say “Hey Jarvis” to ChatGPT

1. Open **Setup & permissions → Wake phrase**. Choose **Hey Jarvis** (default), **Hey Meta**, **Hey Prism** or **Custom name**. Enter one English name of 3 to 16 letters. Try two or three clear syllables. Tap **Save wake phrase**. The glasses’ own “Hey Meta” may also answer if you select that name.
2. Tap **Test “Hey Jarvis” offline** (the label follows your phrase). Say **“Hey Jarvis, can you hear me?”** near the phone. Watch **Phone mic level** as you speak. After Prism recognises the question, it plays “Yes, I can hear you” and shows the name of the output. This one-minute check needs no account and cannot send messages, pictures or questions. End the test before continuing.
3. Choose **ChatGPT → Sign in with ChatGPT**. Approve sharing your plan in the secure browser if offered, then return to Prism. Review what the assistant receives and choose **Allow** if you agree.
4. Tap **Continue setup → Enable auto-listening** once. Look for **Say “Hey Jarvis”**. Normal reconnects are quiet. Try **“Hey Jarvis, what time is it?”** for a local answer, then **“Hey Jarvis, what’s the capital of France?”** to check ChatGPT.
5. Say the phrase before each new question. Ask in one breath or pause for the cue after the name. When the answer ends, Prism waits for the name again. Only a short, pending confirmation or message prompt accepts an answer without the phrase. Say **“Hey Jarvis, stop listening”** to turn off monitoring.

## Listen on connect

While monitoring runs, you can lock the phone or swipe Prism out of Recents. Keep its Android notification. The phone listens for the phrase locally while the saved pair is connected for media. **Taking the glasses off can leave Bluetooth connected and the phone mic listening.** Pause or disconnect for privacy.

| When this happens | What to expect |
| --- | --- |
| The saved glasses connect for media | Prism checks the connection and starts local wake detection on the phone. Idle listening takes no audio focus. |
| The pair disconnects | Recording and replies stop. Pending confirmations clear. **Waiting for glasses** appears. The next connection starts a fresh conversation. |
| A real call starts or another app mutes recording | Prism releases the mic and checks again when the phone is available. |
| Sign-in or sharing needs attention | The mic stays off. Review **Settings → Account & model**. |
| You lose internet | The wake detector, offline test, time, date and “Can you hear me?” can still work when configured. Ask online questions again later. |
| You tap **Pause** | Monitoring stays paused across reconnects until you choose **Resume**. |
| You choose **Turn off auto-listening** | Monitoring ends. Tap **Enable auto-listening** to start again. |

**After a reboot, app update or system stop**, look for the mic-off notification and tap **Resume listening** if offered. [Android restricts background microphone starts](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start). A boot or Bluetooth broadcast alone cannot start recording in Prism. If there is no prompt or the app was force-stopped, open Prism once. A previously enabled, unpaused monitor can resume when Prism is visible.

**Battery and music.** Background wake detection uses phone battery. Music may dip while Prism replies. If Samsung suspends Prism, open **Setup & permissions → Background activity** and choose **Battery → Unrestricted** in App info. Check [Samsung’s sleeping app settings](https://www.samsung.com/us/support/answer/ANS10003442/) if needed. Names vary by One UI version.

## Check the voice

- If the wake phrase does nothing, check the notification for the chosen name. Keep the S24 near you and uncovered. Try the offline test in a quiet room. Try a preset if your custom name sounds like ordinary speech.
- If you hear a different assistant, keep “Hey Jarvis” selected so the firmware wake phrase stays separate. Use **Hands-free** for wake detection. **Talk** and **Live** are manually started conversations.
- If Prism hears you but you hear nothing, end any real call. Select only the glasses in **Media output** and check **Media volume**. Run a preview under **Voice and speed**. A preview during active auto-listening uses the saved pair.
- If the offline reply works but ChatGPT fails, check internet access and the selected assistant. If no speakable answer arrives within 15 seconds of asking the provider, Prism cancels the request. Ask again with your wake phrase. There’s no automatic replay. Review **Account & model** if the message mentions sign-in, model access or limits.

## Glasses camera

To ask **“Hey Jarvis, what am I looking at?”**, Prism needs a camera connection as well as Bluetooth media. You can also ask **“What can you see?”** or **“Read this sign.”** Use your chosen wake name. Keep your head still while the glasses take the photo. Observe the capture light and respect the privacy of people nearby.

- **Already using Meta AI on this phone?** This test build uses the experimental still-photo feature in [Meta’s Android toolkit](https://github.com/meta/meta-wearables-dat-android). Pair the glasses there and enable Developer Mode. In Meta AI settings, open App info, tap the app version five times and enable Developer Mode if available. Meta may require account verification. Choose ChatGPT in Prism, then open **Glasses → Glasses camera → Link with Meta AI**. Approve Prism and the glasses camera in the Meta AI prompts. Select the same glasses for media and camera. If available, choose continuing camera access for future questions.
- **Already have an authorized owner pairing?** See [Optional direct control](#optional-direct-control). This can use the glasses camera without a companion app. It changes who controls the glasses and uses the direct wake settings.
- **Only Bluetooth paired?** Voice works independently. Without either camera authorization, Prism cannot obtain a picture. It won’t substitute your S24 camera or an old gallery photo.

In Bluetooth mode, an explicit visual question briefly opens the authorized glasses camera. One resized JPEG and the question go to the signed-in ChatGPT model. Choose a model with image input. The photo stays out of the gallery, later questions and other assistants. **Turn off glasses camera** forgets Prism’s link. **Unlink from Meta AI** also starts the removal flow with Meta. Pausing or disconnecting cancels pending capture. Anything already sent remains subject to the provider’s data rules.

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

Ask **“Hey Jarvis, which assistant am I using?”** or **“Hey Jarvis, list my shortcuts.”** Say **“Hey Jarvis, switch to Gemini”** or **“Hey Jarvis, switch to assistant two.”** The numbers follow your home screen. Configure the target account and approve sharing first. Listen for the name and say **“Confirm switch”** or **“Cancel”** without another wake phrase. Respond promptly. Hands-free waits up to 12 seconds after speaking and the switch request expires after 25 seconds. A switch clears recent conversation context.

### Talk and Live

End auto-listening before starting another session. **Talk** lets you chat without saying the wake phrase. Choose the glasses or **Phone** for replies. Both use the phone microphone. English recognition runs locally. Other languages may use networked Android speech services. Standard Talk ends after 90 seconds idle or 15 minutes total. Response timing excludes recognition and headset playback delay.

**Live** is off by default. When started manually, it streams phone microphone audio to supported models, including Gemini, OpenAI API and Grok. Choose the live model and voice in advanced settings. API charges may apply. Live does not execute local WhatsApp or assistant-switch commands.

For a timed alternative, open **Glasses → Hands-free → One-time session**. Choose a duration or **Start from Quick Settings**. The optional Talk tile can stop an active session, including auto-listening.

### What you share

Wake detection uses a short rolling buffer in phone memory. English speech recognition and voice rendering work offline. General questions, reply instructions and up to five recent exchanges go to the approved provider as text. For a visual question, an explicitly linked glasses camera can share one photo with ChatGPT. No audio or continuous video goes to ChatGPT in Hands-free. Live audio and optional direct-control features work differently. Anyone close enough to be heard could issue a command. Pause for private conversations.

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

For a step-by-step message, say **“Hey Jarvis, send a WhatsApp message.”** Wait for the name prompt, then the message prompt. For a single request, try **“Hey Jarvis, WhatsApp Alex saying I'm on my way.”** If multiple contacts match, use the exact name or an international number. Listen to the recipient, number ending and message. Wait for the tone in Hands-free. Say **“send it”** only when correct. Hands-free waits up to 12 seconds for a reply after the readback, then cancels. No extra wake phrase is needed. The underlying voice draft expires after 45 seconds including playback time. For an unclear command, repeat it from the beginning with the wake phrase. An official-app or manually composed draft lasts two minutes. Confirmation is tied to its source, draft and destination. A model's answer cannot authorise a send. Check WhatsApp before repeating an uncertain send. An accepted send does not establish delivery.

Use **Unlink device** to ask WhatsApp to sign out. Also check **Linked devices** in WhatsApp and revoke the entry there if necessary. **Forget local session** removes only the local data. Revoke the entry before clearing Prism's data or uninstalling.

## Optional direct control

The physical capture button works independently of Prism’s Bluetooth voice. Bluetooth alone does not provide a camera feed, new media imports or the original Meta WhatsApp link. For the firmware assistant, turn off Prism listening and re-enable the stock wake phrase in Meta’s settings. Picking **Meta AI** in Prism only changes the model.

If you already have a password-protected Visor Android backup of your own working controller pairing, you can try direct control. [Visor documents a single active controller](https://github.com/macedonga/visor/blob/5a0525f2fbf21a1f806d998bfa961c0c296efa41/README.md#L182). The public source omits proprietary initial enrolment credentials. Direct control can disrupt another session and may require pairing again.

1. Finish imports and test your assistant first. Keep your existing recovery options. You can skip this entire section for Bluetooth voice.
2. Open **Glasses → Advanced device control → Import pairing backup**. Select the encrypted backup made with **Include keys and accounts**. Keep it and its passphrase private. Tap **Review pairing**, check the serial ending, then **Save pairing**. Prism keeps only the active glasses pairing. Your logins, other devices and provider keys stay as they are. Remove temporary copies of sensitive backups when finished.
3. Close competing controller sessions. Choose **Connect directly → Continue** and review the requested access. Check the connection before trying **Camera and live view** or **Photos and videos**. Follow local recording rules and respect people’s privacy.
4. To ask about your view in direct mode, choose **ChatGPT** and turn on **Glasses camera → Visual questions**. Say **“Hey Meta, what am I looking at?”** with the glasses’ own wake phrase enabled. A visual request needs a new photo. Video, photo imports and other direct features have separate history settings.
5. To return, end active sessions, let imports finish and open **Settings → Glasses → Return to Bluetooth**. Review your hands-free setup. If you also use Meta AI, check its original pairing and WhatsApp link. Avoid a factory reset as a troubleshooting shortcut.
