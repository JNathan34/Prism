// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.os.SystemClock
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.*
import com.macedonga.visor.R
import com.macedonga.visor.connection.GlassesService
import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.core.assistant.ChatGptPlan
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.core.connection.GlassesConnection
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.core.session.LinkState
import com.macedonga.visor.pairs.Pairs
import com.macedonga.visor.settings.Need
import com.macedonga.visor.ui.VisorIcons as Icons
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.Serializable

@Serializable data object PrismKey : NavKey
@Serializable data object DevicesKey : NavKey
@Serializable data object BluetoothKey : NavKey
@Serializable data object HandsFreeKey : NavKey
@Serializable data object TransferKey : NavKey
@Serializable data object VoiceKey : NavKey
@Serializable data object ProvidersKey : NavKey
@Serializable data object AccountKey : NavKey
@Serializable data object MessagesKey : NavKey
@Serializable data object OptionsKey : NavKey
@Serializable data object LibraryKey : NavKey
@Serializable data object CreditsKey : NavKey
@Serializable data object NoticesKey : NavKey
@Serializable data object VoiceTermsKey : NavKey
@Serializable data object SoundKey : NavKey
@Serializable data object StyleKey : NavKey

@HiltViewModel
class PrismViewModel @Inject constructor(
    @ApplicationContext private val app: Context,
    val mode: PrismMode, val store: AssistantConfigStore, val plan: ChatGptPlan,
    val connection: GlassesConnection, val pairs: Pairs, val talk: TalkController,
    val outbox: WhatsAppOutbox, val transfer: PairingTransfer,
    val nearby: com.macedonga.visor.setup.NearbyGlasses, val headset: HeadsetPreference,
    val vision: GlassesVision,
) : ViewModel() {
    init { pairs.refresh() }

    // Never persist an Android audio port ID. It can identify a different device after reconnect.
    private var oneUse: AudioChoice? = null
    internal fun chooseAudio(device: AudioChoice) {
        if (!device.bluetooth) return
        oneUse = if (headset.save(device.identity, device.name)) null else device
    }

    internal fun takeOneUse(): AudioChoice? = oneUse.also { oneUse = null }

    private var returnProvider: Provider? = null
    private var returnToPhone = false

    fun usePhoneGemini(): Boolean {
        if (!mode.switch(Route.PHONE_GEMINI)) return false
        talk.stop()
        oneUse = null
        returnToPhone = false
        returnProvider = null
        return true
    }

    fun accountClosed() {
        val previous = returnProvider
        val restorePhone = returnToPhone
        returnToPhone = false
        returnProvider = null
        val current = store.config.value
        if (current.readyForVoice && store.allows(current.service)) return
        if (restorePhone) {
            if (previous != null) store.useAssistant(previous)
            mode.switch(Route.PHONE_GEMINI)
            return
        }
        if (previous == null) return
        val saved = store.previewProvider(previous)
        if (saved.readyForVoice && store.allows(saved.service)) mode.selectProvider(previous)
    }

    /** Returns true when a saved account was selected and there is no setup page to show. */
    fun select(provider: Provider, open: (NavKey) -> Unit): Boolean {
        val session = talk.state.value
        if (session.active && !session.automatic) {
            open(VoiceKey)
            return false
        }
        val before = store.config.value
        val fromPhone = mode.route.value == Route.PHONE_GEMINI
        val same = !fromPhone && mode.route.value != Route.META && before.provider == provider
        val next = store.previewProvider(provider)
        returnToPhone = fromPhone && (!next.readyForVoice || !store.allows(next.service))
        returnProvider = if (returnToPhone) before.provider else before.provider.takeIf {
            !same && before.enabled && before.readyForVoice && store.allows(before.service) &&
                (!next.readyForVoice || !store.allows(next.service))
        }
        mode.selectProvider(provider)
        val config = store.config.value
        if (same || !config.readyForVoice || !store.allows(config.service)) {
            open(AccountKey)
            return false
        }
        return true
    }

    fun reconnect() {
        if (app.directGlasses() && !GlassesService.stoppedByUser && !connection.running.value &&
            !pairs.stored.value.isNullOrEmpty()) runCatching { GlassesService.start(app) }
    }
}

internal data class HomeState(
    val route: Route, val selected: Provider?, val ready: Boolean,
    val connected: Boolean, val battery: Long?, val hasPair: Boolean, val calling: Boolean, val draft: Boolean,
    val handsFree: Boolean = false, val savedBluetooth: Boolean = false, val testOnly: Boolean = false,
    val automatic: Boolean = false, val waiting: Boolean = false, val paused: Boolean = false,
    val phase: VoicePhase = VoicePhase.IDLE, val standby: Standby? = null,
    val launcher: Boolean = false, val permissions: Boolean = false,
)

@Composable
fun PrismRoute(view: PrismViewModel, open: (NavKey) -> Unit) {
    val context = LocalContext.current
    val route by view.mode.route.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val consent by view.store.consent.collectAsStateWithLifecycle()
    val connection by view.connection.state.collectAsStateWithLifecycle()
    val pairs by view.pairs.stored.collectAsStateWithLifecycle()
    val voice by view.talk.state.collectAsStateWithLifecycle()
    val draft by view.outbox.draft.collectAsStateWithLifecycle()
    val preferred by view.headset.target.collectAsStateWithLifecycle()
    val phone = route == Route.PHONE_GEMINI
    val ready = phone || config.readyForVoice && config.enabled && consent[config.service.id] == true
    val direct = route == Route.DIRECT
    var visible by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(false) }
    var bluetooth by remember { mutableStateOf(false) }
    var launcher by remember { mutableStateOf(false) }
    LifecycleResumeEffect(route, pairs) {
        visible = true
        allowed = if (phone) context.voiceAccess(Need.NEARBY) else voiceNeeds.all(context::voiceAccess)
        launcher = phone && context.geminiLauncher() != null
        view.reconnect()
        view.outbox.expire()
        onPauseOrDispose { visible = false }
    }
    LaunchedEffect(visible, direct, preferred, voice.waiting) {
        if (visible && !direct && preferred != null) {
            while (isActive) {
                bluetooth = preferred?.audio(audioChoices(context)) != null
                delay(1800)
            }
        } else bluetooth = false
    }
    val connected = if (direct) connection.link == LinkState.READY else bluetooth
    val state = HomeState(route, if (phone) Provider.GEMINI else config.provider, ready, connected,
        connection.device?.battery?.percent?.takeIf { direct && connected },
        !pairs.isNullOrEmpty(), voice.active, draft?.let { it.expires > SystemClock.elapsedRealtime() } == true,
        voice.active && voice.handsFree, preferred != null, voice.testOnly, voice.automatic && voice.active,
        voice.waiting, voice.muted, voice.phase, voice.standby, launcher, allowed)
    PrismHome(state, open) { action ->
        when (action) {
            HomeAction.SETUP -> open(PhoneAccessKey)
            HomeAction.DEVICE -> open(if (direct && state.hasPair) HomeKey else DevicesKey)
            HomeAction.CONVERSATION -> open(VoiceKey)
            HomeAction.ACCOUNT -> open(AccountKey)
            HomeAction.PAUSE, HomeAction.RESUME -> {
                val current = view.talk.state.value
                if (current.active && current.automatic && current.muted == (action == HomeAction.RESUME)) view.talk.toggleMute()
            }
            HomeAction.GEMINI -> if (!context.openPhoneGemini()) open(GeminiKey)
            HomeAction.GOOGLE_SETTINGS -> open(GeminiKey)
        }
    }
}

internal enum class HomeAction(val title: String) {
    SETUP("Set up Prism"), DEVICE("Manage glasses"), CONVERSATION("Open conversation"),
    ACCOUNT("Check account"), PAUSE("Pause listening"), RESUME("Resume listening"),
    GEMINI("Open Gemini"), GOOGLE_SETTINGS("Gemini settings")
}

internal data class HomePrompt(
    val title: String, val detail: String, val action: HomeAction, val button: String = action.title,
)

/** One visible next step. A phone assistant is never presented as a Prism microphone session. */
internal fun HomeState.prompt(phrase: String): HomePrompt {
    val provider = selected?.label ?: "your assistant"
    if (route == Route.DIRECT && !calling) return when {
        !ready -> HomePrompt("Finish voice setup", "Connect an assistant to your glasses.", HomeAction.ACCOUNT)
        !connected -> HomePrompt("Waiting for glasses", "Put them on to reconnect.", HomeAction.DEVICE)
        else -> HomePrompt("Say “Hey Meta”", provider + " · Direct connection", HomeAction.DEVICE)
    }
    if (route == Route.PHONE_GEMINI) return when {
        !savedBluetooth -> HomePrompt("Say “Hey Google”", "Use Voice Match near your phone. Link your glasses to see their status.", HomeAction.SETUP, "Link glasses")
        !permissions -> HomePrompt("Check Bluetooth access", "Allow nearby devices to see your glasses here.", HomeAction.SETUP, "Review access")
        !connected -> HomePrompt("Waiting for glasses", "Put them on and select them in Media output.", HomeAction.DEVICE, "Check connection")
        else -> HomePrompt("Say “Hey Google”", "Gemini listens on your phone with Voice Match.",
            if (launcher) HomeAction.GEMINI else HomeAction.GOOGLE_SETTINGS)
    }
    if (!savedBluetooth && !calling) return HomePrompt("Connect your glasses",
        "Start with Bluetooth. You can set up voice later.", HomeAction.SETUP)
    if (!calling) return when {
        !ready || !permissions -> HomePrompt("Set up voice", "Choose how to ask questions through your glasses.", HomeAction.SETUP, "Continue setup")
        else -> HomePrompt("Hands-free is off", "Set up “" + phrase + "” to listen on connect.", HomeAction.SETUP, "Set up hands-free")
    }
    if (testOnly) return HomePrompt("Offline test", "Check the phone mic and glasses audio.", HomeAction.CONVERSATION, "Return to test")
    if (standby == Standby.SETUP) return HomePrompt("Connect $provider", "Your microphone is off.", HomeAction.ACCOUNT)
    if (paused && automatic) return HomePrompt("Listening paused", "Your phone microphone is off.", HomeAction.RESUME)
    val next = if (automatic) HomeAction.PAUSE else HomeAction.CONVERSATION
    if (waiting) return when (standby) {
        Standby.BUSY -> HomePrompt("On a call", "Listening will resume after your call.", next)
        Standby.SYSTEM_MUTED -> HomePrompt("Microphone off", "Turn on mic access in Android.", next)
        Standby.BLOCKED -> HomePrompt("Check media audio", "Prism will try to reconnect.", HomeAction.CONVERSATION, "Check connection")
        Standby.RETRYING, Standby.SETTLING -> HomePrompt("Connecting…", "Checking your glasses audio.", next)
        else -> HomePrompt("Waiting for glasses", "Listening starts when they connect.", next)
    }
    val title = when {
        paused -> "Microphone muted"
        phase == VoicePhase.LOOKING -> "Looking through your glasses"
        phase == VoicePhase.THINKING -> "Thinking…"
        phase == VoicePhase.SPEAKING -> "Speaking"
        phase == VoicePhase.LISTENING -> "Listening…"
        phase == VoicePhase.ARMED -> "Say “$phrase”"
        else -> "Getting ready…"
    }
    val detail = when {
        paused -> "Open the conversation to unmute."
        phase == VoicePhase.LOOKING -> "Taking one photo for $provider."
        phase == VoicePhase.SPEAKING -> "Reply from $provider"
        phase == VoicePhase.THINKING -> "Waiting for $provider"
        else -> "$provider uses your phone mic."
    }
    return HomePrompt(title, detail, next)
}

@Composable
internal fun PrismHome(state: HomeState, open: (NavKey) -> Unit, primary: (HomeAction) -> Unit) {
    val style = LocalStyle.current
    val font = LocalDensity.current.fontScale
    val prompt = state.prompt(style.phrase)
    val device = {
        open(when {
            state.route == Route.DIRECT && state.hasPair -> HomeKey
            !state.savedBluetooth && state.route != Route.DIRECT -> PhoneAccessKey
            else -> DevicesKey
        })
    }
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(Modifier.widthIn(max = 660.dp).fillMaxSize()) {
            val compact = maxHeight < 755.dp || font > 1.25f
            val landscape = maxWidth >= 535.dp && maxHeight < 530.dp && font < 1.5f
            val large = !landscape && (font > 1.35f || maxWidth < 337.dp)
            val pad = if (maxWidth < 360.dp) 16.dp else 23.dp
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = pad, end = 12.dp).heightIn(min = if (compact) 58.dp else 68.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Brand(28.dp)
                    Text("Prism", Modifier.weight(1f).padding(start = 7.dp), style = Visor.type.title, color = White,
                        fontSize = 23.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.55).sp)
                    RoundAction(PrismGlyphs.Settings, "Settings", Modifier.background(Glass, CircleShape)) { open(OptionsKey) }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val height = maxHeight
                    val inset = maxWidth == 660.dp
                    if (landscape) {
                        Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = height),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { DeviceCard(state, true, inset = true, onClick = device) }
                            Box(Modifier.weight(1f)) { HomeVoice(state, prompt, true, primary) }
                        }
                    } else {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = height)
                            .padding(vertical = if (compact) 10.dp else 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceEvenly) {
                            DeviceCard(state, compact, inset = inset, onClick = device)
                            Spacer(Modifier.height(if (compact) 12.dp else 24.dp))
                            HomeVoice(state, prompt, compact, primary)
                        }
                    }
                }
                NavigationStrip(state, large, open)
            }
        }
    }
}

/** Show the selected frame and its current connection. */
@Composable
internal fun DeviceCard(state: HomeState, compact: Boolean, preview: String? = null, inset: Boolean = false, onClick: () -> Unit) {
    val style = LocalStyle.current
    val paired = if (state.route == Route.DIRECT) state.hasPair else state.savedBluetooth
    val status = when {
        state.connected -> "Connected"
        paired -> "Disconnected"
        else -> "Not linked to Prism"
    }
    val show = if (preview == null) Modifier.clickable(role = Role.Button, onClickLabel = "Glasses details", onClick = onClick)
        else Modifier
    Column(Modifier.fillMaxWidth().then(show), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Ray-Ban Meta", style = Visor.type.label, fontWeight = FontWeight.Medium,
            fontSize = 14.sp, color = Dim, letterSpacing = .15.sp)
        Text(preview ?: style.deviceName, Modifier.padding(horizontal = 20.dp, vertical = 5.dp),
            color = White, style = Visor.type.title, fontSize = if (compact) 25.sp else 30.sp, lineHeight = 35.sp,
            fontWeight = FontWeight.SemiBold, letterSpacing = (-.52).sp, textAlign = TextAlign.Center)
        if (preview == null) Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 3.dp)) {
            Box(Modifier.size(7.dp).background(if (state.connected) Mint else Soft, CircleShape))
            Text(status, Modifier.padding(start = 8.dp), color = if (state.connected) Mint else Dim,
                style = Visor.type.label, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            if (state.battery != null) {
                Icon(Icons.Battery, null, Modifier.padding(start = 15.dp).size(20.dp), tint = Dim)
                Text(state.battery.toString() + "%", Modifier.padding(start = 5.dp), color = Dim, style = Visor.type.label)
            }
        }
        val enlarged = LocalDensity.current.fontScale > 1.35f
        Wayfarers(Modifier.fillMaxWidth(if (enlarged) .68f else 1f), compact,
            bounded = enlarged || inset || preview != null)
    }
}

@Composable
internal fun Wayfarers(modifier: Modifier, compact: Boolean, description: String? = null, bounded: Boolean = true) {
    val finish = LocalStyle.current.finish
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val height = (maxWidth * if (compact) .55f else .68f).coerceIn(108.dp, 362.dp)
        Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val focus = Offset(center.x, size.height * .51f)
                val radius = size.width * if (bounded) .5f else .71f
                scale(1f, size.height * .5f / radius, focus) {
                    drawCircle(Brush.radialGradient(
                        0f to finish.shade.copy(.64f), .33f to finish.shade.copy(.44f),
                        .62f to finish.shade.copy(.18f), .84f to finish.shade.copy(.038f),
                        1f to finish.shade.copy(0f), center = focus, radius = radius),
                        radius = radius, center = focus)
                }
                val shelf = Offset(center.x, size.height * .64f)
                scale(1f, .17f * size.height / radius, shelf) {
                    drawCircle(Brush.radialGradient(
                        0f to finish.light.copy(.49f), .58f to finish.light.copy(.14f),
                        1f to finish.light.copy(0f), center = shelf, radius = radius), radius, shelf)
                }
                val floor = Offset(center.x, size.height * if (compact) .85f else .81f)
                scale(1f, .09f, floor) {
                    drawCircle(Brush.radialGradient(listOf(Ink.copy(.68f), Ink.copy(.3f), Ink.copy(0f)),
                        floor, size.width * .37f), size.width * .37f, floor)
                }
            }
            Image(painterResource(R.drawable.prism_wayfarer), description, Modifier.fillMaxWidth(.866f)
                .height(height * .70f), contentScale = ContentScale.Fit)
        }
    }
}

@Composable
private fun HomeVoice(state: HomeState, prompt: HomePrompt, compact: Boolean, primary: (HomeAction) -> Unit) {
    val accent = LocalStyle.current.finish.accent
    val changing = state.phase == VoicePhase.SPEAKING || state.phase == VoicePhase.LISTENING
    val largeText = LocalDensity.current.fontScale > 1.3f
    Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = if (compact) 22.dp else 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (state.calling && !state.waiting && !state.paused) {
            val motion = if (changing) rememberInfiniteTransition(label = "Speaking").animateFloat(0f,
                6.28318f, infiniteRepeatable(tween(950, easing = LinearEasing)), label = "Wave").value else 0f
            SoundBars(Modifier.size(52.dp, 32.dp), accent, motion)
            Spacer(Modifier.height(13.dp))
        }
        Text(prompt.title, color = White, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold,
            style = Visor.type.title, fontSize = if (compact) 22.sp else 25.sp, lineHeight = 30.sp,
            letterSpacing = (-.35).sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Note(prompt.detail, Modifier.padding(top = 7.dp).then(Modifier.fillMaxWidth()), center = true)
        Spacer(Modifier.height(if (compact || largeText) 17.dp else 25.dp))
        val action = prompt.action
        val icon = when (action) {
            HomeAction.PAUSE -> Icons.Pause
            HomeAction.RESUME -> Icons.Play
            HomeAction.GEMINI -> PrismGlyphs.Expand
            HomeAction.SETUP -> if (!state.savedBluetooth) PrismGlyphs.Bluetooth else Icons.Mic
            else -> null
        }
        Action(prompt.button, icon = icon, primary = action != HomeAction.PAUSE) { primary(action) }
    }
}

@Composable
internal fun AssistantChoice(provider: Provider, selected: Boolean, subtitle: String, onClick: () -> Unit) {
    val accent = LocalStyle.current.finish.accent
    Row(Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
        .heightIn(min = 70.dp).padding(horizontal = 17.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ProviderSymbol(provider, 40.dp)
        Column(Modifier.weight(1f).padding(start = 15.dp, end = 9.dp)) {
            Text(provider.label, style = Visor.type.body, color = White,
                fontSize = 16.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
            Text(subtitle, Modifier.padding(top = 3.dp), style = Visor.type.label, color = Dim, fontSize = 13.sp)
        }
        if (selected) Box(Modifier.size(22.dp).background(accent, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Check, null, Modifier.size(16.dp), tint = Ink)
        } else Icon(Icons.Chevron, null, tint = Soft, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun NavigationStrip(state: HomeState, large: Boolean, open: (NavKey) -> Unit) {
    val direct = state.route == Route.DIRECT && state.hasPair
    val bar = Modifier.fillMaxWidth().padding(vertical = if (large) 0.dp else 6.dp, horizontal = 8.dp)
    val buttons = LocalStyle.current.buttons
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(RowLine))
    for (items in buttons.chunked(if (large) 2 else 4)) {
        Row(bar, verticalAlignment = Alignment.CenterVertically) {
            for (item in items) {
                val chats = state.route == Route.PHONE_GEMINI && (item == HomeButton.CHATS || item == HomeButton.TALK)
                val context = LocalContext.current
                DestinationIcon(item.icon, item.title, item == HomeButton.WHATSAPP && state.draft, large) {
                    if (chats) {
                        if (!context.openPhoneGemini()) open(GeminiKey)
                    } else open(item.destination(direct))
                }
            }
        }
    }
}

@Composable
private fun RowScope.DestinationIcon(
    icon: ImageVector?, label: String, dot: Boolean = false, wide: Boolean = false, action: () -> Unit,
) {
    val tap = Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(20.dp))
        .clickable(role = Role.Button, onClick = action).semantics { if (dot) stateDescription = "Draft ready" }
    val picture = @Composable {
        Box {
            if (icon == null) WhatsAppMark(if (wide) 22.dp else 24.dp)
            else Icon(icon, null, tint = Dim, modifier = Modifier.size(if (wide) 22.dp else 24.dp))
            if (dot) Box(Modifier.align(Alignment.TopEnd).size(9.dp).background(Mint, CircleShape).border(1.dp, Ink, CircleShape))
        }
    }
    if (wide) {
        Row(tap.padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            picture()
            Text(label, Modifier.padding(start = 6.dp), color = Dim, style = Visor.type.label, fontSize = 12.sp)
        }
    } else {
        Column(tap.padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            picture()
            Text(label, Modifier.padding(top = 6.dp), color = Dim, style = Visor.type.label, fontSize = 12.sp,
                textAlign = TextAlign.Center)
        }
    }
}
