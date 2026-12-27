// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.ExifInterface
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.macedonga.visor.VisorApp
import com.macedonga.visor.core.assistant.toModelJpeg
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import com.meta.wearable.dat.mockdevice.MockDeviceKit
import java.io.ByteArrayInputStream
import java.io.File
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [35], application = VisorApp::class)
class GlassesVisionTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val headset = HeadsetPreference(app)
    private val camera = GlassesVision(app, headset)
    private val pair = SavedHeadset("AA:BB:CC:11:22:33", "Wayfarer")

    @Test fun absentCompanionOrOldHeadsetCannotCapture() {
        assertFalse(camera.installed())
        assertFalse(camera.initialize())
        assertFalse(app.checkSelfPermission(Manifest.permission.CAMERA) == 0)
        headset.save(pair.address, pair.name)
        app.getSharedPreferences("prism_glasses_camera", Context.MODE_PRIVATE).edit()
            .putString("device", pair.address).putString("camera", "cam-a").commit()
        val stored = GlassesVision(app, headset)
        assertNotNull(stored.approvedFor(pair))
        assertEquals(PhotoRecipient.CHATGPT, stored.approvedFor(pair)?.recipient)
        assertNull(stored.approvedFor(pair.copy(address = "AA:BB:CC:44:55:66")))
        val source = AudioChoice(11, pair.name, true, pair.address)
        runBlocking {
            val problem = runCatching { stored.lens.take(source.copy(bluetooth = false), PhotoRecipient.CHATGPT) { true } }.exceptionOrNull()
            assertEquals(CAMERA_SETUP, (problem as CameraProblem).spoken)
        }
        headset.save("AA:BB:CC:44:55:66", pair.name)
        headset.save(pair.address, pair.name)
        assertNull(stored.approvedFor(pair))
        assertNull(GlassesVision(app, headset).approvedFor(pair))
    }

    @Test fun cameraApprovalNeverFollowsTheUserToANewRecipientOrAnUnknownMode() {
        headset.save(pair.address, pair.name)
        val prefs = app.getSharedPreferences("prism_glasses_camera", Context.MODE_PRIVATE)
        prefs.edit().putString("device", pair.address).putString("camera", "cam-a").commit()
        val src = AudioChoice(11, pair.name, true, pair.address)
        for (old in listOf(null, "GEMINI", "PREVIEW", "UNKNOWN")) {
            if (old != null) prefs.edit().putString("recipient", old).commit()
            val stored = GlassesVision(app, headset)
            val permitted = if (old == null) PhotoRecipient.CHATGPT else PhotoRecipient.entries.find { it.name == old }
            assertEquals(permitted, stored.approvedFor(pair)?.recipient)
            for (target in PhotoRecipient.entries.filter { it != permitted }) {
                var started = false
                val problem = runBlocking {
                    runCatching { stored.lens.take(src, target) { started = true; true } }.exceptionOrNull()
                }
                assertTrue(problem is CameraProblem)
                assertFalse(started)
            }
        }
        assertTrue(PhotoRecipient.PREVIEW.allowedIn(Route.PHONE_GEMINI))
        assertFalse(PhotoRecipient.GEMINI.allowedIn(Route.PHONE_GEMINI))
        assertTrue(PhotoRecipient.GEMINI.allowedIn(Route.COMPANION))
        assertFalse(PhotoRecipient.PREVIEW.allowedIn(Route.COMPANION))
        assertFalse(PhotoRecipient.entries.any { it.allowedIn(Route.META) || it.allowedIn(Route.DIRECT) })
    }

    @Test fun neverRotateOrChangeSdkOwnedPixelsAndLimitJpegSize() {
        val src = Bitmap.createBitmap(2000, 1000, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(54, 88, 140))
        val jpeg = requireNotNull(toModelJpeg(src))
        assertFalse(src.isRecycled)
        assertEquals(2000, src.width)
        val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        assertEquals(1568, decoded.width)
        assertEquals(784, decoded.height)
        assertEquals(0xff.toByte(), jpeg.first())
        assertEquals(0xd9.toByte(), jpeg.last())
        val original = jpeg.copyOf()
        val out = requireNotNull(encodeGlassesPhoto(jpeg))
        assertArrayEquals(original, jpeg)
        assertEquals(1568, BitmapFactory.decodeByteArray(out, 0, out.size).width)
        assertNull(encodeGlassesPhoto(ByteArray(100)))
        assertNull(encodeGlassesPhoto(ByteArray(2)))
    }

    @Test fun orientationAppliedAndMetadataStrippedInMemory() {
        val file = File(app.cacheDir, "fixture.jpg")
        val src = Bitmap.createBitmap(320, 160, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(100, 10, 100))
        file.outputStream().use { src.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        try {
            ExifInterface(file.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                setAttribute(ExifInterface.TAG_MAKE, "Test device")
                saveAttributes()
            }
            val jpeg = requireNotNull(encodeGlassesPhoto(file.readBytes()))
            val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
            assertEquals(160, decoded.width)
            assertEquals(320, decoded.height)
            assertNull(ExifInterface(ByteArrayInputStream(jpeg)).getAttribute(ExifInterface.TAG_MAKE))
        } finally {
            file.delete()
        }
    }

    /** Keep the Android main looper progressing while SDK state flows finish their transitions. */
    private fun foreground(work: suspend () -> Unit) {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val result = scope.async { withTimeout(20_000L) { work() } }
            val main = shadowOf(Looper.getMainLooper())
            val end = System.nanoTime() + 24_000_000_000L
            while (result.isActive && System.nanoTime() < end) {
                main.idleFor(Duration.ofMillis(20))
                Thread.sleep(8)
            }
            assertTrue("Camera operation did not end", result.isCompleted)
            runBlocking { result.await() }
        } finally {
            scope.cancel()
        }
    }

    @Test fun officialMockChecksRegistrationAndPermissionBeforeDeviceDiscovery() {
        val meta = PackageInfo().apply {
            packageName = "com.facebook.stella"
            applicationInfo = ApplicationInfo().apply { packageName = "com.facebook.stella"; enabled = true }
        }
        shadowOf(app.packageManager).installPackage(meta)
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        shadowOf(app.getSystemService(BluetoothManager::class.java).adapter).setState(BluetoothAdapter.STATE_ON)
        val info = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()
        ReflectionHelpers.setField(ReflectionHelpers.getField<Any>(info, "mPort"), "mAddress", pair.address)
        shadowOf(app.getSystemService(AudioManager::class.java)).setOutputDevices(listOf(info))
        app.getSharedPreferences("prism_routing", Context.MODE_PRIVATE).edit().putString("route", "COMPANION").commit()
        headset.save(pair.address, pair.name)
        val source = requireNotNull(pair.audio(audioChoices(app)))
        assertTrue(camera.installed())
        val kit = MockDeviceKit.getInstance(app)
        kit.enable()
        try {
            assertTrue(camera.initialize())
            foreground {
                kit.permissions.set(Permission.CAMERA, PermissionStatus.Denied)
                assertEquals(CameraAccess.OFFLINE, camera.access())
                val selected = CameraDevice("unpaired", pair.name, true)
                assertFalse(camera.approve(pair, selected, PhotoRecipient.CHATGPT))
                kit.permissions.set(Permission.CAMERA, PermissionStatus.Granted)
                // A permission preset is not proof that a camera exists.
                assertEquals(CameraAccess.OFFLINE, camera.access())
                assertFalse(camera.approve(pair, selected, PhotoRecipient.CHATGPT))
                assertTrue(camera.devices().isEmpty())
                assertNull(camera.approvedFor(pair))
                val failure = runCatching { camera.lens.take(source, PhotoRecipient.CHATGPT) { true } }.exceptionOrNull()
                assertEquals(CAMERA_SETUP, (failure as CameraProblem).spoken)
            }
        } finally {
            kit.disable()
            Wearables.reset()
        }
    }
}
