package com.macedonga.visor.settings

import com.macedonga.visor.core.assistant.Assistant
import com.macedonga.visor.core.assistant.AssistantPhase
import com.macedonga.visor.core.assistant.Prefs
import com.macedonga.visor.core.settings.SettingsBook
import com.macedonga.visor.res.Res
import com.macedonga.visor.res.ww_failed_body
import com.macedonga.visor.res.ww_no_link
import com.macedonga.visor.settings.WakeWordModel.Companion.TAKES
import com.macedonga.visor.settings.WakeWordModel.Companion.validPhrase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The enrolment over the assistant's wake word service, with the phrase kept in the pair's [prefs]; [scope] lives as long as the page. */
class WakeWordEnrolment(
    private val assistant: Assistant,
    private val settings: SettingsBook,
    private val prefs: Prefs,
    private val scope: CoroutineScope,
) : WakeWordModel {

    private val _enrolled = MutableStateFlow(prefs.getString(WAKE_WORD_ENROLLED, null)?.ifBlank { null })
    override val enrolled: StateFlow<String?> = _enrolled.asStateFlow()

    private val _step = MutableStateFlow<WakeStep>(WakeStep.Phrase)
    override val step: StateFlow<WakeStep> = _step.asStateFlow()

    private val _phrase = MutableStateFlow("")
    override val phrase: StateFlow<String> = _phrase.asStateFlow()

    override val level: StateFlow<Float> = assistant.wakeWord.level
    override val phase: StateFlow<AssistantPhase> = assistant.phase

    private val clips = mutableListOf<ByteArray>()
    private var session: String? = null
    private val owner = settings.state.value.pair
    private fun samePair() = settings.state.value.pair == owner
    private var operation: Job? = null

    private fun wipe() {
        clips.forEach { it.fill(0) }
        clips.clear()
    }

    private fun keep(name: String) {
        if (!samePair()) return
        prefs.edit().putString(WAKE_WORD_ENROLLED, name).apply()
        owner?.let(assistant::clearWakeReport)
        // Some firmware saves a model without activating it. Only enable a confirmed new phrase.
        if (settings.value(CWW_KEY) != "true") settings.write(CWW_KEY, "true")
        settings.read()
        assistant.customWakePhrase = name
        _enrolled.value = name
    }

    override fun turnOff() {
        settings.write(CWW_KEY, "false")
    }

    override fun enter() {
        leave()
        _step.value = WakeStep.Phrase
        // A session left open (the app killed, a reinstall) keeps the glasses from waking on "Hey Meta".
        (prefs.getStringSet(OPEN, null).orEmpty() - setOfNotNull(session)).forEach(::close)
    }

    override fun leave() {
        val work = operation
        operation = null
        work?.cancel()
        val id = session
        session = null
        wipe()
        if (id != null) close(id, work)
    }

    // A final capture-stop must reach these glasses before the session-end. A disconnected
    // session stays in this pair's private preferences for recovery on the next visit.
    private fun close(id: String, after: Job? = null) {
        lasting.launch {
            after?.join()
            if (samePair() && assistant.wakeWord.end(id)) mark(id, open = false)
        }
    }

    private suspend fun mark(id: String, open: Boolean) = marking.withLock {
        val ids = prefs.getStringSet(OPEN, null).orEmpty()
        prefs.edit().putStringSet(OPEN, if (open) ids + id else ids - id).apply()
    }

    override fun setPhrase(text: String) {
        _phrase.value = text.trim()
    }

    override fun begin() {
        val text = _phrase.value
        if (!validPhrase(text) || operation?.isActive == true) return
        leave()
        operation = scope.launch {
            if (!samePair()) {
                _step.value = WakeStep.Failed(null, Res.string.ww_no_link)
                return@launch
            }
            // An open sent immediately before Back still needs to be paired with a close.
            withContext(NonCancellable) {
                val id = assistant.wakeWord.begin(text)
                if (id != null) mark(id, open = true)
                if (!this@launch.isActive || !samePair()) {
                    if (id != null) close(id)
                } else if (id == null) {
                    _step.value = WakeStep.Failed(null, Res.string.ww_no_link)
                } else {
                    session = id
                    _step.value = WakeStep.Take(0)
                }
            }
        }
    }

    override fun record() {
        val take = _step.value as? WakeStep.Take ?: return
        val id = session ?: return
        if (take.recording || !samePair()) return
        _step.value = take.copy(recording = true, missed = false)
        operation = scope.launch {
            val clip = assistant.wakeWord.record()
            if (!isActive || !samePair() || id != session) {
                clip?.fill(0)
                return@launch
            }
            if (clip == null || clip.size < MIN_BYTES) {
                clip?.fill(0)
                _step.value = take.copy(recording = false, missed = true)
                return@launch
            }
            clips += clip
            if (clips.size < TAKES) _step.value = WakeStep.Take(clips.size) else enroll()
        }
    }

    private suspend fun enroll() {
        _step.value = WakeStep.Enrolling
        val text = _phrase.value
        val id = session ?: return
        val result = assistant.wakeWord.enroll(text, clips.toList())
        if (id != session || !samePair()) return
        wipe()
        session = null
        close(id)
        if (result?.success == true) {
            val name = text
            keep(name)
            _step.value = WakeStep.Enrolled(name)
        } else if (_step.value is WakeStep.Enrolling) {
            _step.value = WakeStep.Failed(result?.error?.ifEmpty { null }, Res.string.ww_failed_body)
        }
    }

    override fun retry() {
        leave()
        _step.value = WakeStep.Phrase
    }

    private companion object {
        // A quarter second of 16 kHz 16-bit audio: anything shorter is no phrase.
        const val MIN_BYTES = 8_000
        const val OPEN = "open_sessions"
        val lasting = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val marking = Mutex()
    }
}

/** Where a pair's enrolled phrase is kept: the pair's own "wake_word" settings, under this key. */
const val WAKE_WORD_PREFS = "wake_word"
const val WAKE_WORD_ENROLLED = "enrolled"

const val CWW_KEY = "custom_wake_word_enabled"
