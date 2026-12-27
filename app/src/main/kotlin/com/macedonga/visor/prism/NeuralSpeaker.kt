// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal typealias SpeechRenderer = suspend (String, VoiceStyle) -> VoiceClip
internal typealias SpeechProducer = suspend (suspend (SpeechRenderer) -> Unit) -> Unit

/** Synthesise the next sentence while playing this one. No pre-rendered recordings or cloud TTS. */
internal class NeuralSpeaker(
    scope: CoroutineScope,
    context: Context,
    attributes: AudioAttributes,
    outputValid: () -> Boolean,
    private val started: (String) -> Unit,
    private val done: (String) -> Unit,
    private val failed: () -> Unit,
    private val output: ClipOutput = ClipPlayer(attributes, outputValid),
    private val producer: SpeechProducer = { work ->
        SpeechPool.open(context.assets) { engine -> work { text, style -> SpeechPool.render(engine, text, style) } }
    },
) : AutoCloseable {
    private data class Request(val epoch: Long, val id: String, val text: String, val style: VoiceStyle)
    private data class Part(val request: Request, val clip: VoiceClip?, val last: Boolean)
    private val epoch = AtomicLong()
    private val requests = Channel<Request>(512)
    private val audio = Channel<Part>(1)

    private val worker = scope.launch(Dispatchers.IO) {
        try {
            coroutineScope {
                launch {
                    producer { render ->
                        for (request in requests) {
                            if (request.epoch != epoch.get()) continue
                            val pieces = spokenParts(request.text)
                            if (pieces.isEmpty()) audio.send(Part(request, null, true))
                            for ((position, phrase) in pieces.withIndex()) {
                                if (request.epoch != epoch.get()) break
                                val clip = render(phrase, request.style)
                                if (request.epoch == epoch.get()) audio.send(Part(request, clip, position == pieces.lastIndex))
                            }
                        }
                    }
                    audio.close()
                }
                for ((request, clip, last) in audio) {
                    fun current() = isActive && request.epoch == epoch.get()
                    if (!current()) continue
                    if (clip != null) output.play(clip, ::current) { if (current()) started(request.id) }
                    if (last && current()) done(request.id)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (isActive) failed()
        } catch (_: LinkageError) {
            if (isActive) failed()
        } finally {
            requests.cancel()
            audio.cancel()
            output.silence()
        }
    }

    fun speak(id: String, text: String, style: VoiceStyle): Boolean =
        worker.isActive && requests.trySend(Request(epoch.get(), id, text, style)).isSuccess

    fun stop() {
        epoch.incrementAndGet()
        output.silence()
    }

    override fun close() {
        stop()
        worker.cancel()
        requests.cancel()
        audio.cancel()
    }
}

internal interface ClipOutput {
    suspend fun play(clip: VoiceClip, current: () -> Boolean, start: () -> Unit)
    fun silence()
}

/** A cancelled reply must be silent before the service gives the Bluetooth route back to Android. */
private class ClipPlayer(
    private val attributes: AudioAttributes,
    private val outputValid: () -> Boolean,
) : ClipOutput {
    private val lock = Any()
    private var active: AudioTrack? = null

    override fun silence() = synchronized(lock) {
        active?.let { track ->
            runCatching { track.pause() }
            runCatching { track.flush() }
        }
        active = null
    }

    override suspend fun play(clip: VoiceClip, current: () -> Boolean, start: () -> Unit) {
        if (!current()) return
        val rate = clip.rate
        val buffer = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(buffer > 0)
        val track = AudioTrack.Builder().setAudioAttributes(attributes)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(buffer, rate / 4)).build()
        try {
            val samples = clip.samples
            var offset = 0
            val complete = withTimeoutOrNull(clip.durationMs + 4_000L) {
                while (current()) {
                    ensureActive()
                    synchronized(lock) {
                        if (!current()) return@withTimeoutOrNull true
                        check(outputValid())
                        if (offset < samples.size) {
                            val n = track.write(samples, offset, minOf(samples.size - offset, rate / 10),
                                AudioTrack.WRITE_NON_BLOCKING)
                            check(n >= 0)
                            if (offset == 0 && n > 0) {
                                active = track
                                track.play()
                                start()
                            }
                            offset += n
                        } else if (track.playbackHeadPosition >= samples.size) return@withTimeoutOrNull true
                    }
                    delay(12)
                }
                true
            }
            check(complete == true)
        } finally {
            synchronized(lock) {
                if (active === track) active = null
            }
            runCatching { track.pause() }
            runCatching { track.flush() }
            track.release()
        }
    }
}
