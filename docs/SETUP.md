# Prism 0.7.0 for Wayfarer Gen 2

Install [Prism for ARM64 Android](https://github.com/JNathan34/Prism/releases/download/v0.7.0/Prism-0.7.0.apk) from the private release. On your S24 Ultra, open the APK from Downloads. If Android asks, allow installation for the app opening this file. You can turn that permission off again afterwards. Choose **Update** over your current Prism installation to keep your saved data.

## Pair the glasses

**Already see Connected in Prism?** Skip to [Connect Gemini](#connect-gemini). If you have a saved pair and the glasses are disconnected, open **Settings → My glasses** and tap **Connect glasses**.

If Prism says **Set up glasses**, it needs the controller pairing. An entry in Samsung’s Bluetooth settings only establishes the media connection. Keep your existing bond and leave the glasses paired throughout the transfer.

1. **Find your backup.** If you already have an encrypted Android Visor backup with **Include keys and accounts** enabled, go to step 3. Allow only the person who owns the glasses to handle that file.
2. **Make one if needed.** Install the [upstream Visor Android release](https://github.com/macedonga/visor/releases), connect the glasses and check that Visor can read their settings. Choose the correct pair if you have more than one. In Visor settings open **Back up and restore**. Turn on **Include keys and accounts**, create a passphrase and save the encrypted backup locally. If asked to reset a device, stop and make sure you have a safe copy of your photos and pairing before doing anything destructive.
3. **Stop the previous controller.** In Samsung **Settings → Apps → Visor**, tap **Force stop**. Keep the Meta AI controller closed too. Leave Bluetooth on. Avoid unlinking or resetting the frames.
4. **Import in Prism.** Tap **Set up glasses → Import pairing → Choose encrypted backup**. Enter the passphrase and tap **Review pairing**. Check the pair and tap **Save pairing**. Prism reads the backup on your phone and saves only the selected glasses pairing.
5. **Connect.** Continue to **Permissions**, grant **Nearby devices**, approve **Auto-reconnect** for your glasses and tap **Connect glasses**. If you want battery updates, also allow **Notifications**. Open the arms and keep the glasses nearby.

After a successful transfer, Visor can stay closed. Protect your backup like a password. Store a recovery copy securely and remove any temporary copy from Downloads and the recycle bin. Never send the file, its passphrase or an API key to anyone.

**Why this step exists.** The [public controller source](https://github.com/macedonga/visor#build-from-source) omits private first-pairing credentials. This build can reuse a valid owner pairing. It cannot create one from a media bond, activate unregistered frames, repair a revoked identity or install Meta firmware. Only one controller should be connected at a time.

## Connect Gemini

1. In **Settings → Assistant**, choose **Connect Gemini**. If a different assistant is selected, tap **Change assistant → Gemini**.
2. Tap **Open Google AI Studio**. Sign in to Google on [Google’s page](https://aistudio.google.com/apikey) and create a personal Gemini API key in a project you control. Check the project’s usage limits and billing.
3. Paste the key into Prism and tap **Save connection**. Leave the model choice on its default for a quick start. Review the sharing request and allow it if you want Prism to send your questions to Google.
4. **Check connection** asks Google for the model list. It sends no prompt, recording or photo. Tap **Use on glasses**. If a separate custom phrase server was already active, choose **Use Gemini for every wake phrase** to turn it off. If you declined earlier, open the account and tap **Review sharing permission**.

The [Gemini API](https://ai.google.dev/gemini-api/docs/api-key) uses its own credentials and quotas. Signing in to the phone’s Gemini app does not supply an API key. API charges may apply. To revoke the key, delete it in Google AI Studio.

After setup, normal questions go directly to the provider in the background. Prism never invokes the phone’s assistant panel or asks to be your default assistant. You can leave Gemini or Bixby assigned to the phone. Saying the phone’s own wake phrase can still bring up its panel.

## Use Hey Jarvis

**Try the existing phrase before you train anything.** Put on the frames, say “Hey Jarvis”, wait for the familiar cue and ask “What time is it?” If you hear a reply, test Gemini with “Why is the sky blue?”

A custom wake phrase is trained on supported glasses. It can remain there after Visor is uninstalled. The light is controlled by the firmware. A light alone confirms neither the active Android controller nor which AI answered.

Open **Settings → Wake phrase** while connected. Prism shows the setting read from the glasses and, when the firmware supplies it, the last reported wake. An unknown custom phrase can still work. Try the phrase you remember. If it already works, leave it alone.

### Teach a new phrase

1. Make sure the assistant is connected and voice is enabled on the glasses. If the firmware requires US English, use the language link on the training screen.
2. Tap **Train a custom phrase** or **Train a different phrase**. A successful replacement changes the custom phrase stored on the frames. “Hey Meta” is the built-in choice.
3. Enter a short phrase such as **Hey Jarvis**. Tap **Start training**. Keep the glasses on, tap **Record** and say the phrase once in your normal voice. Repeat for a total of three samples.
4. Wait for **Phrase learned**, then tap **Done**. Training can take up to three minutes. Retry a missed sample in a quiet place. If your firmware supplies no microphone stream, training stops.

To go back, choose **Switch to Hey Meta**. If you previously set up an alternate server just for custom phrases, tap **Separate assistant for custom phrases** to use your selected assistant for both. You can switch it back under **Settings → Assistant**. Prism keeps those server settings until you change or clear the address.

## Keep it hands-free

From **Settings → Permissions**, allow **Nearby devices** and complete **Auto-reconnect** for your saved glasses. Once connected, Prism keeps a quiet device service running. You can lock the phone, leave the app and put the phone away. The frames listen for their wake phrase. The phone processes a request when the glasses send it.

- On a lost connection Prism ends that turn and waits for your pair. Your phone microphone, speaker and an unrelated Bluetooth headset are never fallback routes for the assistant. Your other apps keep their own normal media output.
- **Settings → My glasses → Disconnect** deliberately pauses automatic reconnection. Use **Connect glasses** once to resume. To pause only the assistant, use its switch in **Settings → Assistant**.
- Android can delay background work. After a restart, unlock the phone once so the saved credentials are available. If you force stop Prism, open it again. If Samsung puts Prism to sleep, review **Settings → Apps → Prism → Battery** and your sleeping apps list.
- The assistant does not place a call or hold the Bluetooth call profile open. Explicit actions that need another app, such as opening a draft or directions, can still bring that app forward.

## Ask about your view

In **Settings → Assistant → Visual questions**, turn **Visual questions** on. Say “Hey Jarvis, what am I looking at?” while wearing the glasses. Keep looking at the subject until the glasses capture it. Keep camera indicators unobstructed and respect other people’s privacy.

The regular setting captures a photo when needed. If your old configuration has **Every question includes a photo**, tap that row to return to capture on request. With Gemini or ChatGPT, the fast visual path uses one fresh photo and your question. It does not attach saved Gallery media or earlier conversations. A missing capture cannot be replaced by a phone photo. If the glasses cannot supply it, reconnect the frames and ask again.

**Gallery** shows saved photos and videos even when disconnected. Connect the frames and allow **Nearby Wi-Fi** for imports. Grant **Local network** if Android requests it. The gallery plays previews silently and preserves the audio in the original video. **Live view** is a separate, manually opened camera view for framing and recording.

## Choose a voice

Open **Settings → Assistant → Voice and speed**. Choose Iris, Jasper, June, Hazel, Ellis or Max and adjust speed from 80% to 125%. Turn on the per-assistant option for a separate preference. Say “Hey Jarvis, test my voice” to hear the choice through the frames.

The six English voices run locally on the phone. Prism sends the spoken audio back over the glasses connection. **Built-in voice** selects the firmware voice where available. Other languages and voice-engine recovery can use the phone’s installed speech synthesiser to prepare audio for the frames.

## Battery and appearance

In **Settings → Notifications**, turn **Battery status** on or off and select **Glasses and case**, **Glasses only** or **Case only**. **Quick buttons** opens Gallery or My glasses. Unknown values stay blank. The case may report only occasionally. When disconnected, readings marked **Last seen** are historical.

Turning off battery details removes the levels and buttons. Android still requires the running device service to post a notice. **Android notification settings** opens its channel so you can hide it where supported. [Android may still show an active service in its task manager](https://developer.android.com/develop/ui/views/notifications/notification-permission).

**Settings → Appearance** controls System, Light and Dark modes, the finish and your Home buttons. **Settings → Advanced → All glasses settings** opens the detailed controls supported by the frames.

## Other assistants

Open **Settings → Assistant → Change assistant**. Accounts, model support and charges depend on the provider. Allow only providers you trust. Configure a provider before asking Prism to switch to it by voice.

- **ChatGPT** uses a secure browser return to Prism. Eligible [OpenAI plan sharing](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) may share an allowance with Codex. This is separate from the OpenAI API. Availability depends on your account.
- **Meta AI** uses a [Meta Model API key](https://dev.meta.ai/docs/authentication). It does not restore the consumer Meta assistant, account or WhatsApp integration on the frames.
- **Claude**, **Grok**, **OpenAI API**, **Groq** and **OpenRouter** use their own credentials. **Custom server** needs a compatible base URL and model ID. Use HTTPS for keys.
- Try “Which assistant am I using?” or “Switch to Gemini.” Listen for the proposed switch and confirm or cancel it. An approved connection is required first.

Review conversation history, instructions and optional audio sharing in **Settings → Assistant** and **Advanced → Assistant tools**. Network providers can receive your question and any enabled context. Avoid sending sensitive information. Visual questions can be disabled independently of the camera shutter.

## WhatsApp

The original Meta WhatsApp link belongs to its controller. Prism keeps its own options under **WhatsApp** or **Settings → Advanced → WhatsApp**. A draft opens in WhatsApp for you to send. Notification replies require notification access and an eligible recent conversation. Contact lookup requires Contacts permission.

The optional linked-device feature uses [Whatsmeow](https://github.com/tulir/whatsmeow), an unofficial client with access to linked account data. Read the warning before linking. Review the proposed recipient and message before confirming any send. Revoke unneeded links in WhatsApp’s **Linked devices**.

## If something goes wrong

| What you notice | What to try |
| --- | --- |
| The light comes on but there is silence | Check **Connected**, then **Settings → Wake phrase**. Check the active assistant, voice switch, language and account. Try “Test my voice” before an online question. |
| Hey Meta stopped working | Try the custom phrase already on the glasses. Use **Switch to Hey Meta** if you want the built-in phrase back. |
| The phone shows Ask Gemini | Use the glasses’ phrase. Check Android’s own Voice Match and headset shortcuts separately. Prism does not take over those settings. |
| Google rejects the key or model | Open **Assistant → Gemini**, check sharing permission and **Check connection**. Verify that the key, project and selected model are available to your account. Check your quota before retrying. |
| No photo arrives | Close Live view, finish imports, check the glasses camera setting and try again with the frames connected. |
| The pairing is refused | Close other controllers. Verify that the original pairing still works in its source app before preparing a fresh backup. Avoid factory resets as a first step. |
| The glasses do not reconnect | Check Nearby devices, Auto-reconnect, Bluetooth, manual disconnect and Samsung’s battery settings. Open **Advanced → Diagnostics** for the current connection. |

Use the [private release](https://github.com/JNathan34/Prism/releases/tag/v0.7.0) for the APK, matching source, checksums and illustrated guide. Don’t share backups, account keys, pairing identifiers or personal photos in a bug report.
