// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.LinkState
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import com.meta.wearable.dat.core.types.WearablesError
import com.meta.wearable.dat.mockdevice.MockDeviceKit
import com.meta.wearable.dat.mockdevice.api.GlassesModel
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Android-only JNI and toolkit smoke tests. No real microphone, camera, assistant account or radio required. */
@RunWith(AndroidJUnit4::class)
class AndroidAssistantTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    @Test fun offlineModelsLoadFromInstalledApkAndSpeakInSelectedVoice() {
        val manager = app.getSystemService(AudioManager::class.java)
        val mode = manager.mode
        val audio = VoiceAudio(app, AudioChoice(0, "Phone", false)) { error("Unexpected route loss") }
        try {
            runBlocking { audio.acquire() }
            assertEquals(mode, manager.mode)
            assertEquals(android.media.AudioAttributes.USAGE_ASSISTANT, audio.attributes.usage)
        } finally { audio.release() }
        Log.i("PrismCheck", "Loading installed wake assets")
        WakeEngine(app.assets, name = WakeName.JARVIS).use { engine ->
            engine.arm()
            repeat(10) { assertNull(engine.feed(ShortArray(320))) }
            // Cross the onset gate as well as creating the recognizer.
            val tone = ShortArray(320) { if (it % 36 == 0) 1700 else 0 }
            repeat(5) { assertNull(engine.feed(tone)) }
            engine.pause()
        }
        Log.i("PrismCheck", "Loading installed voice assets")
        PrismSpeech(app.assets).use { engine ->
            val clip = engine.render("Yes.", VoiceStyle(PrismVoice.JASPER))
            assertTrue(clip.durationMs in 120..5000)
            assertTrue(clip.samples.any { it > 512 })
            assertTrue(clip.samples.any { it < -512 })
            Log.i("PrismCheck", "Offline speech rendered " + clip.durationMs + " ms")
        }
        assertEquals(mode, manager.mode)
    }

    @Test fun captureFreshPhotoFromMetaMockGlasses() = runBlocking {
        val kit = MockDeviceKit.getInstance(app)
        kit.enable()
        val file = File(app.cacheDir, "synthetic-glasses.jpg")
        try {
            val setup = Wearables.initialize(app)
            assertTrue(setup.isSuccess || setup.errorOrNull() == WearablesError.ALREADY_INITIALIZED)
            val glasses = kit.pairGlasses(GlassesModel.RAYBAN_META).getOrThrow()
            glasses.powerOn()
            glasses.unfold()
            glasses.don()
            val device = glasses.deviceIdentifier
            withTimeout(30_000) {
                while (device !in Wearables.devices.value ||
                    Wearables.devicesMetadata[device]?.value?.linkState != LinkState.CONNECTED) delay(100)
            }
            Log.i("PrismCheck", "Mock glasses connected")
            kit.permissions.set(Permission.CAMERA, PermissionStatus.Denied)
            assertEquals(PermissionStatus.Denied, Wearables.checkPermissionStatus(Permission.CAMERA).getOrNull())
            kit.permissions.set(Permission.CAMERA, PermissionStatus.Granted)
            assertEquals(PermissionStatus.Granted, Wearables.checkPermissionStatus(Permission.CAMERA).getOrNull())
            val pixels = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
            pixels.eraseColor(Color.BLUE)
            file.outputStream().use { pixels.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            glasses.services.cameraCapture.setCapturedPhoto(Uri.fromFile(file))
            val photo = withTimeout(45_000) { singlePhoto(device) { true } }
            val jpeg = try { requireNotNull(encodeGlassesPhoto(photo)) } finally { photo.fill(0) }
            val result = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
            assertTrue(Color.blue(result.getPixel(result.width / 2, result.height / 2)) > 200)
            assertTrue(Color.red(result.getPixel(result.width / 2, result.height / 2)) < 50)
            jpeg.fill(0)
            Log.i("PrismCheck", "Mock camera returned the selected test scene")
            glasses.doff()
            glasses.fold()
            glasses.powerOff()
        } finally {
            file.delete()
            kit.disable()
            Wearables.reset()
        }
    }
}
