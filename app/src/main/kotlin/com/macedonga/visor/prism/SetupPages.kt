// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.*
import com.macedonga.visor.PhoneAccessKey
import com.macedonga.visor.connection.GlassesService
import com.macedonga.visor.core.assistant.*
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.core.session.LinkState
import com.macedonga.visor.settings.AiConsentSheet
import com.macedonga.visor.settings.Need
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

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

internal val assistantOptions = listOf(Provider.CHATGPT, Provider.META, Provider.GEMINI, Provider.CLAUDE,
    Provider.GROK, Provider.OPENAI, Provider.GROQ, Provider.OPENROUTER, Provider.OPENAI_COMPATIBLE)

internal fun method(provider: Provider): String = when (provider) {
    Provider.CHATGPT -> "ChatGPT sign-in · eligible plan usage"
    Provider.GEMINI -> "Google AI Studio key"
    Provider.CLAUDE -> "Anthropic API key"
    Provider.META -> "Meta Model API key · Muse"
    Provider.OPENAI -> "Separate API billing · Live available"
    Provider.GROK -> "xAI key · Live available"
    Provider.GROQ -> "Groq API key"
    Provider.OPENROUTER -> "OpenRouter API key"
    Provider.OPENAI_COMPATIBLE -> "OpenAI-compatible endpoint"
}

@Composable
internal fun ProvidersPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val config by view.store.config.collectAsStateWithLifecycle()
    val consent by view.store.consent.collectAsStateWithLifecycle()
    val route by view.mode.route.collectAsStateWithLifecycle()
    val phone = route == Route.PHONE_GEMINI
    val active = if (phone) Provider.GEMINI else config.provider
    val primary = (listOf(Provider.CHATGPT, Provider.GEMINI, Provider.META, Provider.CLAUDE) + active).distinct()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shown = if (expanded) primary + assistantOptions.filterNot { it in primary } else primary
    Page("Assistant", back) {
        Group(Modifier.selectableGroup()) {
            shown.forEachIndexed { i, item ->
                if (i > 0) Rule(74.dp)
                val slot = view.store.previewProvider(item)
                val ready = slot.readyForVoice && consent[slot.service.id] == true
                val sub = when {
                    item == Provider.GEMINI && phone -> "Gemini app · Hey Google"
                    item == Provider.GEMINI && ready -> "API key saved"
                    item == Provider.GEMINI -> "Phone app or Google AI Studio"
                    ready -> if (item == Provider.CHATGPT) "Signed in" else "Saved"
                    item == Provider.META -> "Meta developer key"
                    item == Provider.CHATGPT -> "Sign in with ChatGPT"
                    else -> method(item)
                }
                AssistantChoice(item, item == active && (phone || config.enabled && ready), sub) {
                    if (item == Provider.GEMINI) open(GeminiKey)
                    else if (view.select(item, open)) back()
                }
            }
        }
        if (!expanded) Group {
            Detail(Icons.Plus, "More assistants", trailing = { Icon(Icons.ChevronDown, null, tint = Dim) }) { expanded = true }
        }
        Note("Tap an assistant to set it up or change its account. Your default phone assistant stays the same.")
    }
}

@Composable
internal fun DevicesPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val route by view.mode.route.collectAsStateWithLifecycle()
    val voice by view.talk.state.collectAsStateWithLifecycle()
    val headset by view.headset.target.collectAsStateWithLifecycle()
    val connection by view.connection.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val direct = route == Route.DIRECT
    val phone = route == Route.PHONE_GEMINI
    var connected by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        visible = true
        onPauseOrDispose { visible = false }
    }
    LaunchedEffect(visible, headset, direct) {
        while (visible && !direct && headset != null) {
            connected = headset?.audio(audioChoices(context)) != null
            delay(1500)
        }
    }
    val state = if (direct) connection.link == LinkState.READY else headset != null && connected
    Page("Glasses", back) {
        Wayfarers(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 328.dp).fillMaxWidth(), true, "Ray-Ban Meta Wayfarer")
        Text(LocalStyle.current.deviceName, style = Visor.type.title, color = White, fontSize = 23.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally))
        Note(when {
            state -> "Connected"
            !direct && headset == null -> "Not linked to Prism"
            else -> "Disconnected"
        }, Modifier.align(Alignment.CenterHorizontally), color = if (state) Mint else Dim)
        if (!direct && headset == null) Action("Pair glasses with Prism", icon = Icons.Glasses) {
            open(if (Need.NEARBY.granted(context)) BluetoothKey else PhoneAccessKey)
        }
        if (direct) Action("Glasses controls") { open(HomeKey) }
        Group {
            if (!direct && headset != null) {
                MenuRow(PrismGlyphs.Bluetooth, "Bluetooth pairing") {
                    open(if (voice.active) VoiceKey else if (Need.NEARBY.granted(context)) BluetoothKey else PhoneAccessKey)
                }
                Rule()
            }
            MenuRow(Icons.Camera, "Glasses camera") { open(VisionKey) }
            if (!direct) {
                Rule()
                MenuRow(Icons.Ear, if (phone) "Hey Google" else "Hands-free") {
                    open(if (phone) GeminiKey else if (voice.active) VoiceKey else PhoneAccessKey)
                }
            }
        }
        Group {
            MenuRow(Icons.Shield, "Setup & permissions") { open(PhoneAccessKey) }
            Rule()
            MenuRow(Icons.Settings, "Direct control") { open(ControllerKey) }
        }
        Note("Ray-Ban Meta · Gen 2 · RW4012", Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
internal fun ControllerPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val route by view.mode.route.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val connection by view.connection.state.collectAsStateWithLifecycle()
    val pairs by view.pairs.stored.collectAsStateWithLifecycle()
    val voice by view.talk.state.collectAsStateWithLifecycle()
    val owns = route == Route.DIRECT
    val paired = !pairs.isNullOrEmpty()
    val connected = owns && connection.link == LinkState.READY
    var warn by remember { mutableStateOf(false) }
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
    LifecycleResumeEffect(Unit) {
        view.pairs.refresh()
        onPauseOrDispose { }
    }
    Page("Direct control", back) {
        if (route == Route.PHONE_GEMINI && (paired || canEnroll)) {
            Note("Direct control uses " + config.provider.label + " in Prism. Your phone’s Gemini app can’t control the glasses camera or built-in wake phrase.")
            Group { MenuRow(Icons.Voice, "Choose a Prism assistant") { open(ProvidersKey) } }
        }
        if (voice.active) Action("Return to active session", icon = Icons.Voice) { open(VoiceKey) }
        Note(if (connected) "Glasses connected. Prism manages media and voice with " + config.provider.label + "."
            else if (owns && paired) "Waiting for the glasses. Tap to reconnect."
            else if (!paired && !canEnroll) "You need a backup from a previously authorised pair. Bluetooth voice works without one."
            else "Use Prism as the glasses controller for voice and camera access.")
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
                Rule()
                Detail(Icons.Ear, "Return to Bluetooth", "Disconnect direct control and keep your pairing saved.") {
                    if (view.mode.switch(Route.COMPANION)) open(PhoneAccessKey)
                }
            }
        } else Action(when {
            paired -> "Connect directly"
            canEnroll -> "Set up Prism on glasses"
            else -> "Import pairing backup"
        }, icon = Icons.Glasses, primary = false, enabled = !voice.active && pairs != null, onClick = chooseDirect)
        Note("The glasses accept one controller at a time. Finish any transfers before switching.")
    }
    if (warn) AlertDialog(
        onDismissRequest = { warn = false }, title = { Text("Switch glasses to Prism?") },
        text = { Text("Finish other imports before switching. " +
            (if (route == Route.PHONE_GEMINI) "Prism will switch from phone Gemini to " + config.provider.label + ". " else "") +
            (if (paired) "Prism will use your saved pairing. " else "Prism uses your Meta account to pair. ") +
            "Direct control replaces Bluetooth monitoring and can require pairing again.") },
        confirmButton = { TextButton(onClick = {
            warn = false
            if (Need.NEARBY.granted(context)) pair() else open(PhoneAccessKey)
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
        Provider.META -> listOf("muse-ember", "muse-spark")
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
    val route by view.mode.route.collectAsStateWithLifecycle()
    val signIn by view.plan.signIn.collectAsStateWithLifecycle()
    val shared by view.plan.notShared.collectAsStateWithLifecycle()
    val limited by view.plan.limited.collectAsStateWithLifecycle()
    val revoking by view.plan.revocationPending.collectAsStateWithLifecycle()
    val registered by view.plan.registered.collectAsStateWithLifecycle()
    val provider = config.provider
    val voice by view.talk.state.collectAsStateWithLifecycle()
    val credentialsAtRisk by credentialStorageProblem.collectAsStateWithLifecycle()
    val signed = provider == Provider.CHATGPT
    val custom = provider == Provider.OPENAI_COMPATIBLE
    val allowed = consent[config.service.id] == true
    var askConsent by remember { mutableStateOf(false) }
    var key by remember(provider) { mutableStateOf("") }
    var editKey by remember(provider) { mutableStateOf(false) }
    val configuring = !signed && (!config.hasModel || editKey)
    var url by remember(provider) { mutableStateOf(if (custom && config.baseUrl != "https://api.openai.com/v1") config.baseUrl else "") }
    var model by remember(provider, config.model) { mutableStateOf(config.model.ifBlank { provider.defaultModel }) }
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
            .onFailure { view.plan.cancel(); error = "Couldn’t open secure browser sign-in." }
    }
    LaunchedEffect(provider, allowed, config.chatGpt, config.apiKey, config.model, config.baseUrl, retry) {
        if (!allowed || !config.hasModel || custom || config.answerModel.isNotBlank()) {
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
    Page("Assistant account", back) {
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
        } else if (configuring) {
            when {
                custom -> Note("Enter the API base URL, including /v1 where needed. Keys require HTTPS.")
                provider == Provider.GEMINI -> Note("Paste a Google AI Studio key for hands-free replies. Google may charge for API use.")
                provider == Provider.META -> Note("Use a Meta Model API key for Muse. Your Meta AI history stays separate.")
                else -> Note("Use your provider’s API key. Requests may incur charges.")
            }
            if (custom) Field("Server URL", url, { url = it }, type = KeyboardType.Uri)
            Field(if (config.apiKey.isBlank()) "API key" else "Replace saved key", key, { key = it },
                hidden = true, type = KeyboardType.Password)
            var editModel by rememberSaveable(provider.name) { mutableStateOf(false) }
            if (custom || editModel) Field(if (custom) "Model ID" else "Model ID · optional", model, { model = it })
            else if (!config.readyForVoice || editKey) TextButton(onClick = { editModel = true }) {
                Text("Choose a specific model")
            }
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
                        model = model.trim().ifBlank { provider.defaultModel }, enabled = true) }
                    key = ""
                    editKey = false
                    retry++
                }
            }
            if (!custom) Action(if (provider == Provider.GEMINI) "Open Google AI Studio" else "Get an API key", primary = false) {
                runCatching { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(provider.keys)) }
                    .onFailure { error = "Couldn’t open the provider’s key page." }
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
        if (config.readyForVoice && allowed && !configuring) {
            Action(when {
                voice.automatic -> "Use " + provider.label
                route == Route.DIRECT -> "Use on glasses"
                else -> "Continue setup"
            }, icon = Icons.Check) {
                view.mode.selectProvider(provider)
                open(when {
                    voice.automatic -> PrismKey
                    route == Route.DIRECT -> DevicesKey
                    else -> PhoneAccessKey
                })
            }
        }
        if (!signed && config.hasModel && !editKey) Group {
            MenuRow(Icons.Plug, if (custom) "Edit connection" else "Change API key") { editKey = true }
        }
        if (custom || config.hasModel) Group {
            if (config.readyForVoice && allowed && !configuring && !voice.active) {
                MenuRow(Icons.Voice, "Try a conversation") {
                    view.mode.selectProvider(provider)
                    open(VoiceKey)
                }
                Rule()
            }
            MenuRow(Icons.Settings, "Advanced settings") { open(AssistantSettingsKey) }
        }
    }
    if (askConsent) AiConsentSheet(config.service) { view.store.answer(config.service, it); askConsent = false }
    if (confirming) AlertDialog(onDismissRequest = { confirming = false }, title = { Text("Sign out of ChatGPT?") },
        text = { Text("This removes Prism’s sign-in from this phone.") },
        confirmButton = { TextButton(onClick = { view.plan.signOut(); confirming = false }) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } })
}
