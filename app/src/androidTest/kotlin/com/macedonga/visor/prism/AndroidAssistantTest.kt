// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.macedonga.visor.core.assistant.*
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a phone with no account, audio permission, Bluetooth route or network. */
@RunWith(AndroidJUnit4::class)
class AndroidAssistantTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    @Test fun installedManifestDoesNotAllowPhoneAudioOrPhoneCamera() {
        @Suppress("DEPRECATION")
        val manifest = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        val requested = manifest.requestedPermissions.orEmpty().toSet()
        for (permission in listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.MODIFY_AUDIO_SETTINGS,
            Manifest.permission.FOREGROUND_SERVICE_MICROPHONE, Manifest.permission.CAMERA)) {
            assertFalse(permission, permission in requested)
        }
    }

    @Test fun selectedEnglishVoiceThroughActualOpusCodecAndRecognizerDoesNotTouchAudioRouting() = runBlocking {
        val manager = app.getSystemService(AudioManager::class.java)
        val before = manager.mode to manager.communicationDevice?.id
        val prefs = app.getSharedPreferences("prism_instrumentation", Context.MODE_PRIVATE)
        val config = AssistantConfigStore(prefs)
        val encoder = Voice(app)
        // A system voice must never make this test pass in place of the bundled neural voice.
        val packetsOnly = object : SpeechOut by encoder {
            override suspend fun speak(text: String, locale: Locale): List<OpusPacket> = error("Voice fallback")
        }
        val hears = FrameEnglish(app.assets)
        val frames = FrameEars(hears)
        assertFalse(frames.supportsHeadsetTake)
        assertNull(frames.headsetTake(null, 100, {}, {}))
        val decoder = frames.opusDecoder()
        try {
            val packets = withTimeout(30_000) {
                FrameVoice(app, config, packetsOnly).speak("What am I looking at?", Locale.US)
            }
            assertTrue(packets.size > 12)
            val actual = mutableListOf<String>()
            val output = mutableListOf<ShortArray>()
            var clock = 0L
            for (packet in packets) {
                assertTrue(packet.data.isNotEmpty())
                output += decoder.decode(packet.data, clock)
                clock += packet.durationUs
            }
            decoder.drain(clock) { output += it }
            assertTrue(output.sumOf { it.size } > 4800)
            hears.transcribe(flow {
                emit(FrameAudio(ShortArray(4800), 0))
                var samples = 4800L
                for (pcm in output) {
                    emit(FrameAudio(pcm, samples / 16))
                    samples += pcm.size
                }
            }) { text, _, _ -> actual += text.lowercase() }
            assertTrue(actual.toString(), "looking at" in actual.joinToString(" "))
            assertEquals(before, manager.mode to manager.communicationDevice?.id)
        } finally {
            decoder.close()
            encoder.close()
            prefs.edit().clear().apply()
        }
    }
}
