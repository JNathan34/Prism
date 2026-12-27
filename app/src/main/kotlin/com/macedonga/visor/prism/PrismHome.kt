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
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    fun accountClosed() {
        val previous = returnProvider ?: return
        returnProvider = null
        val current = store.config.value
        if (current.readyForVoice && store.allows(current.service)) return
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
        val same = mode.route.value != Route.META && before.provider == provider
        val next = store.previewProvider(provider)
        returnProvider = before.provider.takeIf {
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
    val voice: VoiceStyle = VoiceStyle(), val permissions: Boolean = false,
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
    val ready = config.readyForVoice && config.enabled && consent[config.service.id] == true
    val direct = route == Route.DIRECT
    var visible by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(voiceNeeds.all(context::voiceAccess)) }
    var bluetooth by remember { mutableStateOf(false) }
    var speech by remember(config.provider) { mutableStateOf(VoiceStyle.read(context, config.provider)) }
    LifecycleResumeEffect(route, pairs) {
        visible = true
        allowed = voiceNeeds.all(context::voiceAccess)
        speech = VoiceStyle.read(context, config.provider)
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
    PrismHome(
        HomeState(route, config.provider, ready, connected, connection.device?.battery?.percent?.takeIf { direct && connected },
            !pairs.isNullOrEmpty(), voice.active, draft?.let { it.expires > SystemClock.elapsedRealtime() } == true,
            voice.active && voice.handsFree, preferred != null, voice.testOnly, voice.automatic && voice.active,
            voice.waiting, voice.muted, voice.phase, voice.standby, speech, allowed),
        choose = { view.select(it, open) },
        open = open,
        primary = {
            when {
                voice.active && voice.standby == Standby.SETUP -> open(AccountKey)
                voice.active -> open(VoiceKey)
                direct -> open(if (ready) DevicesKey else AccountKey)
                else -> open(PhoneAccessKey)
            }
        },
        pause = view.talk::toggleMute,
    )
}

@Composable
internal fun PrismHome(
    state: HomeState, choose: (Provider) -> Unit, open: (NavKey) -> Unit, primary: () -> Unit, pause: () -> Unit = {},
) {
    val selected = state.selected ?: Provider.CHATGPT
    val style = LocalStyle.current
    val options = style.shortcuts(selected)
    val font = LocalDensity.current.fontScale
    val direct = state.route == Route.DIRECT
    val device = {
        open(when {
            direct && state.hasPair -> HomeKey
            !direct && !state.savedBluetooth && state.permissions -> BluetoothKey
            !direct && !state.savedBluetooth -> PhoneAccessKey
            else -> DevicesKey
        })
    }
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
            val compact = maxHeight < 775.dp
            val pad = if (maxWidth < 360.dp) 15.dp else 20.dp
            val large = font > 1.35f || maxWidth < 337.dp
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = pad, end = 10.dp).heightIn(min = if (compact) 56.dp else 68.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Brand(31.dp)
                    Text("Prism", Modifier.weight(1f).padding(start = 8.dp), style = Visor.type.title, color = White,
                        fontSize = 25.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.75).sp)
                    RoundAction(Icons.Settings, "Customise Prism") { open(StyleKey) }
                    RoundAction(PrismGlyphs.Settings, "Settings") { open(OptionsKey) }
                }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                    .padding(start = pad, end = pad, top = 5.dp, bottom = 20.dp)) {
                    DeviceCard(state, compact, onClick = device)
                    Spacer(Modifier.height(if (compact) 12.dp else 23.dp))
                    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Assistant", Modifier.weight(1f), style = Visor.type.heading, color = White,
                            fontSize = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.5).sp)
                        Row(Modifier.clip(RoundedCornerShape(15.dp)).clickable(role = Role.Button) { open(ProvidersKey) }
                            .heightIn(min = 48.dp).padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("All assistants", style = Visor.type.label, color = style.finish.accent, fontSize = 14.sp)
                            Icon(Icons.Chevron, null, Modifier.size(17.dp), tint = style.finish.accent)
                        }
                    }
                    Column(Modifier.fillMaxWidth().selectableGroup()) {
                        for (row in options.chunked(if (large) 2 else 4)) {
                            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                for (item in row) {
                                    val checked = item == selected
                                    val shape = RoundedCornerShape(21.dp)
                                    val tint = style.finish.accent
                                    Column(Modifier.weight(1f).clip(shape)
                                        .background(if (checked) tint.copy(.125f) else Glass)
                                        .border(if (checked) 1.5.dp else 1.dp, if (checked) tint else Color(0x0CFFFFFF), shape)
                                        .selectable(selected = checked, onClick = { choose(item) }, role = Role.RadioButton)
                                        .padding(vertical = if (compact) 11.dp else 15.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally) {
                                        ProviderSymbol(item, if (compact) 34.dp else 39.dp)
                                        Text(if (item == Provider.OPENAI) "OpenAI" else if (item == Provider.OPENAI_COMPATIBLE) "Custom" else item.label,
                                            Modifier.padding(top = 9.dp), style = Visor.type.label, color = if (checked) tint else White,
                                            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                                            fontSize = if (item == Provider.OPENROUTER) 12.sp else 13.sp,
                                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(if (compact) 17.dp else 25.dp))
                    AssistantControls(state, selected, open, primary, pause)
                }
                NavigationStrip(state, large, open)
            }
        }
    }
}

@Composable
internal fun DeviceCard(state: HomeState, compact: Boolean, preview: String? = null, onClick: () -> Unit) {
    val style = LocalStyle.current
    val finish = style.finish
    val dark = Color(0xFF111825)
    val shape = RoundedCornerShape(if (compact) 27.dp else 33.dp)
    val status = when {
        preview != null -> "Colour preview"
        state.connected -> "Connected"
        state.savedBluetooth || state.hasPair -> "Disconnected"
        else -> "Not paired"
    }
    val large = LocalDensity.current.fontScale > 1.44f
    BoxWithConstraints(Modifier.fillMaxWidth().clip(shape)
        .background(Brush.linearGradient(listOf(finish.light, finish.shade)))
        .then(if (preview != null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))) {
        val height = (maxWidth * if (compact) .37f else .46f).coerceIn(113.dp, 218.dp)
        Canvas(Modifier.matchParentSize()) {
            val centre = Offset(size.width * .58f, size.height * .50f)
            drawRect(Brush.radialGradient(listOf(Color.White.copy(.60f), Color.Transparent), centre, size.width * .59f))
            drawRect(Brush.radialGradient(listOf(finish.shade.copy(.36f), Color.Transparent),
                Offset(size.width * .12f, size.height), size.width * .53f))
            val shade = Offset(size.width * .51f, size.height * .77f)
            scale(1f, .113f, shade) {
                drawCircle(Brush.radialGradient(listOf(dark.copy(.30f), dark.copy(.14f), Color.Transparent),
                    shade, size.width * .40f), size.width * .40f, shade)
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 19.dp, vertical = if (compact) 15.dp else 19.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ray-Ban Meta", color = dark.copy(.69f), style = Visor.type.label, fontSize = 13.sp,
                        fontWeight = FontWeight.Medium)
                    Text(preview ?: style.deviceName, color = dark, style = Visor.type.title,
                        fontSize = if (compact) 23.sp else 26.sp, fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-.85).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (preview == null) Box(Modifier.size(36.dp).background(Color.White.copy(.48f), CircleShape),
                    contentAlignment = Alignment.Center) { Icon(PrismGlyphs.Expand, null, Modifier.size(19.dp), tint = dark) }
            }
            Image(painterResource(R.drawable.prism_wayfarer), "Ray-Ban Meta Wayfarer",
                Modifier.fillMaxWidth().height(height).padding(vertical = 3.dp), contentScale = ContentScale.Fit)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(if (state.connected) Color(0xFF0B7859) else dark.copy(.54f), CircleShape))
                Text(status, Modifier.padding(start = 8.dp).weight(1f), color = dark,
                    style = Visor.type.label, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                if (state.battery != null) {
                    Icon(Icons.Battery, null, Modifier.size(23.dp), tint = dark)
                    Text("${state.battery}%", Modifier.padding(start = 5.dp), color = dark, style = Visor.type.label)
                } else if (preview == null && !large) {
                    Icon(PrismGlyphs.Bluetooth, null, Modifier.size(16.dp), tint = dark.copy(.7f))
                    Text(if (state.route == Route.DIRECT) "Direct" else "Bluetooth", Modifier.padding(start = 5.dp), color = dark.copy(.75f),
                        style = Visor.type.label, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun AssistantControls(state: HomeState, selected: Provider, open: (NavKey) -> Unit, primary: () -> Unit, pause: () -> Unit) {
    val accent = LocalStyle.current.finish.accent
    val direct = state.route == Route.DIRECT
    val listening = state.phase == VoicePhase.ARMED && !state.paused
    val title = when {
        state.testOnly -> "Offline test"
        state.paused -> "Listening paused"
        state.standby == Standby.SETUP -> "Connect " + selected.label
        state.standby == Standby.SYSTEM_MUTED -> "Phone mic muted"
        state.standby == Standby.BUSY -> "Waiting for call to end"
        state.standby == Standby.BLOCKED -> "Checking Bluetooth"
        state.waiting -> "Waiting for glasses"
        state.phase == VoicePhase.OPENING -> "Connecting audio"
        state.phase == VoicePhase.LOOKING -> "Looking through your glasses…"
        state.phase == VoicePhase.THINKING -> "Thinking…"
        state.phase == VoicePhase.SPEAKING -> "Speaking"
        state.phase == VoicePhase.LISTENING -> "Listening"
        listening -> "Say “${LocalStyle.current.phrase}”"
        direct -> if (state.ready) "Glasses controls" else "Connect " + selected.label
        else -> "Hands-free"
    }
    val description = when {
        state.waiting || state.paused -> "Mic off · Listen on connect"
        state.calling -> selected.label + " · " + state.voice.voice.title + " · Phone mic"
        direct -> "Direct control"
        state.savedBluetooth && state.ready && state.permissions -> "Listen on connect is off"
        else -> "Say “${LocalStyle.current.phrase}” to ask " + selected.label
    }
    Group {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = primary)
            .padding(horizontal = 16.dp).heightIn(min = 75.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).background(accent.copy(.11f), CircleShape), contentAlignment = Alignment.Center) {
                val motion = if (state.phase == VoicePhase.SPEAKING || state.phase == VoicePhase.LISTENING)
                    rememberInfiniteTransition(label = "Reply").animateFloat(0f, 6.28318f, infiniteRepeatable(
                        tween(970, easing = LinearEasing)), label = "Pulse").value else 0f
                SoundBars(Modifier.size(30.dp, 24.dp), if (listening) Mint else accent, motion)
            }
            Column(Modifier.weight(1f).padding(start = 13.dp, top = 10.dp, bottom = 10.dp, end = 6.dp)) {
                Text(title, color = White, style = Visor.type.body, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Text(description, Modifier.padding(top = 3.dp), color = Dim, style = Visor.type.label, fontSize = 13.sp)
            }
            if (state.automatic) RoundAction(if (state.paused) Icons.Play else Icons.Pause,
                if (state.paused) "Resume listening" else "Pause listening", onClick = pause)
            else Icon(Icons.Chevron, null, Modifier.size(20.dp), tint = Soft)
        }
        Rule(75.dp)
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open(SoundKey) }
            .padding(horizontal = 17.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Speaker, null, Modifier.width(44.dp).height(23.dp), tint = accent)
            Text("Voice and speed", Modifier.weight(1f).padding(start = 13.dp), style = Visor.type.body, color = White)
            Text(state.voice.voice.title, color = Dim, style = Visor.type.label)
            Icon(Icons.Chevron, null, Modifier.size(19.dp), tint = Soft)
        }
    }
    Spacer(Modifier.height(15.dp))
    if (!state.calling && !direct) Action(when {
        state.savedBluetooth && state.ready -> "Set up listen on connect"
        state.savedBluetooth || state.ready || state.permissions -> "Continue setup"
        else -> "Set up Prism"
    }, icon = Icons.Glasses, onClick = primary)
    else Action(if (state.automatic) "Manage hands-free" else if (state.calling) "Open conversation" else "Talk to " + selected.label, icon = Icons.Voice) { open(VoiceKey) }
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
    val bar = Modifier.fillMaxWidth().padding(vertical = 5.dp, horizontal = 8.dp)
    val buttons = LocalStyle.current.buttons
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(RowLine))
    for (items in buttons.chunked(if (large) 2 else 4)) {
        Row(bar, verticalAlignment = Alignment.CenterVertically) {
            for (item in items) {
                DestinationIcon(item.icon, item.title, item == HomeButton.WHATSAPP && state.draft, large) {
                    open(item.destination(direct))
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
            if (icon == null) WhatsAppMark(if (wide) 23.dp else 26.dp)
            else Icon(icon, null, tint = White, modifier = Modifier.size(if (wide) 23.dp else 26.dp))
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
            Text(label, Modifier.padding(top = 5.dp), color = White, style = Visor.type.label, fontSize = 12.sp,
                textAlign = TextAlign.Center)
        }
    }
}
