// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.macedonga.visor.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.*
import com.macedonga.visor.connection.GlassesService
import com.macedonga.visor.core.assistant.*
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.core.session.LinkState
import com.macedonga.visor.settings.AiConsentSheet
import com.macedonga.visor.settings.Need
import com.macedonga.visor.settings.openAppPage
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlinx.coroutines.CancellationException

private class PrivacyUse(val wasSecure: Boolean, var users: Int = 0)
private val protectedWindows = java.util.WeakHashMap<android.view.Window, PrivacyUse>()

@Composable
internal fun PrivateScreen() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val use = window?.let {
            protectedWindows.getOrPut(it) { PrivacyUse(it.attributes.flags and flag != 0) }
        }
        if (use != null) {
            use.users++
            window.addFlags(flag)
        }
        onDispose {
            if (use != null && --use.users == 0) {
                if (!use.wasSecure) window.clearFlags(flag)
                protectedWindows.remove(window)
            }
        }
    }
}

@Composable
internal fun Field(
    label: String, value: String, change: (String) -> Unit, hidden: Boolean = false,
    type: KeyboardType = KeyboardType.Text, lines: Int = 1,
) {
    OutlinedTextField(value = value, onValueChange = change, label = { Text(label) },
        singleLine = lines == 1, maxLines = lines, minLines = if (lines == 1) 1 else 2,
        shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth(),
        textStyle = Visor.type.body, keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Ice, unfocusedBorderColor = Soft,
            focusedLabelColor = Ice, unfocusedLabelColor = Dim, cursorColor = Ice))
}

private val options = listOf(null, Provider.CHATGPT, Provider.GEMINI, Provider.CLAUDE, Provider.OPENAI, Provider.GROK,
    Provider.GROQ, Provider.OPENROUTER, Provider.OPENAI_COMPATIBLE)

internal fun method(provider: Provider?): String = when (provider) {
    null -> "Original wake word, camera and WhatsApp"
    Provider.CHATGPT -> "ChatGPT sign-in · eligible plan usage"
    Provider.GEMINI -> "Google AI Studio key · Live available"
    Provider.CLAUDE -> "Anthropic API key"
    Provider.OPENAI -> "Separate API billing · Live available"
    Provider.GROK -> "xAI key · Live available"
    Provider.GROQ -> "Groq API key"
    Provider.OPENROUTER -> "OpenRouter API key"
    Provider.OPENAI_COMPATIBLE -> "OpenAI-compatible endpoint"
}

@Composable
internal fun ProvidersPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val config by view.store.config.collectAsStateWithLifecycle()
    val route by view.mode.route.collectAsStateWithLifecycle()
    Page("Choose an assistant", back) {
        Note("You can switch at any time. Each provider keeps its own model and sign-in on this phone.")
        Note("In Hands-free, Talk or direct glasses mode, say “Switch to Gemini”, then “Confirm switch”. Set up the new assistant first.")
        Group(Modifier.selectableGroup()) {
            options.forEachIndexed { i, item ->
                if (i > 0) Rule()
                AssistantChoice(item, item == config.provider.takeUnless { route == Route.META }, subtitle = method(item)) {
                    view.select(item, open)
                }
            }
        }
        Detail(Icons.Phone, "Open Gemini on Android", "Use Google’s own WhatsApp integration if it’s enabled.") {
            // Launch is supplied by the phone. The Gemini API key is unrelated.
            context.launchApp("com.google.android.apps.bard")
        }
    }
}

@Composable
internal fun DevicesPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val route by view.mode.route.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val connection by view.connection.state.collectAsStateWithLifecycle()
    val pairs by view.pairs.stored.collectAsStateWithLifecycle()
    val voice by view.talk.state.collectAsStateWithLifecycle()
    val headset by view.headset.target.collectAsStateWithLifecycle()
    val owns = route == Route.DIRECT
    val paired = !pairs.isNullOrEmpty()
    val connected = owns && connection.link == LinkState.READY
    var warn by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val chooseDirect = {
        if (voice.active) open(VoiceKey)
        else if (!paired && !canEnroll) open(TransferKey)
        else if (connected) open(HomeKey)
        else warn = true
    }
    val pair = {
        if (!paired && !canEnroll) open(TransferKey)
        else {
            view.mode.switch(Route.DIRECT)
            if (paired) {
                GlassesService.reconnect(context)
                open(HomeKey)
            } else open(OnboardingKey(welcome = true))
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Need.NEARBY.granted(context)) pair() else denied = true
    }
    LifecycleResumeEffect(Unit) {
        view.pairs.refresh()
        if (Need.NEARBY.granted(context)) denied = false
        onPauseOrDispose { }
    }
    Page("Glasses", back) {
        Image(painterResource(R.drawable.prism_wayfarer), "Wayfarer Gen 2",
            Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(.79f).heightIn(max = 164.dp))
        Text("Ray-Ban Meta Wayfarer", style = Visor.type.title, color = White, fontSize = 25.sp)
        Note("Gen 2  ·  RW4012", color = Ice)
        if (voice.active) Action(if (voice.automatic) "Manage auto-listening" else "Return to active session",
            icon = Icons.Voice) { open(VoiceKey) }
        else Action(if (headset != null) "Set up “Hey Meta”" else "Pair glasses with Prism", icon = Icons.Glasses) {
            open(if (headset != null) HandsFreeKey else BluetoothKey)
        }
        Group {
            Detail(Icons.Ear, "Hands-free", "Say “Hey Meta” over Bluetooth. Choose automatic start when your glasses connect.",
                tint = Lilac) { open(if (voice.active) VoiceKey else HandsFreeKey) }
            Rule()
            Detail(Icons.Plug, "Bluetooth pairing", headset?.name ?: "Find glasses or use a connected pair.") {
                open(if (voice.active) VoiceKey else BluetoothKey)
            }
            Rule()
            Detail(Icons.Chat, "WhatsApp", "Choose how to send and reply.", tint = Mint) { open(MessagesKey) }
            Rule()
            Detail(Icons.Glasses, "Meta AI", "Use the original assistant, camera imports and native WhatsApp. Enable the wake phrase in Meta AI.") {
                if (voice.active) open(VoiceKey)
                else if (view.mode.switch(Route.META)) context.launchApp(META_PACKAGE)
            }
        }
        Section("Advanced device control")
        Note(if (connected) "Connected to " + config.provider.label + ". Prism manages media and voice."
            else if (owns && paired) "Waiting for the glasses. Tap to reconnect."
            else if (!paired && !canEnroll) "Optional. Import an existing controller backup for camera access inside Prism. Bluetooth voice works without a backup."
            else "Use Prism as the glasses controller for voice and camera access.")
        if (denied) {
            Note("Nearby devices permission is required for a direct connection.")
            Action("Open app permissions", primary = false) { openAppPage(context) }
        }
        if (owns && paired) {
            Action(if (connected) "Manage glasses" else "Reconnect glasses", icon = Icons.Glasses) {
                if (connected) open(HomeKey) else warn = true
            }
            Group {
                Detail(Icons.Camera, "Camera and live view", "Take a picture, record or start a live session.") { open(LiveKey) }
                Rule()
                Detail(Icons.Gallery, "Photos and videos", "Open your Prism gallery.") { open(MediaKey) }
                Rule()
                Detail(Icons.Settings, "Glasses settings") { open(SettingsKey) }
            }
        } else Action(when {
            paired -> "Switch to Prism"
            canEnroll -> "Set up Prism on glasses"
            else -> "Use a Visor pairing"
        }, icon = Icons.Glasses, primary = false, enabled = !voice.active && pairs != null, onClick = chooseDirect)
        Note("The glasses accept one controller at a time. Switching can require reconnecting or pairing again in the app you choose.")
    }
    if (warn) AlertDialog(
        onDismissRequest = { warn = false }, title = { Text("Switch glasses to Prism?") },
        text = { Text("Finish importing photos in Meta AI first. Close Meta AI to avoid competing connections. " +
            (if (paired) "Prism will use the saved pairing. " else "Prism uses your Meta account to pair. ") +
            "Native WhatsApp linking stays with Meta AI. " +
            "You can switch back here, though Meta may ask you to reconnect.") },
        confirmButton = { TextButton(onClick = {
            warn = false
            if (Need.NEARBY.granted(context)) pair() else ask.launch(Need.NEARBY.ask(context))
        }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { warn = false }) { Text("Cancel") } },
    )
}

internal fun preferredModel(models: List<ModelInfo>, provider: Provider): String? {
    val available = models.filterNot { m ->
        val id = m.id.lowercase()
        isLiveModelId(id) || listOf("embedding", "tts", "transcribe", "image", "whisper", "moderation", "audio", "video", "rerank").any { it in id }
    }
    val faster = when (provider) {
        Provider.CHATGPT, Provider.OPENAI -> listOf("mini", "instant", "fast")
        Provider.GEMINI -> listOf("flash")
        Provider.CLAUDE -> listOf("haiku")
        else -> listOf("fast", "mini", "instant")
    }
    return available.firstOrNull { m -> faster.any { token -> m.id.contains(token, true) } }?.id
        ?: available.firstOrNull()?.id
}

@Composable
internal fun AccountPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val config by view.store.config.collectAsStateWithLifecycle()
    val consent by view.store.consent.collectAsStateWithLifecycle()
    val signIn by view.plan.signIn.collectAsStateWithLifecycle()
    val shared by view.plan.notShared.collectAsStateWithLifecycle()
    val limited by view.plan.limited.collectAsStateWithLifecycle()
    val revoking by view.plan.revocationPending.collectAsStateWithLifecycle()
    val registered by view.plan.registered.collectAsStateWithLifecycle()
    val provider = config.provider
    val credentialsAtRisk by credentialStorageProblem.collectAsStateWithLifecycle()
    val signed = provider == Provider.CHATGPT
    val custom = provider == Provider.OPENAI_COMPATIBLE
    val allowed = consent[config.service.id] == true
    var askConsent by remember { mutableStateOf(false) }
    var key by remember(provider) { mutableStateOf("") }
    var url by remember(provider) { mutableStateOf(if (custom && config.baseUrl != "https://api.openai.com/v1") config.baseUrl else "") }
    var model by remember(provider, config.model) { mutableStateOf(config.model) }
    var error by remember(provider) { mutableStateOf("") }
    var listStatus by remember(provider) { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var confirming by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf("") }
    PrivateScreen()
    LifecycleResumeEffect(Unit) {
        view.plan.leftBrowser()
        onPauseOrDispose { }
    }
    LaunchedEffect(signIn) {
        val waiting = signIn as? ChatGptPlan.SignIn.Waiting ?: return@LaunchedEffect
        if (opened == waiting.url) return@LaunchedEffect
        opened = waiting.url
        view.plan.pageOpened(waiting.url)
        runCatching { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(waiting.url)) }
            .onFailure { view.plan.cancel(); error = "Install a browser to sign in." }
    }
    LaunchedEffect(provider, allowed, config.chatGpt, config.apiKey, config.model, config.baseUrl, retry) {
        if (!allowed || !config.hasModel || custom || config.model.isNotBlank()) {
            listStatus = ""
            return@LaunchedEffect
        }
        listStatus = "Finding a fast model…"
        try {
            val models = listModels(config, view.plan)
            val best = preferredModel(models, provider)
            if (!best.isNullOrBlank()) {
                view.store.update { if (it.provider == provider && it.model.isBlank()) it.copy(model = best) else it }
                listStatus = ""
            } else listStatus = "No chat model found. Choose a model in advanced settings."
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            listStatus = "Couldn’t list models. Check your connection and account."
        }
    }
    Page(provider.label, back, { RoundAction(Icons.Settings, "Advanced assistant settings") { open(AssistantSettingsKey) } }) {
        Group {
            Row(Modifier.padding(19.dp), verticalAlignment = Alignment.CenterVertically) {
                ProviderSymbol(provider, 42.dp)
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(provider.label, style = Visor.type.heading, color = White)
                    Note(method(provider))
                }
            }
        }
        if (credentialsAtRisk) Note("Android couldn’t protect or load saved credentials. New credentials may only work until Prism closes.", color = Visor.colors.signal)
        if (signed) {
            if (revoking) Detail(Icons.Shield, "Remote sign-out not confirmed",
                "The local session was removed. Check connected apps in ChatGPT settings if this persists.") {
                context.launchSafely(Intent(Intent.ACTION_VIEW, Uri.parse(CHATGPT_USAGE)))
            }
            if (config.chatGpt.isBlank()) {
                Note("Approve plan sharing in the browser. Eligible answers use your ChatGPT allowance, which can be shared with Codex. Your ChatGPT history stays separate.")
                val busy = signIn is ChatGptPlan.SignIn.Waiting || signIn is ChatGptPlan.SignIn.Finishing
                Action(if (busy) "Cancel sign-in" else "Sign in with ChatGPT") {
                    if (busy) view.plan.cancel() else { error = ""; view.plan.start() }
                }
                if (registered && !busy) Action("Use another account", primary = false) { view.plan.startAnew() }
                val failure = signIn as? ChatGptPlan.SignIn.Failed
                if (failure != null) Note(when (failure.why) {
                    ChatGptPlan.Why.DECLINED -> "Sign-in cancelled."
                    ChatGptPlan.Why.NOT_ELIGIBLE -> "Plan sharing wasn’t granted. Check account eligibility and usage permissions."
                    ChatGptPlan.Why.EXPIRED -> "The sign-in expired. Try again."
                    ChatGptPlan.Why.OTHER -> "Couldn’t sign in. Check the browser and try again."
                })
            } else {
                Note("Using ChatGPT plan · ${config.chatGpt}", color = Mint)
                if (limited || shared) Note(if (limited) "Your plan usage limit was reached." else "Allow Prism to use your plan in Usage settings.")
                Group {
                    Detail(Icons.Pulse, "Manage usage", "Review Prism’s allowance in ChatGPT.") {
                        context.launchSafely(Intent(Intent.ACTION_VIEW, Uri.parse(CHATGPT_USAGE)))
                    }
                    Rule()
                    Detail(Icons.Close, "Sign out of ChatGPT") { confirming = true }
                }
            }
        } else {
            Note(if (custom) "Use the server’s API base URL, including /v1 where needed. Keys require HTTPS."
                 else "Prism saves your key using Android Keystore. Your provider may charge for requests.")
            if (custom) Field("Server URL", url, { url = it }, type = KeyboardType.Uri)
            Field(if (config.apiKey.isBlank()) "API key" else "Replace saved key", key, { key = it },
                hidden = true, type = KeyboardType.Password)
            Field(if (custom) "Model ID" else "Model ID · optional", model, { model = it })
            Action("Save connection", icon = Icons.Check, primary = !config.readyForVoice) {
                val uri = Uri.parse(url.trim())
                val changed = custom && url.trim() != config.baseUrl
                val secret = key.trim().ifEmpty { if (changed) "" else config.apiKey }
                error = when {
                    custom && (uri.host.isNullOrBlank() || uri.userInfo != null || uri.query != null || uri.fragment != null ||
                        uri.scheme !in setOf("https", "http")) -> "Enter a complete server URL without credentials or parameters."
                    custom && uri.scheme != "https" && secret.isNotBlank() -> "Keys require HTTPS."
                    custom && model.isBlank() -> "Enter the server’s model ID."
                    !custom && secret.isBlank() -> "Enter your API key."
                    else -> ""
                }
                if (error.isEmpty()) {
                    view.store.update { it.copy(apiKey = secret, baseUrl = if (custom) url.trim() else it.baseUrl,
                        model = model.trim(), enabled = true) }
                    key = ""
                    retry++
                }
            }
            if (!custom) Action("Get a ${provider.label} key", primary = false) {
                context.launchSafely(Intent(Intent.ACTION_VIEW, Uri.parse(provider.keys)))
            }
        }
        if (error.isNotBlank()) Note(error, color = Visor.colors.signal)
        if (listStatus.isNotEmpty()) {
            Note(listStatus)
            if (!listStatus.endsWith("…")) Action("Try again", primary = false) { retry++ }
        }
        if (config.hasModel && !allowed && config.service.id in consent) {
            Action("Review sharing permission", icon = Icons.Shield) { askConsent = true }
        }
        if (config.readyForVoice && allowed) {
            Detail(Icons.Bolt, "Voice model", config.answerModel) { open(AssistantSettingsKey) }
            Action("Talk to ${provider.label}", icon = Icons.Voice) { view.mode.selectProvider(provider); open(VoiceKey) }
            Action("Use on glasses", primary = false, icon = Icons.Glasses) {
                view.mode.selectProvider(provider)
                open(when {
                    view.mode.route.value == Route.DIRECT -> DevicesKey
                    view.headset.target.value != null -> HandsFreeKey
                    else -> BluetoothKey
                })
            }
        }
        Group {
            Detail(Icons.Settings, "Advanced settings", "Models, voice, languages, Live AI and custom instructions") { open(AssistantSettingsKey) }
            if (provider == Provider.GEMINI) {
                Rule()
                Detail(Icons.Phone, "Open Gemini on Android", "Google’s phone assistant uses its own account and permissions.") {
                    context.launchApp("com.google.android.apps.bard")
                }
            }
        }
    }
    if (askConsent) AiConsentSheet(config.service) { view.store.answer(config.service, it); askConsent = false }
    if (confirming) AlertDialog(onDismissRequest = { confirming = false }, title = { Text("Sign out of ChatGPT?") },
        text = { Text("This removes Prism’s sign-in from this phone.") },
        confirmButton = { TextButton(onClick = { view.plan.signOut(); confirming = false }) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } })
}
