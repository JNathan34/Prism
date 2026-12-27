@file:OptIn(KitInternal::class)

package com.macedonga.visor.outside

import com.macedonga.visor.core.connection.GlassesConnection
import com.macedonga.visor.core.connection.isDisplayProduct
import com.macedonga.visor.core.connection.productId
import com.macedonga.visor.dat.ToolkitSession
import com.macedonga.visor.kit.KitException
import com.macedonga.visor.kit.protocol.ErrorCode
import com.macedonga.visor.kit.protocol.KitInternal
import com.macedonga.visor.kit.protocol.Transcript
import com.macedonga.visor.kit.protocol.TranscriptRequest
import com.macedonga.visor.kit.server.Caller
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** VDK transcript access is available only where the frames supply their own text. */
@Singleton
class KitTranscripts @Inject constructor(
    private val connection: GlassesConnection,
    private val toolkit: ToolkitSession,
    private val grants: KitGrants,
) {
    fun transcripts(caller: Caller, request: TranscriptRequest): Flow<Transcript> {
        if (isDisplayProduct(productId(connection.state.value.info?.build))) return displayTranscripts(caller, request)
        throw KitException(ErrorCode.UNSUPPORTED, "These glasses do not provide native app transcripts.", reason = "no_native_transcript")
    }

    /**
     * The Display's own recognition, in the Display's language: [TranscriptRequest.language] cannot change it, and
     * each transcript says the one heard. An error of the recogniser ends the stream with `failed`, reason
     * `recognizer_failed`.
     */
    private fun displayTranscripts(caller: Caller, request: TranscriptRequest): Flow<Transcript> = flow {
        var language = request.language ?: Locale.getDefault().toLanguageTag()
        toolkit.speech(caller.packageName, grants.labelOf(caller.packageName)).collect { heard ->
            when (heard) {
                is ToolkitSession.SpeechHeard.Language -> heard.tag?.let { language = it.replace('_', '-') }
                is ToolkitSession.SpeechHeard.Event -> {
                    val speech = heard.speech
                    speech.error?.let { throw KitException(ErrorCode.FAILED, "The Display's speech recognition failed: $it", reason = "recognizer_failed") }
                    val text = speech.text?.takeIf { it.isNotBlank() } ?: return@collect
                    if (!speech.final && !request.partials) return@collect
                    val confidence = speech.confidence.toDouble().takeIf { speech.final && it > 0 }
                    emit(Transcript(text, language, System.currentTimeMillis(), partial = !speech.final, confidence = confidence))
                }
            }
        }
    }
}
