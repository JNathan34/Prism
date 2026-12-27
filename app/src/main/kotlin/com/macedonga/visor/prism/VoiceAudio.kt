// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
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
import kotlinx.coroutines.delay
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

private fun AudioDeviceInfo.headset() = type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
    type == AudioDeviceInfo.TYPE_BLE_HEADSET

fun audioChoices(context: Context): List<AudioChoice> {
    val devices = runCatching { context.getSystemService(AudioManager::class.java).availableCommunicationDevices }
        .getOrDefault(emptyList())
    return callChoices(devices) { context.classicEndpoint() } + AudioChoice(0, "Phone", false)
}

internal fun callChoices(devices: List<AudioDeviceInfo>, profile: () -> CallEndpoint?): List<AudioChoice> {
    val ports = devices.filter { it.headset() }
    return ports.map { port ->
        val id = headsetIdentity(runCatching { port.address }.getOrNull())
        val endpoint = if (id == null && ports.size == 1 && port.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
            profile() else null
        val title = endpoint?.name?.takeIf(String::isNotBlank) ?: port.productName.toString().ifBlank { "Bluetooth headset" }
        AudioChoice(port.id, title, true, id ?: endpoint?.address, viaProfile = endpoint != null)
    }
}

private val speechAudio by lazy {
    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
}

internal interface SessionAudio {
    val attributes: AudioAttributes
    fun outputValid(): Boolean = true
    suspend fun acquire()
    suspend fun capture(samples: (ShortArray, Int) -> Unit)
    fun release()
}

/** Hold one route for the entire call. A vanished headset is a stop, never a switch to the speaker. */
internal class VoiceAudio(private val context: Context, private val source: AudioChoice, lost: () -> Unit) : SessionAudio {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(speechAudio).setOnAudioFocusChangeListener { if (it < 0) lost() }.build()
    private var acquired = false
    @Volatile private var routed = false
    @Volatile private var silenced = false
    private val recordingState = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            // This is registered on our own AudioRecord. An assistant or a call may take priority
            // without changing the route. Recover through the usual idle and retry policy.
            if (!routed || configs.none { it.isClientSilenced }) return
            silenced = true
            lost()
        }
    }
    private var oldMode: Int? = null
    private var selected: AudioDeviceInfo? = null
    private val captureLock = Any()
    private var released = false
    private var recording: AudioRecord? = null
    private val listener = AudioManager.OnCommunicationDeviceChangedListener { device ->
        if (routed && device?.id != selected?.id) lost()
    }
    override val attributes get() = speechAudio
    override fun outputValid() = routed && !silenced && manager.communicationDevice?.id == selected?.id

    override suspend fun acquire() {
        check(manager.mode == AudioManager.MODE_NORMAL) { "Finish the current call or voice session first." }
        val available = manager.availableCommunicationDevices
        check(!source.bluetooth || source.identity != null || available.count { it.headset() } == 1) {
            "Disconnect other Bluetooth headsets so Prism can verify the glasses microphone."
        }
        if (source.viaProfile) {
            check(available.count { it.headset() } == 1 && source.matchesProfile(context.classicEndpoint(), requireAudio = false)) {
                "The active call headset changed."
            }
        }
        val device = available.firstOrNull {
            if (source.bluetooth) it.headset() && it.id == source.id &&
                (source.identity == null || source.identity == headsetIdentity(it.address) ||
                    (source.viaProfile && it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && headsetIdentity(it.address) == null))
            else it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        } ?: error("The selected audio device is unavailable.")
        selected = device
        acquired = manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        check(acquired) { "Another app needs the microphone." }
        oldMode = manager.mode
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        manager.addOnCommunicationDeviceChangedListener(context.mainExecutor, listener)
        check(manager.setCommunicationDevice(device)) { "Couldn’t open the selected audio route." }
        val connected = withTimeoutOrNull(5500) {
            while (manager.communicationDevice?.id != device.id ||
                (source.viaProfile && !source.matchesProfile(context.classicEndpoint(), requireAudio = true))) delay(75)
            true
        }
        check(connected == true) { "Audio didn’t connect. Check Bluetooth and try again." }
        routed = true
    }

    private fun correct(input: AudioDeviceInfo?): Boolean {
        if (input == null) return false
        if (!source.bluetooth) return input.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
        val target = selected ?: return false
        if (!input.headset()) return false
        val targetAddress = source.identity ?: headsetIdentity(target.address)
        val actualAddress = headsetIdentity(input.address)
        if (targetAddress != null && actualAddress != null) return targetAddress == actualAddress
        // A redacted HFP route is verified in acquire, rechecked during capture and invalidated
        // immediately by the communication-device callback. Avoid two Binder calls per 20 ms frame.
        if (source.viaProfile) return routed && input.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        return manager.communicationDevice?.id == target.id &&
            manager.availableCommunicationDevices.count { it.headset() } == 1
    }

    @SuppressLint("MissingPermission")
    override suspend fun capture(samples: (ShortArray, Int) -> Unit) = withContext(Dispatchers.IO) {
        val size = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(size > 0) { "This microphone can’t record at 16 kHz." }
        val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO,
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
                if (source.viaProfile && SystemClock.elapsedRealtime() >= checkProfileAt) {
                    check(outputValid() && manager.availableCommunicationDevices.count { it.headset() } == 1 &&
                        source.matchesProfile(context.classicEndpoint(), requireAudio = true)) {
                        "Lost the selected call headset."
                    }
                    checkProfileAt = SystemClock.elapsedRealtime() + 300
                }
                if (!correct(before) || !correct(mic.routedDevice) || n == 0) {
                    check(!opened && SystemClock.elapsedRealtime() < end) { "Lost the selected microphone. Reconnect and try again." }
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
        // Stop even a blocked AudioRecord.read before clearing the headset route. The capture
        // worker owns the final release. An acquisition still in progress cannot start afterwards.
        synchronized(captureLock) {
            released = true
            recording?.let { runCatching { it.stop() } }
            recording = null
        }
        runCatching { manager.removeOnCommunicationDeviceChangedListener(listener) }
        if (oldMode != null) {
            runCatching { manager.clearCommunicationDevice() }
            runCatching { manager.mode = oldMode!! }
        }
        if (acquired) runCatching { manager.abandonAudioFocusRequest(focus) }
    }
}

/** A single blocking writer keeps the network thread free. Barge-in invalidates every queued packet. */
internal class LiveSpeaker(scope: CoroutineScope, private val started: () -> Unit, private val fail: () -> Unit) {
    private data class Packet(val epoch: Long, val samples: ShortArray, val rate: Int)
    private val queue = Channel<Packet>(96)
    private val generation = AtomicLong()
    private val until = AtomicLong()
    @Volatile private var track: AudioTrack? = null
    val playing: Boolean get() = SystemClock.elapsedRealtime() < until.get()

    private val writer = scope.launch(Dispatchers.IO) {
        try {
            for (p in queue) {
                if (generation.get() != p.epoch) continue
                val old = track
                val player = if (old == null || old.sampleRate != p.rate) {
                    old?.release()
                    val min = AudioTrack.getMinBufferSize(p.rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    AudioTrack.Builder().setAudioAttributes(speechAudio)
                        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(p.rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(min, p.rate / 5)).build()
                        .also { track = it }
                } else old
                if (p.epoch != generation.get()) continue
                if (player.playState != AudioTrack.PLAYSTATE_PLAYING) player.play()
                val now = SystemClock.elapsedRealtime()
                if (!playing) started()
                until.set(maxOf(now, until.get()) + p.samples.size * 1000L / p.rate)
                var offset = 0
                while (offset < p.samples.size && isActive && p.epoch == generation.get()) {
                    val n = player.write(p.samples, offset, p.samples.size - offset)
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
