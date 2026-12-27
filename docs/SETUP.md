# Set up Prism on the Galaxy S24 Ultra

## Start with the existing pairing

1. In Meta AI, confirm your Wayfarers are connected and import any outstanding pictures and videos. Leave Meta AI installed.
2. In the phone's Bluetooth settings, open the gear beside the glasses and enable **Calls** and **Audio**. Finish any active call.
3. Copy **Prism-0.1.0.apk** to the phone and open it in My Files. If Android asks, give that file manager temporary permission to install this APK and remove that permission afterwards. Respect device management and protection warnings. No root, factory reset or USB debugging is needed for a normal install.
4. Open Prism. It starts with **Meta AI** selected. Tapping **Open Meta AI** launches the official app. The **Glasses** page explains which app manages the connection.
5. Tap **ChatGPT** and choose **Sign in with ChatGPT**. Sign in on OpenAI's own page and approve plan sharing if it's offered. Return to Prism. Review the provider sharing prompt, then let Prism load the available models. If a browser stays on a completion page, switch back to Prism manually.
6. Choose **Talk to ChatGPT**. Select the glasses by name and tap **Start on …**. Allow the microphone and Nearby devices when prompted. Notifications let you stop with the phone locked. If Android shows a changed route, tap **Refresh**, select the glasses again and restart.
7. Ask a short question, wait for the answer and ask a follow-up. Tap **Interrupt** to stop an answer, **Mute** to withhold microphone samples or **End session** to release the route. Look for the session notification if you left Prism.

Use **Phone** as a deliberate test of the model, Android speech services and internet connection without a Bluetooth headset. Keep the volume low for the first test. Android may use the network for speech. Recent Talk exchanges stay in memory until the session ends or the assistant changes.

### Get back to Talk quickly

While on the Talk screen with the correct Bluetooth headset selected, choose **Set up one-tap Talk** and add the tile to Quick Settings. If Android hides the headset address, use **Add a Talk shortcut** to open the picker instead. Samsung may put a new tile on the last panel or in Edit. Unlock and tap the tile to start standard Talk with the saved headset. Tap it again to stop. Use **Add a Talk shortcut** to turn off automatic microphone start.

A recognisable Bluetooth device, an approved assistant and microphone permission are required for one-tap start. Prism will not pick an unrelated headset or the phone as a fallback. Losing the selected connection ends the conversation. The timeout is 90 seconds of inactivity or 15 minutes total. The elapsed time shown for Talk runs from a final transcript to Android starting synthesis. It excludes recognition time and the headset's playback delay.

## Other assistants and billing

- **ChatGPT** uses [OpenAI's sign-in for open-source apps](https://developers.openai.com/siwc/token-sharing-open-source/sign-in). Check [Usage](https://chatgpt.com/settings/usage) if plan sharing is denied or capped. The plan can share limits with Codex. OpenAI decides which models and allowance are available. ChatGPT history and saved account context stay separate.
- **Gemini** accepts a Google AI Studio API key. **Open Gemini on Android** is a separate shortcut to Google's own app, which has [its own WhatsApp requirements](https://support.google.com/gemini/answer/15574928).
- **Claude** accepts an Anthropic API key. The app does not sign you in to your Claude web subscription.
- **OpenAI API**, **Grok**, **Groq** and **OpenRouter** use their respective provider keys. Keys and API calls can have separate costs. Never paste a key into chat, a bug report or your repository.
- **Custom server** needs the full API base URL and model ID. Use HTTPS. Avoid private content on an unencrypted network. An unauthenticated local endpoint may need Android's local network permission.
- **Live** is optional for supported providers, including Gemini and OpenAI API. Choose the live model and voice in advanced settings. Live streams microphone audio and incurs the provider's API charges. It has no WhatsApp or assistant-switch commands. End Live and select **Talk** for those.

In Talk or with supported direct voice control, say **“Which assistant am I using?”** or **“Switch to Gemini.”** Wait for the prompt, then say **“Confirm switch”** within 25 seconds. The target must already have a usable model and permission. Say **“Cancel”** to stay where you are. Provider names can sound similar, so listen to the name before confirming. A provider change clears recent conversation context. Separately saved direct-assistant memories have their own settings.

## WhatsApp

The normal Meta link remains the easiest option. Use the official app to link WhatsApp and the glasses, then say **“Hey Meta”** outside a Prism conversation. The official Meta account link cannot be transferred to direct control.

| Method | Setup | What happens |
| --- | --- | --- |
| Official draft | Install WhatsApp or WhatsApp Business. Allow contacts only for name lookup. | Use **WhatsApp** in Prism, review a recipient and text, then open the draft. Tap **Send** in WhatsApp. |
| Notification reply | Grant Android notification access only if comfortable. This permission can expose notifications from other apps. | With one matching reply-capable notification, say “Reply to Alex on WhatsApp saying I'm on my way.” Verify the readback and say “send it” or “cancel”. |
| Optional linked device | Use **WhatsApp → Link my WhatsApp** and review the warning. | Sends one-to-one text from your own linked number after confirmation. No separate server or Cody account is required. |

**The linked device is unofficial.** It uses [Whatsmeow](https://github.com/tulir/whatsmeow). A linked device can receive account data and act as you. [WhatsApp may restrict the use of unofficial clients](https://faq.whatsapp.com/378279804439436). Leave this option off if you want only the official app.

To opt in, enter your own full phone number starting with + and the country code. Request a code in Prism. In WhatsApp, open **Linked devices → Link a device → Link with phone number instead**. Enter only the code you requested yourself. Never give a code to another person. The library identifies the client as **Chrome (Android)**. Check the new entry yourself.

Try **“WhatsApp Alex saying I'm on my way.”** If multiple contacts match, use the exact name or an international number. Listen to the recipient, number ending and message. Say **“send it”** only when correct. A voice confirmation expires after 45 seconds. An official-app or manually composed draft lasts two minutes. Confirmation is tied to its source, draft and destination. A model's answer cannot authorise a send. Check WhatsApp before repeating an uncertain send. An accepted send does not establish delivery.

Use **Unlink device** to ask WhatsApp to sign out. Also check **Linked devices** in WhatsApp and revoke the entry there if necessary. **Forget local session** removes only the local data. Revoke the entry before clearing Prism's data or uninstalling.

## Optional direct control

Try Bluetooth Talk first. If you need the glasses' wake phrase to address the chosen provider, this is the experimental route. [Visor documents one active controller](https://github.com/macedonga/visor/blob/5a0525f2fbf21a1f806d998bfa961c0c296efa41/README.md#L182). Switching may require reconnecting or re-pairing. A first-time Meta sign-in for direct pairing is unavailable in this build. Prism cannot guarantee every stock feature while acting as controller.

1. Import pending media in Meta AI first. Record which account manages the glasses. Keep the official app for firmware and recovery. Set up and test the assistant in Prism before switching.
2. If you already have a working pairing in the [published Visor Android app](https://github.com/macedonga/visor/releases/latest), select your Wayfarers there. Otherwise read its setup requirements and decide whether changing the pairing is worth it. Stop if you cannot risk disrupting the current pairing or losing unimported media.
3. In Visor, open **Back up and restore**, turn on **Include keys and accounts**, then make a password-protected backup to a private local folder. This file may contain sensitive credentials. Keep the password and file private. Disconnect Visor before proceeding.
4. In Prism, choose **Glasses → Use a Visor pairing**. Choose your encrypted backup, enter its passphrase and review the serial ending. **Save pairing** only when the selected glasses are yours. Prism saves the active glasses pairing, omitting account logins, other devices and provider keys. This does not yet switch the controller. Remove the temporary file and empty its recycle bin when finished with it.
5. Close competing glasses connections. Choose **Switch to Prism**, confirm and grant Nearby devices. Wait for the direct connection. Check that the assistant is enabled. Try a short “Hey Meta” question before testing visual questions or recording. Firmware, language and voice settings affect behaviour. Use the physical capture button and the gallery of the app in control. Respect other people's privacy.
6. To return, end live sessions, let imports finish and select **Meta AI** on Prism's home screen. Reconnect in Meta AI if prompted. Use its WhatsApp settings to verify the original link. It may need to be linked again.

If direct control fails, stay in Meta mode and use Talk. Do not reset the glasses as a first troubleshooting step.
