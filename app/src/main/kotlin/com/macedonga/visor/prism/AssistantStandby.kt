// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.R
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.ui.VisorIcons as Icons

/** The default view between questions is stationary. No call timer or recording meter at idle. */
@Composable
internal fun AssistantStandby(
    view: PrismViewModel, state: VoiceState, draft: Boolean, back: () -> Unit, open: (NavKey) -> Unit,
) {
    val config by view.store.config.collectAsStateWithLifecycle()
    val voice = VoiceStyle.read(LocalContext.current, config.provider)
    HandsFreePanel(state, config.provider.label, voice.voice.title, draft, back, open, view.talk::toggleMute,
        view.talk::cut, view.talk::stop)
}

@Composable
internal fun HandsFreePanel(
    state: VoiceState, provider: String, voice: String, draft: Boolean, back: () -> Unit,
    open: (NavKey) -> Unit, mute: () -> Unit, interrupt: () -> Unit, stop: () -> Unit,
) {
    val style = LocalStyle.current
    val accent = style.finish.accent
    val answering = state.phase in setOf(VoicePhase.LOOKING, VoicePhase.THINKING, VoicePhase.SPEAKING)
    val status = when {
        state.waiting -> "Mic off"
        state.muted -> "Muted"
        state.phase == VoicePhase.OPENING -> "Connecting"
        state.phase == VoicePhase.ARMED -> "Ready · Phone mic"
        state.phase == VoicePhase.LISTENING -> "Listening · Phone mic"
        state.testOnly -> "Offline test"
        else -> provider + " · " + voice
    }
    val armed = state.phase == VoicePhase.ARMED && !state.muted
    val title = when {
        state.muted -> if (state.automatic) "Listening paused" else "Microphone muted"
        state.standby == Standby.SETUP -> "Finish assistant setup"
        state.standby == Standby.BUSY -> "Waiting for call to end"
        state.standby == Standby.SYSTEM_MUTED -> "Phone microphone muted"
        state.standby == Standby.BLOCKED -> "Check media audio"
        state.standby in setOf(Standby.SETTLING, Standby.RETRYING) -> "Checking connection"
        state.phase == VoicePhase.OPENING -> "Preparing assistant"
        armed -> "Say “" + style.phrase + "”"
        state.phase == VoicePhase.LISTENING -> "I’m listening"
        state.phase == VoicePhase.LOOKING -> "Looking through your glasses…"
        state.phase == VoicePhase.THINKING -> "Thinking…"
        state.phase == VoicePhase.SPEAKING -> "Speaking"
        else -> "Waiting for glasses"
    }
    val heading = when {
        state.testOnly -> "Offline test"
        state.automatic -> "Hands-free"
        else -> "Hands-free · " + state.wake?.label.orEmpty()
    }
    Page(heading, back) {
        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(accent.copy(.16f), Glass)),
            RoundedCornerShape(26.dp)).padding(horizontal = 20.dp, vertical = 17.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).background(if (armed) Mint else Soft, CircleShape))
                Text(status, style = Visor.type.label, color = if (armed) Mint else Dim)
            }
            Image(painterResource(R.drawable.prism_wayfarer), null,
                Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(.75f).heightIn(max = 116.dp))
            Text(title, color = White, fontWeight = FontWeight.SemiBold, style = Visor.type.title, fontSize = 24.sp,
                lineHeight = 29.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Spacer(Modifier.height(6.dp))
            Note(when {
                state.message.isNotBlank() -> state.message
                state.testOnly && armed && state.firstSoundMs != null ->
                    "Reply sent to " + state.device + ". If you didn’t hear it, check Media output and Media volume."
                state.testOnly && armed -> "Try “" + style.phrase + ", can you hear me?” near your phone. The test stops after one minute."
                armed -> "Ask near your phone. Replies play through " + state.device + "."
                !state.automatic && state.muted -> "Unmute to ask a question or stop to release the phone mic."
                state.phase == VoicePhase.LISTENING -> "Ask your question near your phone."
                state.phase == VoicePhase.LOOKING -> "Taking one photo for this question."
                answering -> "Replies play through " + state.device + "."
                state.muted -> "Resume when you want Prism to listen again."
                state.standby != null -> state.standby.explanation.removePrefix("Mic off. ")
                else -> "Checking your saved media connection."
            })
            if (state.testOnly && !state.muted && (armed || state.phase == VoicePhase.LISTENING)) {
                Spacer(Modifier.height(12.dp))
                Note("Phone mic level")
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { state.level / 100f }, color = accent, trackColor = Glass,
                    modifier = Modifier.fillMaxWidth().height(5.dp))
            }
        }
        if (state.standby == Standby.SETUP) {
            Action("Connect assistant", icon = Icons.Plug) { open(AccountKey) }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val control = if (state.automatic) (if (state.muted) "Resume" else "Pause")
                    else if (state.muted) "Unmute" else "Mute"
                Action(control, Modifier.weight(1f), if (state.muted) Icons.Play else Icons.Pause, onClick = mute)
                if (state.standby == Standby.BLOCKED || state.standby == Standby.RETRYING) {
                    Action("Retry", Modifier.weight(1f), Icons.Refresh, primary = false, onClick = interrupt)
                } else if (answering) {
                    Action("Interrupt", Modifier.weight(1f), Icons.Close, primary = false, onClick = interrupt)
                }
            }
        }
        Group {
            Detail(Icons.Ear, "Wake phrase", style.phrase, tint = accent) { open(WakeKey) }
            Rule()
            Detail(Icons.Speaker, "Voice and speed", if (state.testOnly) voice else provider + " · " + voice,
                tint = accent) { open(SoundKey) }
        }
        if (draft && !state.testOnly) Action("Review WhatsApp draft", primary = false, icon = Icons.Chat) { open(MessagesKey) }
        if (state.heard.isNotBlank() || state.answer.isNotBlank()) {
            Section(if (answering) "This question" else "Last question")
            if (state.heard.isNotBlank()) Note(state.heard)
            if (state.answer.isNotBlank()) Text(state.answer, color = White, style = Visor.type.body)
            state.firstSoundMs?.let { Note(it.toString() + " ms to speech after transcription") }
        }
        val end = if (state.automatic) "Turn off auto-listening" else if (state.testOnly) "Finish test" else "Stop listening"
        Action(end, primary = false, icon = Icons.Close, onClick = stop)
    }
}
