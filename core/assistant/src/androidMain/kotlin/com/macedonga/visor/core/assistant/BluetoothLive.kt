// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.core.assistant

import com.macedonga.visor.core.assistant.mcp.ToolAction
import com.macedonga.visor.core.assistant.mcp.ToolResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

/** Reuse the glasses' native streaming clients for a private audio-only conversation.
 * No camera frames, message tools or diary entries. */
class BluetoothLive(
    scope: CoroutineScope, config: AssistantConfig, store: AssistantConfigStore,
    audio: (ShortArray, Int) -> Unit, speaking: () -> Boolean, cut: () -> Unit,
    words: (String, String) -> Unit, failed: () -> Unit,
) {
    init {
        require(config.hasLiveModel && config.liveService?.let(store::allows) == true)
        require(config.effectiveLiveApi.startsWith("https://") || config.effectiveLiveKey.isBlank())
    }
    private val child = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
    private val session = LiveModelSession(
        child, config.copy(vision = false, webSearch = false), java.util.Locale.getDefault(),
        LiveToolset(
            "You are the voice assistant in Prism. Speak naturally in the user's language. " +
                "Answer in one or two sentences unless asked for more. No preamble. You only receive audio. " +
                "You cannot see, send, call or use tools. For WhatsApp, explain that the user can use Talk mode. " +
                config.instructions.take(1600), JSONArray(), JSONArray(),
        ) { _, _, _ -> LiveToolOutcome(ToolResult("There are no tools in this session.", true), null, emptyList(), emptyList()) },
        object : LivePlayout {
            override fun recordTurn(turnId: String, startedAt: Long, question: String, answer: String, photo: ByteArray?,
                                    remembered: List<String>, actions: List<ToolAction>) = words(question, answer)
            override fun pushAudio(turnId: String, samples: ShortArray, rate: Int, question: String, answer: String) = audio(samples, rate)
            override fun finishAudio(turnId: String) = Unit
            override suspend fun awaitAudioIdle() = Unit
            override val isSpeaking get() = speaking()
            override fun interrupt() = cut()
            override fun note(text: String) = Unit
        }, frameProvider = { null }, onSessionFailed = { failed() },
    )
    suspend fun start() = session.start()
    fun input(samples: ShortArray) = session.hearPcm16k(samples)
    fun close() = session.close()
}
