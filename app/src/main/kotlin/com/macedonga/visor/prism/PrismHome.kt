// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism
import com.macedonga.visor.core.assistant.Assistant
import com.macedonga.visor.core.assistant.AssistantPhase
import com.macedonga.visor.core.settings.GlassesSettings
import com.macedonga.visor.core.settings.asBool
import com.macedonga.visor.core.media.MediaImport
import com.macedonga.visor.core.identity.Diagnosis
import com.macedonga.visor.settings.CWW_KEY
import com.macedonga.visor.outside.Outside
import androidx.compose.ui.graphics.Color

import android.content.Context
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
import kotlinx.serialization.Serializable

@Serializable data object PrismKey : NavKey
@Serializable data object GeminiKey : NavKey
@Serializable data object VoiceHubKey : NavKey
@Serializable data object NoticeKey : NavKey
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

    val connection: GlassesConnection, val pairs: Pairs, val assistant: Assistant,
    val outbox: WhatsAppOutbox, val transfer: PairingTransfer,
    val settings: GlassesSettings, val media: MediaImport,
    val outside: Outside, val notices: BatteryNotices,
) : ViewModel() {
    init { pairs.refresh() }

    private var returnProvider: Provider? = null

    fun accountClosed() {
        val previous = returnProvider ?: return
        returnProvider = null
        val current = store.config.value
        if (current.readyForVoice && store.allows(current.service)) return
        val saved = store.previewProvider(previous)
        if (saved.readyForVoice && store.allows(saved.service)) mode.selectProvider(previous)
    }

    fun select(provider: Provider, open: (NavKey) -> Unit): Boolean {
        val before = store.config.value
        val next = store.previewProvider(provider)
        returnProvider = before.provider.takeIf {
            it != provider && before.enabled && before.readyForVoice && store.allows(before.service) &&
                (!next.readyForVoice || !store.allows(next.service))
        }
        mode.selectProvider(provider)
        val config = store.config.value
        if (before.provider == provider || !config.readyForVoice || !store.allows(config.service)) {
            open(AccountKey)
            return false
        }
        return true
    }

    fun connect(): Boolean {
        if (!Need.NEARBY.granted(app) || pairs.stored.value.isNullOrEmpty()) return false
        mode.switch(Route.DIRECT)
        return runCatching { GlassesService.reconnect(app) }.isSuccess
    }

    fun reconnect() {
        if (app.directGlasses() && !GlassesService.stoppedByUser && !connection.running.value &&
            !pairs.stored.value.isNullOrEmpty()) GlassesService.resumeIfAllowed(app)
    }

    fun wakeSetting(name: String, enabled: Boolean, expected: String): Boolean {
        val state = settings.state.value
        val serial = connection.state.value.target?.serial ?: return false
        if (!app.directGlasses() || connection.state.value.link != LinkState.READY ||
            state.readAt == null || state.pair != serial || serial != expected || name in state.pending ||
            name !in setOf(CWW_KEY, "assistant_enabled", "wakeword_enabled", "wakeword_sound_enabled")) return false
        val sent = settings.write(name, enabled.toString())
        if (sent && name == CWW_KEY) assistant.clearWakeReport(serial)
        return sent
    }
}

internal data class HomeState(
    val hasPair: Boolean = false,
    val direct: Boolean = false,
    val connected: Boolean = false,
    val allowed: Boolean = false,
    val rejected: Boolean = false,
    val configured: Boolean = false,
    val enabled: Boolean = true,
    val selected: Provider = Provider.GEMINI,
    val separateServer: Boolean = false,
    val phase: AssistantPhase = AssistantPhase.WAITING,
    val battery: Int? = null,
    val case: Int? = null,
    val charging: Boolean = false,
    val draft: Boolean = false,
    val fresh: Int = 0,
    val importing: Boolean = false,
    val custom: Boolean? = null,
    val name: String? = null,
    val wakeEnabled: Boolean? = null,
    val assistantEnabled: Boolean? = null,
    val tone: Boolean? = null,
    val worn: Boolean? = null,
) {
    val phrase get() = when (custom) {
        true -> name?.takeIf(String::isNotBlank) ?: "Custom phrase"
        false -> "Hey Meta"
        null -> "Checking wake phrase"
    }
    val status get() = when {
        !hasPair -> "Set up glasses"
        !allowed -> "Nearby devices required"
        !direct -> "Disconnected"
        rejected -> "Pairing needs attention"
        importing -> "Importing"
        !connected -> "Waiting for glasses"
        else -> "Connected"
    }
    val registered get() = phase == AssistantPhase.LISTENING || phase == AssistantPhase.THINKING || phase == AssistantPhase.SPEAKING
}

/** The only source of connection status is the chosen controller's live session. Android's media list is irrelevant. */
@Composable
internal fun glassesState(view: PrismViewModel): HomeState {
    val context = LocalContext.current
    val route by view.mode.route.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val consent by view.store.consent.collectAsStateWithLifecycle()
    val link by view.connection.state.collectAsStateWithLifecycle()
    val pairs by view.pairs.stored.collectAsStateWithLifecycle()
    val draft by view.outbox.draft.collectAsStateWithLifecycle()
    val phase by view.assistant.phase.collectAsStateWithLifecycle()
    val settings by view.settings.state.collectAsStateWithLifecycle()
    val label by view.assistant.customName.collectAsStateWithLifecycle()
    val lastWake by view.assistant.lastWake.collectAsStateWithLifecycle()
    val glimpse by view.outside.glimpse.collectAsStateWithLifecycle()
    val fresh by view.media.fresh.collectAsStateWithLifecycle()
    val importing by view.media.importing.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(Need.NEARBY.granted(context)) }
    var paused by remember { mutableStateOf(GlassesService.stoppedByUser) }
    LifecycleResumeEffect(route, pairs, link.link) {
        allowed = Need.NEARBY.granted(context)
        paused = GlassesService.stoppedByUser
        if (allowed) view.reconnect()
        view.outbox.expire()
        onPauseOrDispose {}
    }
    val serial = link.target?.serial
    val paired = !pairs.isNullOrEmpty()
    val direct = route == Route.DIRECT && paired && !paused
    val connected = allowed && direct && link.link == LinkState.READY && serial != null &&
        pairs.orEmpty().any { it.serial == serial }
    val synced = connected && settings.pair == serial && settings.readAt != null
    fun flag(key: String): Boolean? = if (!synced) null else view.settings.value(key)?.let { asBool(it) }
    val wake = lastWake?.takeIf { connected && it.serial == serial }
    return HomeState(
        hasPair = paired, direct = direct, connected = connected, allowed = allowed,
        rejected = link.diagnosis == Diagnosis.EVICTED,
        configured = config.readyForVoice && consent[config.service.id] == true,
        enabled = config.enabled, selected = config.provider, phase = phase,
        separateServer = config.phraseConfig != null,
        battery = glimpse.glasses?.takeIf { connected && it in 0..100 },
        charging = connected && glimpse.charging,
        case = glimpse.case?.takeIf { connected && it in 0..100 },
        draft = draft != null, fresh = if (connected) fresh.size else 0, importing = direct && importing,
        custom = activeCustomPhrase(synced, settings.stored[CWW_KEY], wake?.custom, flag(CWW_KEY)),
        name = label?.takeIf { connected } ?: wake?.takeIf { it.custom }?.name,
        wakeEnabled = flag("wakeword_enabled"), assistantEnabled = flag("assistant_enabled"),
        tone = flag("wakeword_sound_enabled"),
    )
}

// A fresh reported wake is better evidence than a catalogue default on firmware that omits this key.
internal fun activeCustomPhrase(synced: Boolean, stored: String?, reported: Boolean?, default: Boolean?): Boolean? =
    if (!synced) reported else stored?.let { asBool(it) } ?: reported ?: default

internal data class HomePrompt(val title: String, val detail: String, val page: NavKey, val button: String? = null)

internal fun HomeState.prompt(): HomePrompt = when {
    !hasPair -> HomePrompt("Connect your glasses", "Bring your existing pairing into Prism to get started.", DevicesKey, "Set up glasses")
    !allowed -> HomePrompt("Allow nearby devices", "Prism needs Bluetooth access to find your glasses.", PhoneAccessKey, "Review permissions")
    !direct -> HomePrompt("Ready to connect", "Let Prism handle questions and photos on your glasses.", DevicesKey, "Connect glasses")
    rejected -> HomePrompt("Pairing needs attention", "These glasses didn’t accept the saved pairing.", DevicesKey, "Check pairing")
    importing -> HomePrompt("Importing your captures", "See progress in Gallery.", MediaKey)
    !connected -> HomePrompt("Waiting for your glasses", "Open the arms and put them on. Prism reconnects automatically.", DevicesKey)
    !configured -> HomePrompt("Set up your assistant", selected.label + " needs a connection before it can answer.", VoiceHubKey, "Continue setup")
    !enabled -> HomePrompt("Assistant paused", "Your glasses stay connected for photos.", VoiceHubKey)
    assistantEnabled == false || (wakeEnabled == false && custom != true) -> HomePrompt("Wake phrase is off", "Turn it on to ask questions hands-free.", WakeKey)
    !registered -> HomePrompt("Connecting voice", "Waiting for your glasses to accept the assistant.", VoiceHubKey)
    phase == AssistantPhase.THINKING -> HomePrompt("Thinking…", selected.label + " heard your question.", VoiceHubKey)
    phase == AssistantPhase.SPEAKING -> HomePrompt("Speaking", selected.label + " is answering through your glasses.", VoiceHubKey)
    custom == null -> HomePrompt("Checking wake phrase", "Waiting for settings from your glasses.", WakeKey)
    custom == true && separateServer -> HomePrompt("Custom phrase uses a different server", "Review who answers your wake phrase.", WakeKey)
    custom == true && name.isNullOrBlank() -> HomePrompt("Your wake phrase is on", "Use the phrase you taught your glasses.", WakeKey)
    else -> HomePrompt("Say “" + phrase + "”", selected.label + " is ready on your glasses.", WakeKey)
}

@Composable
fun PrismRoute(view: PrismViewModel, open: (NavKey) -> Unit) {
    PrismHome(glassesState(view), open)
}

@Composable
internal fun PrismHome(state: HomeState, open: (NavKey) -> Unit) {
    val font = LocalDensity.current.fontScale
    val name = LocalStyle.current.deviceName
    val prompt = state.prompt()
    val go = { open(prompt.page) }
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(Modifier.widthIn(max = 660.dp).fillMaxSize()) {
            val compact = maxHeight < 730.dp || font > 1.25f
            val wide = maxWidth > 530.dp && maxHeight < 550.dp && font < 1.4f
            val large = !wide && (font > 1.35f || maxWidth < 337.dp)
            val pad = if (maxWidth < 360.dp) 18.dp else 24.dp
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = pad, end = 12.dp).heightIn(min = if (compact) 60.dp else 72.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Brand(26.dp)
                    Text("Prism", Modifier.weight(1f).padding(start = 8.dp), style = Visor.type.title, color = White,
                        fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.5).sp)
                    RoundAction(PrismGlyphs.Settings, "Settings") { open(OptionsKey) }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val height = maxHeight
                    val hero = @Composable {
                        Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open glasses") {
                            open(DevicesKey)
                        }, horizontalAlignment = Alignment.CenterHorizontally) {
                            if (state.hasPair) {
                                Text(name, Modifier.padding(horizontal = pad), color = White, textAlign = TextAlign.Center,
                                    fontWeight = FontWeight.SemiBold, fontSize = if (compact) 25.sp else 30.sp,
                                    style = Visor.type.title, letterSpacing = (-.6).sp)
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 7.dp)) {
                                    Box(Modifier.size(7.dp).background(if (state.connected) Mint else Soft, CircleShape))
                                    Text(state.status, color = if (state.connected) Mint else Dim, style = Visor.type.label,
                                        fontSize = 14.sp, modifier = Modifier.padding(start = 7.dp))
                                }
                            }
                            Wayfarers(Modifier.fillMaxWidth(if (large) .78f else 1f), compact,
                                description = if (state.hasPair) null else "Ray-Ban Meta Wayfarer")
                            if (state.connected && (state.battery != null || state.case != null)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                                    state.battery?.let { Charge(PrismGlyphs.Frames, "Glasses", it, state.charging) }
                                    state.case?.let { Charge(Icons.Case, "Case", it, false) }
                                }
                            }
                        }
                    }
                    val controls = @Composable {
                        Column(Modifier.fillMaxWidth().padding(horizontal = pad),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            if (prompt.button != null) {
                                Text(prompt.title, color = White, style = Visor.type.title, fontSize = if (compact) 24.sp else 28.sp,
                                    fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, letterSpacing = (-.6).sp)
                                Note(prompt.detail, Modifier.padding(top = 9.dp, start = 7.dp, end = 7.dp, bottom = 22.dp), center = true)
                                Action(prompt.button, onClick = go)
                            } else Group {
                                Detail(Icons.Voice, prompt.title, prompt.detail, leading = {
                                    if (state.connected && state.configured && state.enabled && state.registered && !state.importing && !(state.custom == true && state.separateServer))
                                        ProviderSymbol(state.selected, 37.dp)
                                    else Icon(if (state.importing) Icons.Download else PrismGlyphs.Frames, null, Modifier.size(30.dp), tint = White)
                                }, action = go)
                                if (state.fresh > 0 && !state.importing) {
                                    Rule()
                                    Detail(Icons.Download, if (state.fresh == 1) "1 new capture" else state.fresh.toString() + " new captures",
                                        "Open Gallery to import") { open(MediaKey) }
                                }
                            }
                        }
                    }
                    if (wide) Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = height),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { hero() }
                        Box(Modifier.weight(1f)) { controls() }
                    } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = height)
                        .padding(vertical = if (compact) 12.dp else 28.dp), verticalArrangement = Arrangement.SpaceEvenly) {
                        hero()
                        Spacer(Modifier.height(if (compact) 12.dp else 26.dp))
                        controls()
                    }
                }
                NavigationStrip(state, large, open)
            }
        }
    }
}

@Composable
internal fun Charge(icon: ImageVector, label: String, percent: Int, charging: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clearAndSetSemantics {
        contentDescription = "$label $percent%" + if (charging) ", charging" else ""
    }) {
        Icon(icon, null, Modifier.size(23.dp), tint = Dim)
        if (charging) Icon(Icons.Bolt, null, Modifier.size(15.dp), tint = Mint)
        Text("$percent%", color = White, style = Visor.type.body, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 7.dp))
    }
}
@Composable
internal fun Wayfarers(modifier: Modifier, compact: Boolean, description: String? = null, bounded: Boolean = true) {
    val finish = LocalStyle.current.finish
    val day = LightMode
    val halo = if (day) .52f else .36f
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val height = (maxWidth * if (compact) .55f else .68f).coerceIn(108.dp, 362.dp)
        Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val focus = Offset(center.x, size.height * .51f)
                val radius = size.width * if (bounded) .5f else .71f
                scale(1f, size.height * .5f / radius, focus) {
                    drawCircle(Brush.radialGradient(
                        0f to finish.shade.copy(halo), .33f to finish.shade.copy(halo * .7f),
                        .62f to finish.shade.copy(halo * .32f), .84f to finish.shade.copy(.038f),
                        1f to finish.shade.copy(0f), center = focus, radius = radius),
                        radius = radius, center = focus)
                }
                val shelf = Offset(center.x, size.height * .64f)
                scale(1f, .17f * size.height / radius, shelf) {
                    drawCircle(Brush.radialGradient(
                        0f to finish.light.copy(if (day) 0f else .17f), .58f to finish.light.copy(if (day) 0f else .055f),
                        1f to finish.light.copy(0f), center = shelf, radius = radius), radius, shelf)
                }
                val floor = Offset(center.x, size.height * if (compact) .91f else .83f)
                scale(1f, .09f, floor) {
                    drawCircle(Brush.radialGradient(listOf(Color.Black.copy(if (day) .22f else .58f), Color.Black.copy(if (day) .08f else .29f), Color.Black.copy(0f)),
                        floor, size.width * .37f), size.width * .37f, floor)
                }
            }
            Image(painterResource(R.drawable.prism_wayfarer), description, Modifier.fillMaxWidth(.866f)
                .height(height * .70f), contentScale = ContentScale.Fit)
        }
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
    val bar = Modifier.fillMaxWidth().padding(vertical = if (large) 0.dp else 6.dp, horizontal = 8.dp)
    val buttons = LocalStyle.current.buttons
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(RowLine))
    for (items in buttons.chunked(if (large) 2 else 4)) {
        Row(bar, verticalAlignment = Alignment.CenterVertically) {
            for (item in items) {
                DestinationIcon(item.icon, item.title, item == HomeButton.WHATSAPP && state.draft, large) {
                    open(item.destination())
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
