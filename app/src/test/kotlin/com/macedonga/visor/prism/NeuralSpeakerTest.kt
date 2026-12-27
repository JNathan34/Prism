// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.app.Application
import android.media.AudioAttributes
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NeuralSpeakerTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private fun clip() = VoiceClip(ShortArray(100), 44_100)

    @Test fun synthRunsAheadWhilePlaybackIsSerialAndKeepsVoiceAndOrder() = runBlocking {
        val events = CopyOnWriteArrayList<String>()
        val playing = AtomicBoolean()
        val secondRendered = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
        val output = object : ClipOutput {
            override suspend fun play(clip: VoiceClip, current: () -> Boolean, start: () -> Unit) {
                assertTrue(playing.compareAndSet(false, true))
                start()
                secondRendered.await()
                playing.set(false)
            }
            override fun silence() = Unit
        }
        val speaker = NeuralSpeaker(this, app, AudioAttributes.Builder().build(), { true },
            { events.add("start-" + it) }, { events.add("done-" + it); if (it == "2") done.complete(Unit) },
            { done.completeExceptionally(IllegalStateException("speech failed")) }, output) { run ->
            run { text, style ->
                if (text == "second") {
                    assertEquals(PrismVoice.JASPER, style.voice)
                    secondRendered.complete(Unit)
                }
                clip()
            }
        }
        try {
            assertTrue(speaker.speak("1", "first", VoiceStyle()))
            assertTrue(speaker.speak("2", "second", VoiceStyle(PrismVoice.JASPER)))
            withTimeout(4_000) { done.await() }
            assertEquals(listOf("start-1", "done-1", "start-2", "done-2"), events.toList())
        } finally { speaker.close() }
    }

    @Test fun cutDiscardsQueuedSpeechAndAllLateCallbacksBeforeTheNextTurn() = runBlocking {
        val events = CopyOnWriteArrayList<String>()
        val speaking = CompletableDeferred<Unit>()
        val blocked = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        val muted = AtomicInteger()
        val output = object : ClipOutput {
            override suspend fun play(clip: VoiceClip, current: () -> Boolean, start: () -> Unit) {
                start()
                speaking.complete(Unit)
                blocked.await()
            }
            override fun silence() { muted.incrementAndGet() }
        }
        val speaker = NeuralSpeaker(this, app, AudioAttributes.Builder().build(), { true },
            { events.add("start-" + it) }, { events.add("done-" + it); if (it == "new") finished.complete(Unit) },
            { finished.completeExceptionally(IllegalStateException("speech failed")) }, output) { run ->
            run { _, _ -> clip() }
        }
        try {
            assertTrue(speaker.speak("old", "one", VoiceStyle()))
            assertTrue(speaker.speak("queued", "two", VoiceStyle()))
            withTimeout(4_000) { speaking.await() }
            speaker.stop()
            assertEquals(1, muted.get())
            speaker.speak("new", "three", VoiceStyle())
            blocked.complete(Unit)
            withTimeout(4_000) { finished.await() }
            assertEquals(listOf("start-old", "start-new", "done-new"), events.toList())
        } finally { speaker.close() }
        assertFalse(speaker.speak("late", "four", VoiceStyle()))
    }

    @Test fun disconnectDuringInferenceNeverStartsPlayback() = runBlocking {
        val rendering = CompletableDeferred<Unit>()
        val blocked = CompletableDeferred<Unit>()
        val plays = AtomicInteger()
        val muted = AtomicInteger()
        val output = object : ClipOutput {
            override suspend fun play(clip: VoiceClip, current: () -> Boolean, start: () -> Unit) { plays.incrementAndGet() }
            override fun silence() { muted.incrementAndGet() }
        }
        val speaker = NeuralSpeaker(this, app, AudioAttributes.Builder().build(), { true },
            { fail("late start") }, { fail("late finish") }, { fail("late error") }, output) { run ->
            run { _, _ ->
                rendering.complete(Unit)
                blocked.await()
                clip()
            }
        }
        try {
            assertTrue(speaker.speak("old", "one", VoiceStyle()))
            withTimeout(4_000) { rendering.await() }
        } finally { speaker.close() }
        blocked.complete(Unit)
        assertTrue(muted.get() > 0)
        assertEquals(0, plays.get())
    }
}
