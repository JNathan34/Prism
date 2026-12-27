// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.core.assistant

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Short, ephemeral phone / Bluetooth turns. No device tools, images, user files or account history. */
class QuickVoice(private val store: AssistantConfigStore, private val plan: ChatGptPlan) {
    suspend fun answer(
        question: String, history: List<Exchange>, onText: (String) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val c = store.config.value
        check(c.enabled && c.hasModel && c.answerModel.isNotBlank()) { "Finish assistant setup first." }
        if (!store.allows(c.service)) throw NotAllowed(c.service)
        val system = "You are the voice assistant in Prism. Answer immediately in one or two short, natural spoken " +
            "sentences unless more detail is requested. No Markdown, greetings or preamble. Use the speaker’s language. " +
            "You have no camera, online lookup or action tools in this audio mode. Never claim to see, call or send. " +
            "For a message, tell the user to say WhatsApp, a name, then saying and their message. " + c.instructions.take(1600)
        val messages = JSONArray()
        val claude = c.provider == Provider.CLAUDE
        val signedIn = c.provider == Provider.CHATGPT
        fun line(role: String, text: String) {
            messages.put(JSONObject().put("role", role).put("content", text))
        }
        if (!claude && !signedIn) line("system", system)
        for (turn in history.takeLast(5)) {
            line("user", turn.question)
            line("assistant", turn.answer)
        }
        line("user", question)
        val request = JSONObject().put("model", c.answerModel).put("stream", true)
        val full = StringBuilder()
        val job = currentCoroutineContext()
        fun append(part: String) {
            job.ensureActive()
            if (part.isBlank() && full.isEmpty()) return
            check(full.length + part.length <= 24000) { "Voice response too long." }
            full.append(part)
            onText(part)
        }
        if (signedIn) {
            request.put("input", messages).put("instructions", system)
            // Use the plan's own Responses endpoint and permissions. Never send its token to another API.
            val response = plan.spoken(request, ::append)
            if (full.isEmpty()) {
                val text = response.optJSONArray("output")?.objects().orEmpty()
                    .flatMap { it.optJSONArray("content")?.objects().orEmpty() }
                    .filter { it.optString("type") == "output_text" }.joinToString("") { it.optString("text") }
                append(text)
            }
        } else {
            val base = c.api.trim().trimEnd('/')
            require(base.startsWith("https://") || (c.provider == Provider.OPENAI_COMPATIBLE &&
                base.startsWith("http://") && c.apiKey.isBlank())) { "Use HTTPS when sending an API key." }
            val path = if (claude) "/messages" else "/chat/completions"
            val auth = if (claude) anthropicHeaders(c.apiKey) else bearerHeaders(c.apiKey)
            request.put("messages", messages)
            if (claude) request.put("max_tokens", 500).put("system", system)
            httpLines(base + path, auth + mapOf("Content-Type" to "application/json", "Accept" to "text/event-stream"),
                request.toString().encodeToByteArray(), 5500, 22000) { status, next ->
                check(status in 200..299) {
                    when (status) {
                        401, 403 -> "Check your provider key and model access."
                        429 -> "The provider’s usage limit was reached."
                        else -> "The selected voice model returned HTTP $status."
                    }
                }
                while (true) {
                    job.ensureActive()
                    val raw = next() ?: break
                    if (!raw.startsWith("data:") && !raw.startsWith("{")) continue
                    val value = raw.removePrefix("data:").trim()
                    if (value == "[DONE]") break
                    val event = runCatching { JSONObject(value) }.getOrNull() ?: continue
                    check(!event.has("error")) { "The provider stopped the response." }
                    if (claude) {
                        if (event.optString("type") == "message_stop") break
                        val delta = event.optJSONObject("delta")
                        if (delta?.optString("type") == "text_delta") append(delta.optString("text"))
                    } else {
                        val choice = event.optJSONArray("choices")?.optJSONObject(0) ?: continue
                        val content = choice.optJSONObject("delta") ?: choice.optJSONObject("message")
                        if (content != null && !content.isNull("content")) append(content.optString("content"))
                        if (!choice.isNull("finish_reason") && choice.optString("finish_reason").isNotBlank()) break
                    }
                }
            }
        }
        full.toString().trim().also { check(it.isNotEmpty()) { "No spoken answer came back." } }
    }
}
