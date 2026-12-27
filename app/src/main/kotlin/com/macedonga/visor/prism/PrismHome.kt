// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.os.SystemClock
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.macedonga.visor.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.*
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

@HiltViewModel
class PrismViewModel @Inject constructor(
    @ApplicationContext private val app: Context,
    val mode: PrismMode, val store: AssistantConfigStore, val plan: ChatGptPlan,
    val connection: GlassesConnection, val pairs: Pairs, val talk: TalkController,
    val outbox: WhatsAppOutbox, val transfer: PairingTransfer,
    val nearby: com.macedonga.visor.setup.NearbyGlasses, val headset: HeadsetPreference,
) : ViewModel() {
    init { pairs.refresh() }

    // Never persist an Android audio port ID. It can identify a different device after reconnect.
    private var oneUse: AudioChoice? = null
    internal fun chooseAudio(device: AudioChoice) {
        if (!device.bluetooth) return
        oneUse = if (headset.save(device.identity, device.name)) null else device
    }

    internal fun takeOneUse(): AudioChoice? = oneUse.also { oneUse = null }

    fun openMeta() = app.launchApp(META_PACKAGE)

    fun select(provider: Provider?, open: (NavKey) -> Unit) {
        if (talk.state.value.active) {
            open(VoiceKey)
            return
        }
        if (provider == null) {
            if (mode.switch(Route.META)) app.launchApp(META_PACKAGE)
            return
        }
        val same = mode.route.value != Route.META && store.config.value.provider == provider
        mode.selectProvider(provider)
        val config = store.config.value
        if (same || !config.readyForVoice || !store.allows(config.service)) open(AccountKey)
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
)

private val primaryChoices = listOf(null, Provider.CHATGPT, Provider.GEMINI, Provider.CLAUDE)

@Composable
fun PrismRoute(view: PrismViewModel, open: (NavKey) -> Unit) {
    val route by view.mode.route.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val consent by view.store.consent.collectAsStateWithLifecycle()
    val connection by view.connection.state.collectAsStateWithLifecycle()
    val pairs by view.pairs.stored.collectAsStateWithLifecycle()
    val voice by view.talk.state.collectAsStateWithLifecycle()
    val draft by view.outbox.draft.collectAsStateWithLifecycle()
    val preferred by view.headset.target.collectAsStateWithLifecycle()
    val chosen = config.provider.takeUnless { route == Route.META }
    val ready = config.readyForVoice && config.enabled && consent[config.service.id] == true
    val connected = route == Route.DIRECT && connection.link == LinkState.READY
    LifecycleResumeEffect(route, pairs) {
        view.reconnect()
        view.outbox.expire()
        onPauseOrDispose { }
    }
    PrismHome(
        HomeState(route, chosen, ready, connected, connection.device?.battery?.percent?.takeIf { connected },
            !pairs.isNullOrEmpty(), voice.active, draft?.let { it.expires > SystemClock.elapsedRealtime() } == true,
            voice.active && voice.handsFree, preferred != null, voice.testOnly, voice.automatic, voice.waiting, voice.muted),
        choose = { view.select(it, open) },
        open = open,
        primary = {
            when {
                voice.active -> open(VoiceKey)
                chosen == null -> view.openMeta()
                !ready -> open(AccountKey)
                else -> open(VoiceKey)
            }
        },
    )
}

@Composable
internal fun PrismHome(
    state: HomeState, choose: (Provider?) -> Unit, open: (NavKey) -> Unit, primary: () -> Unit,
) {
    val selected = state.selected
    val options = if (selected in primaryChoices) primaryChoices else primaryChoices.take(3) + selected
    val pairingFirst = state.route == Route.META && !state.savedBluetooth && !state.calling
    val label = when {
        state.automatic -> "Manage auto-listening"
        state.calling -> "Return to conversation"
        pairingFirst -> "Pair glasses with Prism"
        selected == null -> "Open Meta AI"
        !state.ready -> "Set up ${selected.label}"
        else -> "Talk to ${selected.label}"
    }
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
            val short = maxHeight < 780.dp
            val width = maxWidth
            val pad = if (width < 360.dp) 16.dp else 22.dp
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = pad, end = 10.dp).heightIn(min = if (short) 52.dp else 63.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Brand(32.dp)
                    Text("Prism", Modifier.weight(1f).padding(start = 7.dp), style = Visor.type.title, color = White,
                        fontSize = 25.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.95).sp)
                    RoundAction(Icons.Settings, "Settings") { open(OptionsKey) }
                }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    GlassesHero(state, short, onClick = { open(DevicesKey) })
                    Column(Modifier.fillMaxWidth().padding(horizontal = pad)) {
                        Section("Assistant", "All assistants") { open(ProvidersKey) }
                        Group(Modifier.selectableGroup()) {
                            options.forEachIndexed { index, provider ->
                                if (index > 0) Rule()
                                AssistantChoice(provider, provider == selected, short = short) { choose(provider) }
                            }
                        }
                        Spacer(Modifier.height(if (short) 14.dp else 19.dp))
                        Action(label, icon = when {
                            state.calling -> Icons.Voice
                            pairingFirst -> Icons.Glasses
                            selected == null -> null
                            state.ready -> Icons.Voice
                            else -> Icons.Plug
                        }, onClick = { if (pairingFirst) open(BluetoothKey) else primary() })
                        if (state.route != Route.DIRECT && !state.calling) {
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                                .clickable(role = Role.Button) {
                                    if (pairingFirst) primary() else open(if (state.savedBluetooth) HandsFreeKey else BluetoothKey)
                                }
                                .heightIn(min = 48.dp).padding(horizontal = 5.dp),
                                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                Text(when {
                                    pairingFirst -> "Open Meta AI"
                                    state.savedBluetooth -> "Hands-free · Hey Meta"
                                    else -> "Pair glasses with Prism"
                                }, style = Visor.type.label, color = Ice,
                                    fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f, false))
                                Icon(Icons.Chevron, null, tint = Ice, modifier = Modifier.size(18.dp))
                            }
                        } else Spacer(Modifier.height(18.dp))
                    }
                }
                Spacer(Modifier.fillMaxWidth().height(1.dp).background(RowLine))
                val large = LocalDensity.current.fontScale > 1.42f || width < 324.dp
                val bar = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp, start = 9.dp, end = 9.dp)
                val first = @Composable { row: RowScope ->
                    row.DestinationIcon(Icons.Glasses, "Glasses", wide = large) { open(if (state.route == Route.DIRECT && state.hasPair) HomeKey else DevicesKey) }
                    row.DestinationIcon(Icons.Gallery, "Gallery", wide = large) { open(if (state.route != Route.DIRECT || !state.hasPair) LibraryKey else MediaKey) }
                }
                val second = @Composable { row: RowScope ->
                    row.DestinationIcon(Icons.Chat, "WhatsApp", state.draft, large) { open(MessagesKey) }
                    row.DestinationIcon(Icons.Lines, "Chats", wide = large) { open(MetaAiKey) }
                }
                if (large) {
                    Row(bar, verticalAlignment = Alignment.CenterVertically) { first(this) }
                    Row(bar, verticalAlignment = Alignment.CenterVertically) { second(this) }
                } else Row(bar, verticalAlignment = Alignment.CenterVertically) { first(this); second(this) }
            }
        }
    }
}

@Composable
private fun GlassesHero(state: HomeState, short: Boolean, onClick: () -> Unit) {
    val label = when {
        state.testOnly -> "Offline microphone test"
        state.automatic && state.paused -> "Paused  ·  Mic off"
        state.waiting -> "Standby  ·  Mic off"
        state.handsFree -> "Hey Meta  ·  ${state.selected?.label}"
        state.route != Route.DIRECT && state.savedBluetooth -> "Bluetooth  ·  Saved"
        state.route != Route.DIRECT -> "Bluetooth setup"
        state.connected -> "Hey Meta  ·  ${state.selected?.label}"
        !state.hasPair -> "Set up glasses"
        else -> "Reconnect glasses"
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        val height = if (short) 132.dp else (maxWidth * .43f).coerceIn(140.dp, 224.dp)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width * .51f, size.height * .53f)
                    drawRect(Brush.radialGradient(
                        listOf(Color(0xFF394668), Color(0xFF1D253B), Color.Transparent),
                        c, size.width * .54f
                    ))
                    drawRect(Brush.radialGradient(listOf(Color(0x555988D8), Color.Transparent),
                        Offset(size.width * .32f, size.height * .45f), size.width * .32f))
                    drawRect(Brush.radialGradient(listOf(Color(0x505F51A6), Color.Transparent),
                        Offset(size.width * .76f, size.height * .4f), size.width * .29f))
                    drawRect(Brush.verticalGradient(0f to Ink, .38f to Color.Transparent, .64f to Color.Transparent, 1f to Ink))
                }
                Image(painterResource(R.drawable.prism_wayfarer), "Ray-Ban Meta Wayfarer",
                    Modifier.fillMaxWidth(.81f).fillMaxHeight(.91f), contentScale = ContentScale.Fit)
            }
            Text("Wayfarer Gen 2", style = Visor.type.heading, color = White, fontWeight = FontWeight.Medium,
                fontSize = if (short) 19.sp else 21.sp, letterSpacing = (-.55).sp)
            Spacer(Modifier.height(9.dp))
            Row(Modifier.padding(horizontal = 18.dp).background(Color(0xFF191D26), CircleShape)
                .border(1.dp, Color(0x213D70B2), CircleShape).padding(start = 13.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).background(if (state.connected || state.handsFree && !state.waiting && !state.paused) Mint else Ice, CircleShape))
                Text(label, Modifier.padding(horizontal = 8.dp).weight(1f, false), style = Visor.type.label, color = Color(0xFFD5E4FF))
                state.battery?.let { Text("$it%", Modifier.padding(end = 4.dp), style = Visor.type.label, color = Mint) }
                Icon(Icons.Chevron, null, tint = Ice, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.height(if (short) 5.dp else 13.dp))
        }
    }
}

@Composable
internal fun AssistantChoice(provider: Provider?, selected: Boolean, short: Boolean = false, subtitle: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
        .heightIn(min = if (short) 53.dp else 62.dp).padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ProviderSymbol(provider)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(provider?.label ?: "Meta AI", style = Visor.type.body, color = White,
                fontSize = 16.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, Modifier.padding(top = 3.dp, end = 8.dp),
                style = Visor.type.label, color = Dim)
        }
        if (selected) Box(Modifier.size(22.dp).background(Ice, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Check, null, Modifier.size(16.dp), tint = Ink)
        } else Box(Modifier.size(20.dp).border(1.5.dp, Color(0xFF737888), CircleShape))
    }
}

@Composable
private fun RowScope.DestinationIcon(
    icon: ImageVector, label: String, dot: Boolean = false, wide: Boolean = false, action: () -> Unit,
) {
    val tap = Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(20.dp))
        .clickable(role = Role.Button, onClick = action).semantics { if (dot) stateDescription = "Draft ready" }
    val picture = @Composable {
        Box {
            Icon(icon, null, tint = White, modifier = Modifier.size(if (wide) 23.dp else 26.dp))
            if (dot) Box(Modifier.align(Alignment.TopEnd).size(9.dp).background(Mint, CircleShape))
        }
    }
    if (wide) {
        Row(tap.padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            picture()
            Text(label, Modifier.padding(start = 6.dp), color = Dim, style = Visor.type.label, fontSize = 12.sp)
        }
    } else {
        Column(tap.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            picture()
            Text(label, Modifier.padding(top = 3.dp), color = Dim, style = Visor.type.label, fontSize = 12.sp,
                textAlign = TextAlign.Center)
        }
    }
}
