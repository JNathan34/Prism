// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.os.SystemClock
import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.assistant.SpokenCommands
import com.macedonga.visor.core.assistant.service
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Separate short-lived state for each microphone. A confirmation cannot cross sessions. */
internal class VoiceSwitch(
    private val store: AssistantConfigStore,
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private class Request(val current: Provider, val chosen: Provider, val expires: Long)
    @Volatile private var pending: Request? = null

    private fun request() = pending?.takeIf { it.expires > now() }

    private fun command(words: String): String = words.trim().lowercase()
        .replaceFirst(wake, "").trimEnd('.', '!', '?', ' ').replace(space, " ")

    fun clear() { pending = null }

    fun waiting() = request() != null

    fun handles(words: String): Boolean {
        val text = command(words)
        val name = switch.matchEntire(text)?.groupValues?.get(1)?.replace(" ", "")
        return request() != null || name in aliases || name == "meta" || name == "metaai" ||
            text == CONFIRM || text in identify
    }

    /** Called on main after the message grammar has had first refusal, including its pending dictation. */
    fun hear(words: String, direct: Boolean, activate: (Provider) -> Unit): String? {
        val text = command(words)
        val queued = request()
        clear()
        val current = store.config.value.provider
        if (text in identify) return "You’re using " + current.label + "."
        val confirming = text == CONFIRM
        val target = if (confirming) {
            if (queued == null || queued.current != current) return "No assistant switch is pending."
            queued.chosen
        } else {
            val name = switch.matchEntire(text)?.groupValues?.get(1)
                ?: return if (queued != null) "Switch cancelled. Still using " + current.label + "." else null
            val normalized = name.replace(" ", "")
            if (normalized in setOf("meta", "metaai")) {
                return if (direct) "Choose Meta AI on the Prism home screen to release the glasses."
                else "End the session and enable Hey Meta in Meta AI to switch back."
            }
            aliases[normalized] ?: return null
        }
        if (target == current) return "You’re already using " + current.label + "."
        val candidate = store.previewProvider(target)
        if (!candidate.readyForVoice || !store.allows(candidate.service))
            return "Finish setting up " + target.label + " and allow sharing in Prism first."
        if (!confirming) {
            pending = Request(current, target, now() + 25_000)
            return "Start a fresh chat with " + target.label + "? Say confirm switch or cancel."
        }
        activate(target)
        return "Switched to " + target.label + "."
    }

    private companion object {
        const val CONFIRM = "confirm switch"
        val wake = Regex("""^(?:(?:hey|ok)\s+(?:meta|prism|muse)[,.\s]+)?(?:please\s+)?""")
        val space = Regex("""\s+""")
        val switch = Regex("""(?:switch|change)(?: (?:my |the )?assistant)? to ([a-z0-9 ]{2,28})""")
        val identify = setOf("which assistant am i using", "what assistant am i using", "which assistant is active")
        val aliases = mapOf(
            "chatgpt" to Provider.CHATGPT, "gemini" to Provider.GEMINI, "googlegemini" to Provider.GEMINI,
            "claude" to Provider.CLAUDE, "openai" to Provider.OPENAI, "openaiapi" to Provider.OPENAI,
            "grok" to Provider.GROK, "groq" to Provider.GROQ, "openrouter" to Provider.OPENROUTER,
            "customserver" to Provider.OPENAI_COMPATIBLE,
        )
    }
}

internal fun AssistantConfigStore.useAssistant(target: Provider) {
    if (config.value.provider != target) {
        switchLiveProvider(null)
        switchProvider(target)
    }
    if (!config.value.enabled) update { it.copy(enabled = true) }
}

@Singleton
class GlassesCommands @Inject constructor(
    private val store: AssistantConfigStore,
    private val messages: WhatsAppOutbox,
    private val talk: TalkController,
) : SpokenCommands {
    private val switching = VoiceSwitch(store)

    override fun handles(words: String, reply: Boolean): Boolean =
        messages.handles(words, reply) || switching.handles(words)

    override suspend fun hear(words: String, reply: Boolean, exact: String): String? {
        val message = messages.hear(words, reply, exact)
        if (message != null) {
            switching.clear()
            return message
        }
        return withContext(Dispatchers.Main.immediate) {
            if (talk.state.value.active) {
                switching.clear()
                "End the active Talk session first."
            } else switching.hear(words, direct = true, store::useAssistant)
        }
    }

    override fun reset() {
        switching.clear()
        messages.reset()
    }
}
