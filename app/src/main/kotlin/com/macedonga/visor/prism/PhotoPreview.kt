// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.macedonga.visor.ui.VisorIcons as Icons
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One user-initiated share at a time. No file, directory, camera permission or persistent grant. */
internal object PhotoShare {
    private const val LIFETIME = 90_000L
    private data class Transfer(val uri: Uri, val expires: Long, val jpeg: ByteArray)
    private var item: Transfer? = null

    @Synchronized fun clear(uri: Uri? = null) {
        val current = item ?: return
        if (uri != null && current.uri != uri) return
        item = null
        current.jpeg.fill(0)
    }

    @Synchronized fun offer(context: Context, jpeg: ByteArray): Uri {
        require(jpeg.size in 4..4_194_304 && jpeg[0] == 0xff.toByte() && jpeg[1] == 0xd8.toByte() &&
            jpeg[jpeg.lastIndex - 1] == 0xff.toByte() && jpeg.last() == 0xd9.toByte())
        clear()
        val uri = Uri.Builder().scheme("content").authority(context.packageName + ".preview")
            .appendPath(UUID.randomUUID().toString()).appendPath("Glasses.jpg").build()
        item = Transfer(uri, SystemClock.elapsedRealtime() + LIFETIME, jpeg.copyOf())
        Handler(Looper.getMainLooper()).postDelayed({ clear(uri) }, LIFETIME)
        return uri
    }

    private fun find(uri: Uri): Transfer? {
        val current = item ?: return null
        if (current.expires <= SystemClock.elapsedRealtime()) {
            clear()
            return null
        }
        return current.takeIf { it.uri == uri }
    }

    @Synchronized fun size(uri: Uri) = find(uri)?.jpeg?.size
    @Synchronized fun copy(uri: Uri) = find(uri)?.jpeg?.copyOf()

    fun imageIntent(uri: Uri): Intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("Glasses photo", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** Android's share panel and the recipient may each read the image. Access expires even while locked. */
class GlassesPhotoProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri): String? = "image/jpeg".takeIf { PhotoShare.size(uri) != null }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
        sortOrder: String?): Cursor? {
        val size = PhotoShare.size(uri) ?: return null
        val available = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cols = (projection ?: available).filter { it in available }.toTypedArray()
        return MatrixCursor(cols, 1).apply {
            val row = newRow()
            for (name in cols) row.add(if (name == OpenableColumns.SIZE) size else "Glasses.jpg")
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r" || PhotoShare.size(uri) == null) throw FileNotFoundException()
        return openPipeHelper(uri, "image/jpeg", null, uri) { out, _, _, _, requested ->
            val bytes = requested?.let(PhotoShare::copy) ?: return@openPipeHelper
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(out).use { it.write(bytes) }
            } catch (_: IOException) {
                // The chooser may close its preview before the whole transfer has completed.
            } finally {
                bytes.fill(0)
            }
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}

/** Requests a photo only on a tap, and shares only after a second, separate action. */
@Composable
internal fun ReviewPhoto(camera: GlassesVision, pair: SavedHeadset, link: CameraLink) {
    val context = LocalContext.current
    key(pair, link) {
        PhotoReviewControls { active ->
            val source = pair.audio(audioChoices(context)) ?: throw CameraProblem(CAMERA_OFFLINE)
            camera.lens.take(source, PhotoRecipient.PREVIEW) {
                active() && camera.approved.value == link
            }
        }
    }
}

@Composable
internal fun PhotoReviewControls(take: suspend (active: () -> Boolean) -> CameraFrame) {
    PrivateScreen()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var visible by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var frame by remember { mutableStateOf<CameraFrame?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var message by remember { mutableStateOf("") }
    fun discard() {
        preview = null
        frame?.jpeg?.fill(0)
        frame = null
    }
    LifecycleResumeEffect(Unit) {
        visible = true
        onPauseOrDispose {
            visible = false
            job?.cancel()
            discard()
        }
    }
    LaunchedEffect(frame) {
        val held = frame ?: return@LaunchedEffect
        val until = SystemClock.elapsedRealtime() + 60_000L
        while (visible && SystemClock.elapsedRealtime() < until && held.allowed()) delay(500)
        if (frame === held) discard()
    }
    val current = frame
    val image = preview
    if (current == null || image == null) {
        Action(if (busy) "Taking photo…" else "Take a glasses photo", icon = Icons.Camera, enabled = !busy) {
            if (busy || !visible) return@Action
            busy = true
            message = ""
            job = scope.launch {
                var captured: CameraFrame? = null
                try {
                    val taken = take { visible }
                    captured = taken
                    val bitmap = withContext(Dispatchers.Default) {
                        BitmapFactory.decodeByteArray(taken.jpeg, 0, taken.jpeg.size)
                    } ?: throw CameraProblem(NO_PHOTO)
                    currentCoroutineContext().ensureActive()
                    if (!visible || !taken.allowed()) throw CameraProblem(CAMERA_INTERRUPTED)
                    preview = bitmap
                    frame = taken
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    message = (failure as? CameraProblem)?.spoken ?: NO_PHOTO
                } finally {
                    if (frame !== captured) captured?.jpeg?.fill(0)
                    busy = false
                }
            }
        }
    } else {
        Image(image.asImageBitmap(), "Photo from your glasses",
            Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(RoundedCornerShape(20.dp)))
        var direct by remember(current) { mutableStateOf(context.geminiAcceptsPhotos()) }
        if (direct) Note("Send this photo to the Gemini app, then ask your question there.")
        else Note("Choose Gemini in the share panel if it’s listed. Ask your question there.")
        Action(if (direct) "Share with Gemini" else "Share photo…") {
            if (frame !== current || !visible || !current.allowed()) {
                discard()
                message = CAMERA_INTERRUPTED
                return@Action
            }
            val uri = PhotoShare.offer(context, current.jpeg)
            val send = PhotoShare.imageIntent(uri)
            val intent = if (direct) send.setPackage(GEMINI_APP) else Intent.createChooser(send, "Share glasses photo")
            if (context.launchSafely(intent)) {
                discard()
            } else {
                PhotoShare.clear(uri)
                direct = false
            }
        }
        Action("Discard photo", primary = false) { discard() }
    }
    if (message.isNotEmpty()) Note(message)
}
