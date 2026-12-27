// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.core.assistant

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A capture acknowledgement can precede the matching image by more than eight seconds.
 * Give only an acknowledged capture the extra time. A disconnected/superseded turn gets
 * neither the photo nor the right to speak about it. See Visor issue 234.
 */
internal suspend fun awaitFramePhoto(
    image: CompletableDeferred<ByteArray?>,
    glassesCaptured: Boolean,
    acknowledged: () -> Boolean,
    current: () -> Boolean,
    initialMs: Long = 8_000,
    extraMs: Long = 5_000,
): ByteArray? {
    suspend fun waitFor(ms: Long): ByteArray? = withTimeoutOrNull(ms) {
        while (!image.isCompleted && current()) kotlinx.coroutines.delay(35)
        if (image.isCompleted) image.await() else null
    }
    if (!current()) return null
    val result = waitFor(initialMs)
        ?: if (current() && !image.isCompleted && !glassesCaptured && acknowledged()) waitFor(extraMs) else null
    if (current()) return result
    result?.fill(0)
    return null
}

/** Keep actions and real-time lookups on the normal path, where tools and confirmations are available. */
internal object FastQuestions {
    private val question = Regex(
        """^(?:what|why|who|how|when|where|which|can|could|would|do|does|did|should|will|is|was|are|were|explain|tell me|describe|translate|spell|define|compare|summari[sz]e|calculate|give me|hello|hi|thanks|thank you)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val tool = Regex(
        """\b(?:whats\s?app|send|reply|message|text|call|share|contact|read|open|launch|play|music|song|skip|volume|stop|pause|start|record|camera|capture|photo|picture|video|remind|alarm|timer|calendar|event|appointment|tomorrow|yesterday|today|now|current\w*|latest|recent\w*|this (?:week|month|year)|search|look up|check|find|near\w*|weather|forecast|time|date|directions|route|traffic|maps|location|navigate|distance|here|battery|settings|glasses|case|screen|see|looking|light|notes?|diary|memory|remember|forget|switch|change|control|turn (?:on|off)|live|news|price|score|stock|rate|schedule|tools?)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun eligible(words: String): Boolean =
        words.length in 2..1_200 && question.containsMatchIn(words.trimStart()) && !tool.containsMatchIn(words)
}

/** Convert the stream of provider deltas into speakable units without losing the unfinished tail. */
internal class SpokenPieces(private val offer: (String) -> Unit) {
    private var text = ""
    private var started = false

    fun append(delta: String) {
        text += delta
        while (text.isNotEmpty()) {
            val end = pieceEnd(text, 0, if (started) NEXT_PIECE else 18, ended = false)
            if (end <= 0) break
            output(text.take(end))
            text = text.drop(end)
        }
    }

    fun finish() {
        output(text)
        text = ""
    }

    private fun output(piece: String) {
        if (sounds(piece)) {
            offer(piece)
            started = true
        }
    }
}


/** Never let a response body, model prompt, token or server URL become a spoken error. */
internal fun voiceFailure(config: AssistantConfig, error: Exception?): String {
    val name = when (config.provider) {
        Provider.OPENAI_COMPATIBLE -> "your server"
        else -> config.provider.title
    }
    if (!config.hasModel) return "Finish setting up $name in Prism first."
    if (error is NotAllowed) return "Approve $name in Prism’s assistant settings first."
    if (error is ModelRefused) {
        val reason = error.why ?: when (error.code) {
            401, 403 -> Refusal.KEY
            402 -> Refusal.CREDIT
            404 -> Refusal.MODEL
            429 -> Refusal.LIMIT
            else -> null
        }
        return when (reason) {
            Refusal.KEY -> if (config.provider == Provider.CHATGPT) "Sign in to ChatGPT again in Prism."
                else "Check the API key for $name in Prism."
            Refusal.PLAN -> "Allow Prism to use your plan in ChatGPT’s usage settings."
            Refusal.CREDIT -> "Check the billing balance for $name."
            Refusal.LIMIT -> "You’ve reached the limit for $name. Please try again later."
            Refusal.MODEL -> "That model isn’t available. Choose another one in Prism."
            null -> "I couldn’t get a reply from $name. Please try again."
        }
    }
    if (error is kotlinx.coroutines.TimeoutCancellationException || error?.let { it::class.simpleName } in
        setOf("SocketTimeoutException", "InterruptedIOException")) return "$name took too long to answer. Please try again."
    if (error?.let { it::class.simpleName } in setOf("UnknownHostException", "NoRouteToHostException", "ConnectException"))
        return "I can’t reach $name. Check your internet connection."
    return "I couldn’t get a reply from $name. Please try again."
}
