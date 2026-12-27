// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.LanguageKey
import com.macedonga.visor.core.assistant.AssistantPhase
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.language.VOICE_KEY
import com.macedonga.visor.settings.CWW_KEY
import com.macedonga.visor.settings.WakeStep
import com.macedonga.visor.settings.WakeWordModel
import com.macedonga.visor.settings.WakeWordViewModel
import com.macedonga.visor.ui.VisorIcons as Icons
import com.macedonga.visor.core.settings.SettingsState
import com.macedonga.visor.core.settings.asBool
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

@Serializable data object WakeKey : NavKey

private const val HEY_META = "wakeword_enabled"
private val wakeSettings = setOf(CWW_KEY, HEY_META, "assistant_enabled", "wakeword_sound_enabled")

/** Never give up a working custom phrase while the replacement is pending, refused or unverified. */
internal suspend fun restoreHeyMeta(
    pair: String,
    states: StateFlow<SettingsState>,
    enabled: () -> Boolean,
    write: (String, Boolean) -> Boolean,
    timeoutMs: Long = 12_000,
): Boolean {
    fun current(state: SettingsState) =
        state.pair == pair && state.readAt != null && !state.unserved
    if (!current(states.value) || states.value.pending.keys.any { it in wakeSettings }) return false
    if (!enabled()) {
        if (!write(HEY_META, true)) return false
        val result = withTimeoutOrNull(timeoutMs) {
            states.first { !current(it) || HEY_META !in it.pending }
        } ?: return false
        if (!current(result) || HEY_META in result.kept || !enabled()) return false
    }
    return current(states.value) && enabled() && write(CWW_KEY, false)
}

@Composable
internal fun WakePage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val state = glassesState(view)
    val settings by view.settings.state.collectAsStateWithLifecycle()
    val link by view.connection.state.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val serial = settings.pair?.takeIf { state.connected && settings.readAt != null && it == link.target?.serial }
    val lastWake by view.assistant.lastWake.collectAsStateWithLifecycle()
    var training by remember(serial) { mutableStateOf(false) }
    var problem by remember(serial) { mutableStateOf("") }
    var switching by remember(serial) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val busy = switching || settings.pending.keys.any { it in wakeSettings }
    if (training && serial != null && state.registered) {
        val model = hiltViewModel<WakeWordViewModel>(key = "training-" + serial)
        TrainPhrase(model.enrolment, state.name, state.custom == true, view.settings.value(VOICE_KEY), open) {
            training = false
            view.settings.read()
        }
        return
    }
    Page("Wake phrase", back) {
        if (!state.connected) {
            Note("Connect your glasses to see which wake phrase is active. Any phrase already taught to them stays on the frames.")
            Action("My glasses", icon = Icons.Glasses) { open(DevicesKey) }
            return@Page
        }
        if (serial == null) {
            Detail(Icons.Refresh, "Reading glasses settings", "Keep the arms open.") { view.settings.read() }
            return@Page
        }
        WakeOptions(
            state, lastWake?.takeIf { it.serial == serial }?.name, busy, alternate = config.phraseConfig != null,
            enable = { view.store.update { it.copy(enabled = true) } },
            train = { training = true },
            change = { key, on ->
                if (!busy) problem = if (view.wakeSetting(key, on, serial)) "" else "Check the connection and try again."
            },
            restore = {
                if (!busy && !switching) {
                    switching = true
                    problem = ""
                    scope.launch {
                        try {
                            val done = restoreHeyMeta(serial, view.settings.state,
                                enabled = { asBool(view.settings.value(HEY_META)) },
                                write = { key, on -> view.wakeSetting(key, on, serial) })
                            if (!done) problem = "Couldn’t confirm Hey Meta. Your custom phrase hasn’t been turned off."
                        } finally { switching = false }
                    }
                }
            },
        )
        if (busy) Note("Saving to glasses…")
        if (problem.isNotBlank()) Note(problem, color = Visor.colors.signal)
        if (settings.kept.any { it in wakeSettings }) {
            Detail(Icons.Refresh, "The glasses kept their previous setting", "Tap to check again.") { view.settings.read() }
        }
        if (state.custom == true && config.phraseConfig != null) {
            Detail(Icons.Apps, "Separate assistant for custom phrases", "Tap to use " + state.selected.label + " for all wake phrases.") {
                view.store.update { it.copy(usePhraseServer = false) }
            }
        } else if (!state.configured) {
            Detail(Icons.Voice, "Connect " + state.selected.label, "Choose who answers your wake phrase.") { open(VoiceHubKey) }
        }
    }
}

@Composable
internal fun WakeOptions(
    state: HomeState, lastWake: String?, busy: Boolean, alternate: Boolean = false,
    enable: () -> Unit, train: () -> Unit,
    change: (String, Boolean) -> Unit, restore: () -> Unit,
) {
    val label = if (state.custom == true && state.name.isNullOrBlank()) "Your custom phrase" else state.phrase
    Group {
        Detail(Icons.Mic, label, when {
            state.custom == true && state.name.isNullOrBlank() -> "Your glasses already have a phrase. Try it before training again."
            state.custom == true -> "Trained on these glasses"
            state.custom == null -> "Try saying the phrase you usually use."
            state.wakeEnabled == false -> "Off"
            else -> "Built into your glasses"
        })
        if (lastWake != null) {
            Rule()
            Detail(Icons.Check, "Last wake", lastWake, Mint)
        }
    }
    when {
        !state.enabled -> Action("Enable assistant", onClick = enable)
        state.assistantEnabled == false -> Action("Enable voice on glasses", enabled = !busy) { change("assistant_enabled", true) }
        else -> {
            Group {
                if (state.custom == true) {
                    Detail(Icons.Replay, "Switch to Hey Meta", "Turn off the custom phrase on these glasses.") { if (!busy) restore() }
                    Rule()
                } else {
                    PrismToggle("Hey Meta", "Wake the assistant by voice", state.wakeEnabled == true,
                        { Icon(Icons.Ear, null, Modifier.size(23.dp), tint = White) }) { if (!busy) change(HEY_META, it) }
                    Rule()
                    if (state.name != null) {
                        Detail(Icons.Replay, "Use “" + state.name + "”", "Try the last phrase trained on these glasses.") {
                            if (!busy) change(CWW_KEY, true)
                        }
                        Rule()
                    }
                }
                PrismToggle("Wake sound", "Play a tone when the glasses hear you", state.tone == true,
                    { Icon(Icons.Speaker, null, Modifier.size(23.dp), tint = White) }) { if (!busy) change("wakeword_sound_enabled", it) }
            }
            Action(if (state.custom == true) "Train a different phrase" else "Train a custom phrase",
                enabled = state.phase == AssistantPhase.LISTENING && !busy, onClick = train)
            if (!state.registered) Note("Waiting for the glasses to open the voice connection.")
            else if (!alternate && state.configured) Note("The glasses wake on their own. " + state.selected.label + " replies through the frames.")
        }
    }
}

@Composable
internal fun TrainPhrase(
    model: WakeWordModel, previous: String?, replacing: Boolean, language: String?,
    open: (NavKey) -> Unit, close: () -> Unit,
) {
    val step by model.step.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf(previous ?: "Hey Jarvis") }
    var starting by remember { mutableStateOf(false) }
    val phase by model.phase.collectAsStateWithLifecycle()
    val ready = phase == AssistantPhase.LISTENING
    val valid = WakeWordModel.validPhrase(input)
    DisposableEffect(model) {
        model.enter()
        onDispose { model.leave() }
    }
    BackHandler { close() }
    Page("Custom phrase", close) {
        when (val current = step) {
            WakeStep.Phrase -> {
                Field("Wake phrase", input, { input = it.take(40) })
                if (!valid && input.isNotBlank()) Note("Use 4–40 characters, starting and ending with a letter or number. Hey Meta and Hey Muse are reserved.")
                Note("You’ll say this three times. Keep your glasses on and use your normal speaking voice.")
                if (replacing) Note("Training another phrase replaces the one on your glasses.", color = LocalStyle.current.finish.accent)
                if (language != null && !language.startsWith("en_US")) {
                    Detail(Icons.Globe, "English (US) may be needed", "Check the language on your glasses before training.") { open(LanguageKey) }
                }
                Action(if (starting) "Opening session…" else "Start training", enabled = valid && ready && !starting) {
                    starting = true
                    model.setPhrase(input.trim())
                    model.begin()
                }
            }
            is WakeStep.Take -> {
                Text("Sample " + (current.index + 1) + " of " + WakeWordModel.TAKES,
                    style = Visor.type.heading, color = Dim)
                LinearProgressIndicator(progress = { current.index.toFloat() / WakeWordModel.TAKES },
                    modifier = Modifier.fillMaxWidth(), color = LocalStyle.current.finish.accent, trackColor = Visor.colors.control)
                Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val level by model.level.collectAsStateWithLifecycle()
                    SoundBars(Modifier.size(82.dp, 54.dp), LocalStyle.current.finish.accent, level * 6f)
                    Text("“" + input.trim() + "”", style = Visor.type.title, color = White, fontWeight = FontWeight.SemiBold)
                }
                Note(when {
                    current.recording -> "Say the phrase now."
                    current.missed -> "The glasses didn’t send enough audio. Try this sample again."
                    else -> "Tap Record, then say the phrase once."
                }, center = true, modifier = Modifier.fillMaxWidth())
                Action(if (current.recording) "Listening on glasses…" else "Record", icon = Icons.Mic,
                    enabled = !current.recording && ready) { model.record() }
            }
            WakeStep.Enrolling -> {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = LocalStyle.current.finish.accent)
                Note("Your glasses are learning the phrase. Keep them connected. This can take up to three minutes.")
            }
            is WakeStep.Enrolled -> {
                Detail(Icons.Check, "Phrase learned", current.phrase, Mint)
                Action("Done", onClick = close)
            }
            is WakeStep.Failed -> {
                Detail(Icons.Info, "Couldn’t train this phrase", current.why?.take(160)
                    ?: "Check the connection and language on your glasses, then try again.")
                Action("Try again", enabled = ready) { starting = false; model.retry() }
            }
        }
        if (step !is WakeStep.Enrolled) Action("Cancel", primary = false, onClick = close)
    }
}