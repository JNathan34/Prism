// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.core.assistant

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

/** Real s0 record framing, clock, queue, WAV and cancellation. Only the platform Opus codec is a stand-in. */
class GlassesEarsTest {
    private val record = byteArrayOf(0, 0, 0, 3, 0xf8.toByte(), 0xff.toByte(), 0xfe.toByte())

    private class Decoder(val level: Short) : OpusDecoder {
        var released = 0
        val times = mutableListOf<Long>()
        override fun decode(packet: ByteArray, ptsUs: Long, onDropped: () -> Unit): List<ShortArray> {
            times += ptsUs
            return listOf(ShortArray(320) { level })
        }
        override fun drain(ptsUs: Long, onPcm: (ShortArray) -> Unit) = Unit
        override fun format(): String? = null
        override fun close() { released++ }
    }

    @Test fun arbitraryPcmIsIgnoredAndFragmentedGlassesPacketsPlayOnceInOrder() = runBlocking {
        val decoder = Decoder(900)
        val finished = CompletableDeferred<Unit>()
        val times = mutableListOf<Long>()
        val words = mutableListOf<String>()
        var now = 1000L
        val errors = mutableListOf<String>()
        val ears = GlassesEars(
            FrameRecognizer { frames, say ->
                frames.collect { times += it.atMs }
                say("What time is it?", 0, 40)
            },
            { text, _, _ -> words += text }, { errors += it }, { finished.complete(Unit) }, true,
            { decoder }, { now },
        )
        ears.start()
        ears.hearPcm(ShortArray(16000) { 2048 })
        assertNull(ears.wav(minMs = 1))
        assertNull(ears.quietMs())
        ears.hear(record.copyOf(5))
        assertTrue(decoder.times.isEmpty())
        ears.hear(record.copyOfRange(5, record.size) + record)
        now += 57
        ears.finish()
        ears.finish()
        ears.hear(record)
        withTimeout(3000) { finished.await() }
        assertEquals(1, decoder.released)
        assertEquals(listOf(0L, 20_000L), decoder.times)
        assertEquals(listOf(0L, 20L), times)
        assertEquals(listOf("What time is it?"), words)
        assertEquals(57L, ears.quietMs())
        val wav = requireNotNull(ears.wav(minMs = 25))
        assertEquals("RIFF", wav.decodeToString(0, 4))
        assertEquals(44 + 640 * 2, wav.size)
        assertNull(ears.wav(minMs = 1))
        assertTrue(errors.toString(), errors.none { it.contains("did not parse") })
    }

    @Test fun anInterruptedRecognitionCannotReportOrRetainThePreviousTurn() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        var delivered = false
        val decoder = Decoder(900)
        val ears = GlassesEars(
            FrameRecognizer { frames, say ->
                try {
                    frames.collect { entered.complete(Unit) }
                } finally {
                    // Even a decoder flushing text after cancellation cannot revive the question.
                    say("old words", 0, 20)
                }
            },
            { _, _, _ -> delivered = true }, {}, { stopped.complete(Unit) }, true,
            { decoder }, { 1000 },
        )
        ears.start()
        ears.hear(record)
        withTimeout(3000) { entered.await() }
        ears.stop()
        ears.hear(record)
        ears.finish()
        withTimeout(3000) { stopped.await() }
        assertNull(ears.wav(minMs = 1))
        assertNull(ears.quietMs())
        assertEquals(1, decoder.released)
        assertFalse(delivered)
    }

    @Test fun corruptTrailingDataAndSilenceNeverBecomeAnAudioRequest() {
        val decoder = Decoder(0)
        val reports = mutableListOf<String>()
        var done = 0
        val ears = GlassesEars(null, { _, _, _ -> error("unexpected words") },
            { reports += it }, { done++ }, true, { decoder }, { 1000 })
        ears.start()
        ears.hear(record + byteArrayOf(0x31, 0x42, 0x53))
        ears.finish()
        assertNull(ears.wav(minMs = 1))
        assertNull(ears.quietMs())
        assertEquals(1, done)
        assertTrue(reports.toString(), reports.any { "did not parse" in it })
        assertFalse(reports.any { "314253" in it })
        assertEquals(1, decoder.released)
    }

    @Test fun noLanguageModelAndNoAudioConsentNeedsNoDecoder() {
        var done = 0
        val ears = GlassesEars(null, { _, _, _ -> fail() }, { fail(it) }, { done++ }, false, { error("decoder") })
        ears.start()
        ears.hear(record)
        ears.hearPcm(ShortArray(16_000) { 64 })
        ears.finish()
        assertEquals(1, done)
        assertNull(ears.wav(minMs = 1))
    }
}
