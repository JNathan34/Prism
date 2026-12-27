// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

internal const val MEDIA_RETRY = "Couldn’t play the reply. Check Samsung’s Media output and Media volume."
internal class PlaybackIssue(val explanation: String) : Exception(explanation)

/** Throwaway playback lease. Merely arming the assistant never takes focus from another app. */
internal class MediaPlayback(private val context: Context, private val target: AudioChoice) {
    private val manager = context.getSystemService(AudioManager::class.java)

    internal fun output(): AudioDeviceInfo? {
        val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        if (!target.bluetooth) return outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        if (target !in mediaChoices(outputs.toList()) { context.classicEndpoint() }) return null
        return outputs.singleOrNull { it.mediaHeadset() && it.id == target.id }
    }

    inner class Lease(private val track: AudioTrack) : AutoCloseable {
        @Volatile private var closed = false
        @Volatile private var confirmed = false
        @Volatile private var device: AudioDeviceInfo? = null
        private var held = false
        private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(track.audioAttributes)
            .setOnAudioFocusChangeListener { if (it < 0) silence() }
            .build()
        private val listener = AudioRouting.OnRoutingChangedListener {
            if (confirmed && !closed && !matches()) silence()
        }

        private fun silence() {
            closed = true
            runCatching { track.setVolume(0f) }
            runCatching { track.pause() }
        }

        private fun matches(): Boolean {
            val wanted = device ?: return false
            val actual = if (Build.VERSION.SDK_INT >= 36) track.routedDevices else listOfNotNull(track.routedDevice)
            return actual.singleOrNull()?.let { route ->
                route.id == wanted.id && route.type == wanted.type &&
                    (!target.bluetooth || headsetIdentity(route.address)?.let { it == target.identity } != false)
            } == true
        }

        /** Android only reports the actual output on a playing track. Route silence first. */
        suspend fun start(): Int {
            val sink = output() ?: throw PlaybackIssue("Glasses disconnected. Check Bluetooth media audio.")
            device = sink
            if (closed || manager.mode != AudioManager.MODE_NORMAL) throw PlaybackIssue("Waiting for the call to finish.")
            if (!track.setPreferredDevice(sink)) throw PlaybackIssue("Select your glasses in Samsung’s Media output.")
            track.addOnRoutingChangedListener(listener, Handler(Looper.getMainLooper()))
            held = manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!held || closed) throw PlaybackIssue("Another app has audio focus. Finish its playback and try again.")
            val silence = ShortArray(minOf(track.bufferSizeInFrames, track.sampleRate / 16).coerceAtLeast(1))
            // A streaming track can otherwise wait for a full hardware buffer before it
            // opens the route, while the writer is itself waiting for that confirmation.
            track.setStartThresholdInFrames(silence.size)
            val written = track.write(silence, 0, silence.size, AudioTrack.WRITE_NON_BLOCKING)
            check(written > 0)
            track.play()
            if (withTimeoutOrNull(1400) {
                while (!closed && !matches()) delay(16)
                !closed && output()?.id == sink.id
            } != true) throw PlaybackIssue(if (target.bluetooth) "Select your glasses in Samsung’s Media output."
                else "Select the phone speaker in Samsung’s Media output.")
            confirmed = true
            check(valid())
            return written
        }

        fun valid() = confirmed && !closed && matches()

        override fun close() {
            confirmed = false
            silence()
            runCatching { track.removeOnRoutingChangedListener(listener) }
            if (held) runCatching { manager.abandonAudioFocusRequest(focus) }
            held = false
        }
    }
}
