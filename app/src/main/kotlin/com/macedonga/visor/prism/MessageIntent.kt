// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

/** A deliberately small, local grammar. Model output is never interpreted as authorisation. */
sealed interface MessageIntent {
    data class Draft(val who: String, val text: String) : MessageIntent
    data class Reply(val text: String, val who: String = "") : MessageIntent
    data object AskRecipient : MessageIntent
    data object Help : MessageIntent
    data object Confirm : MessageIntent
    data object Cancel : MessageIntent

    companion object {
        private const val WA = """(?:wh?ats?\s*app|what['’]s\s*app|what\s+sap)"""
        private val prefix = Regex("""^(?:(?:hey|ok)\s+(?:meta|prism|muse)[,.\s]+)?(?:please\s+)?""", RegexOption.IGNORE_CASE)
        private val begin = Regex(
            """^(?:(?:send|write|start|compose)\s+(?:(?:a|to)\s+)?(?:new\s+)?)?$WA,?(?:\s+(?:text|message))?(?:\s+to)?(?:\s+(.+))?$""",
            RegexOption.IGNORE_CASE
        )
        private val middle = Regex(
            """^(?:send\s+(?:a\s+)?)?(?:message|text)(?:\s+to)?\s+(.+?)\s+(?:on|using|via|over)\s+$WA\b(.*)$""",
            RegexOption.IGNORE_CASE
        )
        private val recipientFirst = Regex(
            """^send\s+(.+?)\s+(?:a\s+)?$WA(?:\s+(?:message|text))?(?=\s+(?:saying|that says|and say|say)\b|[,:]|[.!?]?$)(.*)$""",
            RegexOption.IGNORE_CASE,
        )
        private val ask = Regex(
            """^(?:(?:send|write|start|compose)\s+(?:a\s+)?(?:new\s+)?)?$WA(?:\s+(?:message|text))?[.!?]?$""",
            RegexOption.IGNORE_CASE,
        )
        private val before = Regex(
            """^(?:send|write)\s+(?:a\s+)?message\s+(?:on|via|using)\s+$WA(?:\s+to)?\s+(.+)$""",
            RegexOption.IGNORE_CASE
        )
        private val namedReply = Regex("""^repl(?:y|ied)\s+to\s+(.+?)\s+(?:on|using|via)\s+$WA\b,?(?:\s+(?:saying|that|with))?[,:\s]*(.*)$""", RegexOption.IGNORE_CASE)
        private val reply = Regex("""^reply(?:\s+on)?\s+$WA\b,?(?:\s+(?:saying|that|with))?[,:\s]*(.*)$""", RegexOption.IGNORE_CASE)
        private val split = Regex("""(?:\s+(?:saying|that\s+says|and\s+say|say|with\s+the\s+message)\s*[:,]?\s+|[:,]\s+)""", RegexOption.IGNORE_CASE)
        private val explicit = Regex("""\b$WA\b""",RegexOption.IGNORE_CASE)
        private val action = Regex("""\b(?:send|message|text|reply|replied|saying|write|tell|draft|forward|compose)\b""",RegexOption.IGNORE_CASE)
        private val trailing = Regex("""[.!?]+$""")
        // Low-bandwidth call audio can turn “WhatsApp” into “what's up”, “what sap” or similar.
        // Only intercept likely dictation. Ambiguous words can ask for help, never authorise a send.
        private val uncertain = Regex(
            """^(?:(?:send|then|write|compose)\s+(?:(?:a|the|to)\s+)?)?wh?at(?:['’]?s)?\s*(?:up|s[a-z]{1,7})\b.{0,90}\b(?:saying|message to|that says|and say)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val dictation = Regex("""^(?:send|reply|text|message|whats?app)\b.{0,110}\bsaying\b""", RegexOption.IGNORE_CASE)
        private val possibleName = Regex("""^(?i:what['’]?s up)[,\s]+\p{Lu}[\p{L}'’-]*(?:\s+\p{Lu}[\p{L}'’-]*)?[.!?]?$""")

        fun parse(raw: String): MessageIntent? {
            val words = raw.trim().replaceFirst(prefix, "").trim()
            when (words.lowercase().replace(trailing, "")) {
                "send it", "confirm send", "yes send it", "yes, send it" -> return Confirm
                "cancel", "stop", "never mind", "don't send", "do not send", "cancel message" -> return Cancel
            }
            if (ask.matches(words)) return AskRecipient
            namedReply.matchEntire(words)?.let { return Reply(it.groupValues[2].trim(), it.groupValues[1].trim()) }
            reply.matchEntire(words)?.let { return Reply(it.groupValues[1].trim()) }
            middle.matchEntire(words)?.let {
                val tail = it.groupValues[2]
                return parts(it.groupValues[1] + tail)
            }
            val phrase = (begin.matchEntire(words) ?: before.matchEntire(words))
            if (phrase != null) {
                val body = phrase.groupValues[1]
                // Let calls, questions about WhatsApp and notification reading use their normal paths.
                if (body.startsWith("call ", true)) return null
                return parts(body)
            }
            recipientFirst.matchEntire(words)?.let {
                val target = it.groupValues[1].trim()
                if (target.lowercase() in listOf("a", "the", "to", "message to", "a message to")) return Help
                return parts(target + it.groupValues[2])
            }
            if (explicit.containsMatchIn(words) && action.containsMatchIn(words) &&
                !words.startsWith("read ", true) && !words.startsWith("show ", true)) return Help
            if (uncertain.containsMatchIn(words) || dictation.containsMatchIn(words) || possibleName.matches(words)) return Help
            return null
        }

        private fun parts(input: String): MessageIntent {
            val fields = split.split(input.replaceFirst(Regex(""",(?=\s+(?:saying|say|that says)\b)""", RegexOption.IGNORE_CASE), ""), limit = 2)
            val who = fields.first().trim().trimEnd('.', '?', '!', ',')
            if (who.isBlank() || who.length > 80) return Help
            return Draft(who, fields.getOrNull(1).orEmpty().trim())
        }
    }
}

/** Voice confirmation is scoped to one channel, one draft and a short time window. */
enum class Origin { GLASSES, TALK, SCREEN }

data class Draft(
    val ticket: String,
    val source: Origin,
    val to: String,
    val number: String,
    val body: String,
    val expires: Long,
    val destination: Destination,
    val replyKey: String = "",
    val account: String = "",
    val device: String = "",
)

enum class Destination { LINK, NOTIFICATION, APP }

class DraftGate(private val now: () -> Long) {
    private var draft: Draft? = null

    @Synchronized fun stage(value: Draft) { draft = value }

    @Synchronized fun peek(): Draft? {
        if ((draft?.expires ?: 0L) <= now()) draft = null
        return draft
    }

    @Synchronized fun consume(source: Origin, ticket: String): Draft? {
        val match = peek()?.takeIf { it.source == source && it.ticket == ticket } ?: return null
        draft = null
        return match
    }

    @Synchronized fun discardTicket(ticket: String) {
        if (draft?.ticket == ticket) draft = null
    }

    @Synchronized fun endSession(source: Origin?) {
        val held = peek() ?: return
        if (held.source == Origin.SCREEN || held.destination == Destination.APP) return
        if (source == null || held.source == source) draft = null
    }

    @Synchronized fun discard(source: Origin? = null) {
        if (source == null || draft?.source == source) draft = null
    }
}
