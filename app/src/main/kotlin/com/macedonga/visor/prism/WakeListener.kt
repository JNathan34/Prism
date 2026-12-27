// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.res.AssetManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal interface WakeInput : AutoCloseable {
    suspend fun awaitReady()
    fun listen(local: Boolean = false, handsFree: Boolean = true)
    fun pause()
    fun feed(pcm: ShortArray)
}

/** Serialize all JNI calls, including disposal. A mute, interrupt or new turn invalidates in-flight work. */
internal class WakeListener(
    scope: CoroutineScope, assets: AssetManager,
    private val heard: (WakeEvent) -> Unit, private val failure: () -> Unit,
    private val name: WakeName = WakeName.META,
) : WakeInput {
    private class Gate(val open: Boolean, val local: Boolean = false, val handsFree: Boolean = true)
    private data class Frame(val gate: Gate, val samples: ShortArray?)
    private val frames = Channel<Frame>(125)
    private val ready = CompletableDeferred<Boolean>()
    @Volatile private var gate = Gate(false)
    private val worker = scope.launch(Dispatchers.Default) {
        try {
            WakeEngine(assets, name = name).use { engine ->
                ready.complete(true)
                var applied: Gate? = null
                for ((key, samples) in frames) {
                    if (gate !== key) continue
                    if (applied !== key) {
                        if (key.open) engine.arm(key.local, key.handsFree) else engine.pause()
                        applied = key
                    }
                    if (!key.open || samples == null) continue
                    val event = engine.feed(samples) ?: continue
                    withContext(Dispatchers.Main.immediate) {
                        if (gate === key) heard(event)
                    }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: LinkageError) {
            withContext(Dispatchers.Main.immediate) { failure() }
        } catch (_: Exception) {
            withContext(Dispatchers.Main.immediate) { failure() }
        } finally {
            ready.complete(false)
        }
    }

    override suspend fun awaitReady() = check(ready.await()) { "Offline speech couldn’t start." }

    override fun listen(local: Boolean, handsFree: Boolean) = change(Gate(true, local, handsFree))
    override fun pause() = change(Gate(false))

    private fun change(next: Gate) {
        gate = next
        if (frames.trySend(Frame(next, null)).isFailure && worker.isActive) failure()
    }

    override fun feed(pcm: ShortArray) {
        val key = gate
        if (key.open && frames.trySend(Frame(key, pcm)).isFailure && worker.isActive) failure()
    }

    override fun close() {
        gate = Gate(false)
        frames.cancel()
        worker.cancel()
    }
}
