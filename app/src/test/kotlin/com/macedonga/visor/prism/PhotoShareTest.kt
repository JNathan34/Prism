// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import java.io.FileNotFoundException
import java.time.Duration
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [35], application = Application::class)
class PhotoShareTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val jpeg = byteArrayOf(-1, -40, 5, 4, 3, 2, -1, -39)

    @After fun discard() { PhotoShare.clear() }

    @Test fun onlyTheCurrentUnexpiredPhotoCanBeShared() {
        val first = PhotoShare.offer(app, jpeg)
        val bytes = requireNotNull(PhotoShare.copy(first))
        bytes.fill(0)
        assertArrayEquals(jpeg, PhotoShare.copy(first))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        val second = PhotoShare.offer(app, jpeg)
        assertNotEquals(first, second)
        assertNull(PhotoShare.copy(first))
        assertNull(PhotoShare.copy(second.buildUpon().appendPath("more").build()))
        assertNull(PhotoShare.copy(second.buildUpon().query("secret").build()))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(62))
        assertArrayEquals(jpeg, PhotoShare.copy(second))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(29))
        assertNull(PhotoShare.copy(second))
        assertNull(PhotoShare.size(second))
    }

    @Test fun manifestAndIntentGrantNoWritingNoPersistenceAndNoPublicAccess() {
        val uri = PhotoShare.offer(app, jpeg)
        val intent = PhotoShare.imageIntent(uri)
        assertEquals("content", uri.scheme)
        assertEquals(app.packageName + ".preview", uri.authority)
        val info = requireNotNull(app.packageManager.resolveContentProvider(requireNotNull(uri.authority), 0))
        assertFalse(info.exported)
        assertTrue(info.grantUriPermissions)
        assertEquals(GlassesPhotoProvider::class.java.name, info.name)
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("image/jpeg", intent.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
        assertEquals(uri, intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java))
        assertEquals(1, intent.clipData?.itemCount)
        assertEquals(uri, intent.clipData?.getItemAt(0)?.uri)
        assertEquals(setOf(Intent.EXTRA_STREAM), intent.extras?.keySet())
        val provider = GlassesPhotoProvider()
        assertEquals("image/jpeg", provider.getType(uri))
        requireNotNull(provider.query(uri, null, null, null, null)).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(2, cursor.columnCount)
            assertEquals(jpeg.size, cursor.getInt(cursor.getColumnIndexOrThrow(OpenableColumns.SIZE)))
            assertEquals("Glasses.jpg", cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)))
        }
        for (mode in listOf("w", "rw", "rwt")) {
            assertTrue(runCatching { provider.openFile(uri, mode) }.exceptionOrNull() is FileNotFoundException)
        }
        GlassesVision.clear(app)
        assertNull(provider.query(uri, null, null, null, null))
        assertNull(provider.getType(uri))
        assertTrue(runCatching { provider.openFile(uri, "r") }.exceptionOrNull() is FileNotFoundException)
    }

    @Test fun malformedAndOverlargeImagesAreRejected() {
        for (bytes in listOf(byteArrayOf(), jpeg.copyOf(5), ByteArray(4_194_305))) {
            assertTrue(runCatching { PhotoShare.offer(app, bytes) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
