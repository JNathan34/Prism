// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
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
    private val shortcuts: (Provider) -> List<Provider> = { Personalisation().shortcuts(it) },
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private class Request(val current: Provider, val chosen: Provider, val expires: Long)
    @Volatile private var pending: Request? = null

    private fun request() = pending?.takeIf { it.expires > now() }

    fun clear() { pending = null }

    fun waiting() = request() != null

    fun handles(words: String): Boolean {
        val text = command(words)
        return request() != null || propose(text) != null || text == CONFIRM || text in identify || text in listShortcuts
    }

    /** Called on main after the message grammar has had first refusal, including its pending dictation. */
    fun hear(words: String, direct: Boolean, activate: (Provider) -> Unit): String? {
        val text = command(words)
        val queued = request()
        clear()
        val current = store.config.value.provider
        if (text in identify) return "You’re using " + current.spokenName + "."
        if (text in listShortcuts) {
            val list = shortcuts(current).mapIndexed { i, item -> (i + 1).toString() + ", " + item.spokenName }
            return "Your shortcuts are " + list.joinToString(". ") + "."
        }
        val confirming = text == CONFIRM
        val target = if (confirming) {
            if (queued == null || queued.current != current) return "No assistant switch is pending."
            queued.chosen
        } else {
            propose(text) { shortcuts(current) }
                ?: return if (queued != null) "Switch cancelled. Still using " + current.spokenName + "." else null
        }
        if (target == current) return "You’re already using " + current.spokenName + "."
        val candidate = store.previewProvider(target)
        if (!candidate.readyForVoice || !store.allows(candidate.service))
            return "Finish setting up " + target.spokenName + " and allow sharing in Prism first."
        if (!confirming) {
            pending = Request(current, target, now() + 25_000)
            return "Start a fresh chat with " + target.spokenName + "? Say confirm switch or cancel."
        }
        activate(target)
        return "Switched to " + target.spokenName + "."
    }

    private val Provider.spokenName: String get() = when (this) {
        Provider.GROK -> "Grok by xAI"
        Provider.GROQ -> "Groq Cloud"
        else -> label
    }

    companion object {
        private fun command(words: String): String = words.trim().lowercase()
            .replaceFirst(wake, "").trimEnd('.', '!', '?', ',', ' ').replace(space, " ")

        /** A recognition variant may propose a provider. Only the separate exact reply accepts it. */
        internal fun propose(words: String, pins: () -> List<Provider> = { Personalisation.defaults }): Provider? {
            val text = command(words)
            val item = switch.matchEntire(text)?.groupValues?.get(1) ?: return null
            val number = shortcut.matchEntire(item)?.groupValues?.get(1)
            if (number != null) return pins().getOrNull(numbers.getValue(number))
            return aliases[item.replace(" ", "")]
        }

        /** Strictly local, never confirmation. Used only when both speech passes agree. */
        internal fun sameLocalRequest(first: String, second: String): Boolean {
            val a = command(first)
            val b = command(second)
            if (a in identify) return b in identify
            if (a in listShortcuts) return b in listShortcuts
            // Compare numbered slots as slots. They may have been customised on this phone.
            val left = switch.matchEntire(a)?.groupValues?.get(1) ?: return false
            val right = switch.matchEntire(b)?.groupValues?.get(1) ?: return false
            val slot = shortcut.matchEntire(left)?.groupValues?.get(1)
            if (slot != null) {
                val other = shortcut.matchEntire(right)?.groupValues?.get(1) ?: return false
                return numbers.getValue(slot) == numbers.getValue(other)
            }
            val provider = aliases[left.replace(" ", "")] ?: return false
            return provider == aliases[right.replace(" ", "")]
        }

        private const val CONFIRM = "confirm switch"
        private val wake = Regex("""^(?:(?:hey|ok)\s+(?:meta|prism|muse)[,.\s]+)?(?:please\s+)?""")
        private val space = Regex("""\s+""")
        private val switch = Regex("""(?:(?:switch(?:ed)?|changed?)(?: (?:my |the )?assistant)? to|switch(?:ed)?) ([a-z0-9 ]{2,28})""")
        private val shortcut = Regex("""(?:assistant|assist|shortcut) (?:number )?([1-4]|one|two|too|to|three|four|for)""")
        private val numbers = mapOf("one" to 0, "two" to 1, "too" to 1, "to" to 1, "three" to 2, "four" to 3, "for" to 3, "1" to 0, "2" to 1, "3" to 2, "4" to 3)
        private val listShortcuts = setOf("list my assistants", "list my shortcut", "list my shortcuts", "what are my assistant shortcuts")
        private val identify = setOf(
            "which assistant am i using", "what assistant am i using", "which assistant is active",
            "which assistant are you", "which a system am i using", "which is system am i using",
            "with assistant am i using", "which assists into my using",
        )
        private val aliases = mapOf(
            "chatgpt" to Provider.CHATGPT, "gemini" to Provider.GEMINI, "googlegemini" to Provider.GEMINI,
            "claude" to Provider.CLAUDE, "openai" to Provider.OPENAI, "openaiapi" to Provider.OPENAI,
            "grok" to Provider.GROK, "groq" to Provider.GROQ, "openrouter" to Provider.OPENROUTER,
            "meta" to Provider.META, "metaai" to Provider.META, "muse" to Provider.META,
            "customserver" to Provider.OPENAI_COMPATIBLE, "mycustomserver" to Provider.OPENAI_COMPATIBLE,
            "groqcloud" to Provider.GROQ, "grokcloud" to Provider.GROQ, "grokbyxai" to Provider.GROK,
            // Common English call-audio transcripts. These are matched only against an entire switch command.
            "openeye" to Provider.OPENAI, "metai" to Provider.META, "chatgp" to Provider.CHATGPT,
            "groc" to Provider.GROK, "grock" to Provider.GROK, "grog" to Provider.GROK,
            "jimini" to Provider.GEMINI, "germini" to Provider.GEMINI, "claud" to Provider.CLAUDE,
            "metaa" to Provider.META, "metae" to Provider.META, "metay" to Provider.META,
            "openi" to Provider.OPENAI, "metaeye" to Provider.META, "meadoweye" to Provider.META,
            "metaeight" to Provider.META, "chatgt" to Provider.CHATGPT, "chatgpu" to Provider.CHATGPT,
            "chatgpto" to Provider.CHATGPT, "cloud" to Provider.CLAUDE, "claw" to Provider.CLAUDE,
            "grouque" to Provider.GROK, "groco" to Provider.GROK, "grocco" to Provider.GROK,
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
    @ApplicationContext context: Context,
    private val store: AssistantConfigStore,
    private val messages: WhatsAppOutbox,
    private val talk: TalkController,
) : SpokenCommands {
    private val switching = VoiceSwitch(store, shortcuts = { Personalisation.read(context).shortcuts(it) })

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
