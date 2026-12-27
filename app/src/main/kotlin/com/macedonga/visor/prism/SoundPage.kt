// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.media.AudioAttributes
import android.media.AudioManager
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun SoundPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val finish = LocalStyle.current.finish
    val accent = finish.accent
    val config by view.store.config.collectAsStateWithLifecycle()
    val provider = config.provider
    var separate by remember(provider) { mutableStateOf(VoiceStyle.separate(context, provider)) }
    var style by remember(provider) { mutableStateOf(VoiceStyle.read(context, provider)) }
    var preview by remember { mutableStateOf<PrismVoice?>(null) }
    var playing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    var speaker by remember { mutableStateOf<NeuralSpeaker?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    val session by view.talk.state.collectAsStateWithLifecycle()
    val target by view.headset.target.collectAsStateWithLifecycle()
    val viaGlasses = session.automatic && session.phase == VoicePhase.ARMED
    val blocked = session.active && !session.waiting && !viaGlasses
    fun stop() {
        generation++
        speaker?.close()
        speaker = null
        preview = null
        playing = false
    }
    fun select(value: VoiceStyle) {
        style = value
        value.save(context, provider.takeIf { separate })
    }
    fun sample(voice: PrismVoice) {
        val prev = preview
        stop()
        problem = ""
        if (voice == prev) return
        if (blocked) {
            problem = "Wait for the conversation to finish before playing a sample."
            return
        }
        val id = generation
        val address = target?.address
        val audio = context.getSystemService(AudioManager::class.java)
        val route = audio.communicationDevice
        val attributes = AudioAttributes.Builder()
            .setUsage(if (viaGlasses) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        fun failed() {
            if (id == generation) {
                stop()
                problem = "Couldn’t play the sample. Check the audio connection."
            }
        }
        // Never fall back to the loudspeaker during an active glasses session.
        val connected = viaGlasses
        val routeAddress = headsetIdentity(route?.address)
        val checked = connected && address != null && routeAddress == null &&
            target?.audio(audioChoices(context))?.let { it.id == route?.id &&
                it.matchesProfile(context.classicEndpoint(), requireAudio = true) } == true
        val player = NeuralSpeaker(scope, context, attributes,
            outputValid = {
                !connected || (address != null && audio.communicationDevice?.id == route?.id &&
                    view.talk.state.value.phase == VoicePhase.ARMED && (address == routeAddress || checked))
            },
            started = { scope.launch { if (id == generation) playing = true } },
            done = { scope.launch { if (id == generation) stop() } },
            failed = { scope.launch { failed() } })
        preview = voice
        speaker = player
        if (!player.speak("preview-$id", voice.preview, style.copy(voice = voice))) failed()
    }
    LifecycleResumeEffect(Unit) { onPauseOrDispose { stop() } }
    LaunchedEffect(session.phase, session.device, provider) { if (preview != null) stop() }
    Page("Voice and speed", back) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(accent.copy(.20f), Glass))).padding(20.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Note(when {
                    preview != null -> if (playing) "Playing preview" else "Preparing preview"
                    separate -> provider.label + " voice"
                    else -> "Default voice"
                }, color = accent)
                Text((preview ?: style.voice).title, color = White, style = Visor.type.title, fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold)
            }
            val motion = if (playing) rememberInfiniteTransition(label = "Voice sample")
                .animateFloat(0f, 6.28318f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "Wave").value else 0f
            SoundBars(Modifier.size(76.dp, 46.dp), accent, motion)
        }
        Note("Tap a name to use it. Play a sample to hear it " +
            (if (viaGlasses) "through your glasses." else "on your current audio output."))
        Group(Modifier.selectableGroup()) {
            for ((i, item) in PrismVoice.entries.withIndex()) {
                if (i > 0) Rule(59.dp)
                val selected = style.voice == item
                Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).selectable(selected = selected, role = Role.RadioButton,
                        onClick = { stop(); select(style.copy(voice = item)) })
                        .padding(horizontal = 17.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(23.dp).border(1.5.dp, if (selected) accent else Soft, CircleShape),
                            contentAlignment = Alignment.Center) {
                            if (selected) Box(Modifier.size(13.dp).background(accent, CircleShape))
                        }
                        Column(Modifier.padding(start = 17.dp)) {
                            Text(item.title, style = Visor.type.body, fontWeight = FontWeight.Medium, color = White)
                            Note(item.description)
                        }
                    }
                    RoundAction(if (preview == item) Icons.Pause else Icons.Play,
                        (if (preview == item) "Stop " else "Preview ") + item.title) { sample(item) }
                }
            }
        }
        if (problem.isNotEmpty()) Note(problem, color = accent)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Speaking speed", Modifier.weight(1f), color = White, style = Visor.type.heading)
            Text(style.pace.toString() + "%", color = accent, style = Visor.type.body)
        }
        Slider(value = style.pace.toFloat(), onValueChange = {
            stop()
            style = style.copy(pace = it.roundToInt())
        }, valueRange = 80f..125f, steps = 8, onValueChangeFinished = { select(style) },
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Glass))
        Group {
            PrismToggle("Separate voice for " + provider.label,
                if (separate) "Changes here apply only to " + provider.label else "These settings apply to all assistants using the default voice.",
                separate, leading = { ProviderSymbol(provider, 30.dp) }) { enabled ->
                stop()
                separate = enabled
                if (enabled) style.save(context, provider) else {
                    VoiceStyle.useDefault(context, provider)
                    style = VoiceStyle.read(context)
                }
            }
        }
        Note("These AI voices run on your phone for English hands-free and Talk replies. Live audio uses your provider’s own voice.")
        Detail(Icons.Info, "Voice model terms", "Supertonic 3 by Supertone · Use restrictions apply.") { open(VoiceTermsKey) }
    }
}
