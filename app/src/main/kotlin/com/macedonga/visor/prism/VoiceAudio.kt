// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class AudioChoice(
    val id: Int, val name: String, val bluetooth: Boolean, val identity: String? = null,
    val viaProfile: Boolean = false,
)

internal fun requestedDevice(devices: List<AudioChoice>, requested: AudioChoice?, id: Int) =
    devices.singleOrNull { it.id == id && it == requested }

internal fun headsetIdentity(address: String?): String? = address?.uppercase()?.takeIf {
    android.bluetooth.BluetoothAdapter.checkBluetoothAddress(it) &&
        it != "02:00:00:00:00:00" && it != "00:00:00:00:00:00"
}

internal fun AudioDeviceInfo.mediaHeadset() = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
    type == AudioDeviceInfo.TYPE_BLE_HEADSET

fun audioChoices(context: Context): List<AudioChoice> {
    val devices = runCatching {
        context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
    }.getOrDefault(emptyList())
    return mediaChoices(devices) { context.classicEndpoint() } + AudioChoice(0, "Phone", false)
}

internal fun mediaChoices(devices: List<AudioDeviceInfo>, profile: () -> MediaEndpoint?): List<AudioChoice> {
    val ports = devices.filter { it.mediaHeadset() }
    return ports.map { port ->
        val id = headsetIdentity(runCatching { port.address }.getOrNull())
        val endpoint = if (id == null && ports.size == 1 && port.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            profile() else null
        val title = endpoint?.name?.takeIf(String::isNotBlank) ?: port.productName.toString().ifBlank { "Bluetooth headset" }
        AudioChoice(port.id, title, true, id ?: endpoint?.address, viaProfile = endpoint != null)
    }
}

internal val speechAudio by lazy {
    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
}

internal interface SessionAudio {
    val attributes: AudioAttributes
    val playback: MediaPlayback? get() = null
    fun outputValid(): Boolean = true
    suspend fun acquire()
    suspend fun capture(samples: (ShortArray, Int) -> Unit)
    fun release()
}

/** The saved media port controls the lifetime of the phone mic. No communication route or focus at idle. */
internal class VoiceAudio(private val context: Context, private val source: AudioChoice, private val lost: () -> Unit) : SessionAudio {
    private val manager = context.getSystemService(AudioManager::class.java)
    @Volatile private var routed = false
    @Volatile private var silenced = false
    private val recordingState = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            if (!routed || configs.none { it.isClientSilenced }) return
            silenced = true
            lost()
        }
    }
    private val captureLock = Any()
    private var released = false
    private var recording: AudioRecord? = null
    private val listener = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            if (routed && source.bluetooth && removedDevices.any { it.id == source.id }) {
                routed = false
                lost()
            }
        }
    }
    private val mode = AudioManager.OnModeChangedListener {
        if (routed && it != AudioManager.MODE_NORMAL) {
            routed = false
            lost()
        }
    }

    override val attributes get() = speechAudio
    override val playback = MediaPlayback(context, source)
    override fun outputValid() = routed && !silenced

    override suspend fun acquire() {
        check(manager.mode == AudioManager.MODE_NORMAL) { "Finish the current call first." }
        check(!source.bluetooth || source in audioChoices(context)) { "Connect your glasses for media audio." }
        manager.registerAudioDeviceCallback(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        manager.addOnModeChangedListener(context.mainExecutor, mode)
        routed = true
    }

    private fun correct(input: AudioDeviceInfo?) = input?.type == AudioDeviceInfo.TYPE_BUILTIN_MIC

    @SuppressLint("MissingPermission")
    override suspend fun capture(samples: (ShortArray, Int) -> Unit) = withContext(Dispatchers.IO) {
        val size = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(size > 0) { "This microphone can’t record at 16 kHz." }
        val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(size * 2, 6400))
        var echo: AcousticEchoCanceler? = null
        try {
            check(mic.state == AudioRecord.STATE_INITIALIZED) { "Microphone unavailable." }
            manager.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull(::correct)?.let(mic::setPreferredDevice)
            if (AcousticEchoCanceler.isAvailable()) echo = runCatching {
                AcousticEchoCanceler.create(mic.audioSessionId)?.also { it.enabled = true }
            }.getOrNull()
            currentCoroutineContext().ensureActive()
            mic.registerAudioRecordingCallback(context.mainExecutor, recordingState)
            synchronized(captureLock) {
                check(!released) { "Audio session ended." }
                mic.startRecording()
                recording = mic
            }
            val end = SystemClock.elapsedRealtime() + 4500
            var opened = false
            var checkProfileAt = 0L
            while (currentCoroutineContext().isActive) {
                val before = mic.routedDevice
                val block = ShortArray(320) // 20 ms
                val n = mic.read(block, 0, block.size)
                check(n >= 0) { "The microphone stopped." }
                check(!silenced) { "Another app needs the microphone." }
                if (source.bluetooth && SystemClock.elapsedRealtime() >= checkProfileAt) {
                    check(outputValid() && source in audioChoices(context)) { "Glasses media disconnected." }
                    checkProfileAt = SystemClock.elapsedRealtime() + 700
                }
                if (!correct(before) || !correct(mic.routedDevice) || n == 0) {
                    check(!opened && SystemClock.elapsedRealtime() < end) { "The phone microphone isn’t available. End other recordings and try again." }
                    continue
                }
                currentCoroutineContext().ensureActive()
                if (!opened) check(mic.activeRecordingConfiguration?.isClientSilenced != true) {
                    "Another app needs the microphone."
                }
                opened = true
                var peak = 0
                for (i in 0 until n) peak = maxOf(peak, abs(block[i].toInt()))
                samples(if (n == block.size) block else block.copyOf(n), peak)
            }
        } finally {
            synchronized(captureLock) {
                if (recording === mic) {
                    recording = null
                    runCatching { mic.stop() }
                }
            }
            runCatching { mic.unregisterAudioRecordingCallback(recordingState) }
            echo?.release()
            mic.release()
        }
    }

    override fun release() {
        routed = false
        // Stop even a blocked AudioRecord.read on disconnect. The capture
        // worker owns the final release. An acquisition still in progress cannot start afterwards.
        synchronized(captureLock) {
            released = true
            recording?.let { runCatching { it.stop() } }
            recording = null
        }
        runCatching { manager.unregisterAudioDeviceCallback(listener) }
        runCatching { manager.removeOnModeChangedListener(mode) }
    }
}

/** A single blocking writer keeps the network thread free. Barge-in invalidates every queued packet. */
internal class LiveSpeaker(scope: CoroutineScope, private val playback: MediaPlayback?, private val started: () -> Unit, private val fail: () -> Unit) {
    private data class Packet(val epoch: Long, val samples: ShortArray, val rate: Int)
    private val queue = Channel<Packet>(96)
    private val generation = AtomicLong()
    private val until = AtomicLong()
    @Volatile private var track: AudioTrack? = null
    private var lease: MediaPlayback.Lease? = null
    val playing: Boolean get() = SystemClock.elapsedRealtime() < until.get()

    private val writer = scope.launch(Dispatchers.IO) {
        try {
            while (isActive) {
                // Live is explicitly started by the wearer. Even then, release media focus in
                // the pauses, without cutting off speech which is still queued in AudioTrack.
                val p = if (lease == null) queue.receiveCatching().getOrNull() ?: break
                else withTimeoutOrNull((until.get() - SystemClock.elapsedRealtime()).coerceAtLeast(0) + 200L) {
                    queue.receiveCatching().getOrNull()
                }
                if (p == null) {
                    lease?.close()
                    lease = null
                    track?.release()
                    track = null
                    continue
                }
                if (generation.get() != p.epoch) continue
                val old = track
                val player = if (old == null || old.sampleRate != p.rate) {
                    lease?.close()
                    lease = null
                    old?.release()
                    val min = AudioTrack.getMinBufferSize(p.rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    AudioTrack.Builder().setAudioAttributes(speechAudio)
                        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(p.rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(min, p.rate / 5)).build()
                        .also { track = it }
                } else old
                if (p.epoch != generation.get()) continue
                if (player.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    if (playback == null) player.play()
                    else {
                        lease?.close()
                        player.setVolume(1f)
                        lease = playback.Lease(player)
                        lease?.start()
                    }
                }
                if (generation.get() != p.epoch) {
                    player.pause()
                    player.flush()
                    continue
                }
                val now = SystemClock.elapsedRealtime()
                if (!playing) started()
                until.set(maxOf(now, until.get()) + p.samples.size * 1000L / p.rate)
                var offset = 0
                while (offset < p.samples.size && isActive && p.epoch == generation.get()) {
                    check(lease?.valid() != false)
                    val n = player.write(p.samples, offset, minOf(p.samples.size - offset, p.rate / 10),
                        AudioTrack.WRITE_NON_BLOCKING)
                    if (n == 0) {
                        kotlinx.coroutines.delay(8)
                        continue
                    }
                    if (n <= 0) {
                        if (p.epoch == generation.get()) error("Audio output failed")
                        break
                    }
                    offset += n
                }
            }
        } catch (_: Exception) {
            if (isActive) fail()
        } finally {
            lease?.close()
            track?.release()
            track = null
        }
    }

    fun play(samples: ShortArray, rate: Int) {
        if (!queue.trySend(Packet(generation.get(), samples, rate)).isSuccess && writer.isActive) fail()
    }

    fun cut() {
        generation.incrementAndGet()
        until.set(0)
        track?.let { runCatching { it.pause(); it.flush() } }
    }

    fun close() {
        cut()
        queue.close()
        writer.cancel()
    }
}
