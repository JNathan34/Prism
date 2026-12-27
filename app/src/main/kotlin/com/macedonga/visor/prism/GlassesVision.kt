// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism
import com.macedonga.visor.core.assistant.Provider

import android.content.Context
import androidx.core.content.edit
import com.macedonga.visor.core.assistant.toModelJpeg
import com.meta.wearable.dat.camera.addCamera
import com.meta.wearable.dat.camera.photo.Photo
import com.meta.wearable.dat.camera.photo.types.PhotoError
import com.meta.wearable.dat.camera.photo.types.PhotoQuality
import com.meta.wearable.dat.camera.photo.types.PhotoResolution
import com.meta.wearable.dat.camera.photo.types.PhotoState
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.SpecificDeviceSelector
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.core.types.DeviceIdentifier
import com.meta.wearable.dat.core.types.DonState
import com.meta.wearable.dat.core.types.HingeState
import com.meta.wearable.dat.core.types.LinkState
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import com.meta.wearable.dat.core.types.PermissionError
import com.meta.wearable.dat.core.types.RegistrationState
import com.meta.wearable.dat.core.types.WearablesError
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal const val CAMERA_SETUP = "Open Glasses, then Glasses camera in Prism to connect the camera."
internal const val CAMERA_OFFLINE = "I can’t reach the glasses camera. Put your glasses on and check their connection."
internal const val CAMERA_PERMISSION = "Allow camera access under Glasses camera in Prism."
internal const val CAMERA_INTERRUPTED = "The glasses connection or camera access changed. Please ask again."
internal const val NO_PHOTO = "I didn’t get a photo from the glasses. Please try again."
internal class CameraProblem(val spoken: String) : Exception()
internal class CameraFrame(val jpeg: ByteArray, val allowed: () -> Boolean)
internal fun interface GlassesLens {
    suspend fun take(source: AudioChoice, recipient: PhotoRecipient, active: () -> Boolean): CameraFrame
}

internal enum class CameraAccess { OFFLINE, DENIED, GRANTED, UNAVAILABLE }
/** Pairing a camera for one destination never signs up the user to send pictures to another. */
internal enum class PhotoRecipient(val label: String) {
    CHATGPT("ChatGPT"), GEMINI("Gemini"), PREVIEW("Preview only");

    companion object {
        fun forAssistant(provider: Provider): PhotoRecipient? = when (provider) {
            Provider.CHATGPT -> CHATGPT
            Provider.GEMINI -> GEMINI
            else -> null
        }
    }

    fun allowedIn(route: Route): Boolean =
        if (this == PREVIEW) route == Route.PHONE_GEMINI else route == Route.COMPANION
}

internal data class CameraLink(
    val address: String, val identifier: String, val name: String, val recipient: PhotoRecipient,
)
internal data class CameraDevice(val id: String, val name: String, val connected: Boolean)

/** No pairing by name. The wearer explicitly links an authorized DAT device to a saved media device. */
@Singleton
class GlassesVision @Inject constructor(
    @ApplicationContext private val context: Context,
    private val headset: HeadsetPreference,
) {
    private val prefs = context.getSharedPreferences(BOOK, Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val current = MutableStateFlow(read())
    internal val approved = current.asStateFlow()
    @Volatile private var initialized = false

    internal fun installed() = runCatching {
        context.packageManager.getApplicationInfo("com.facebook.stella", 0).enabled
    }.getOrDefault(false)

    /** Lazy initialization keeps the entire camera integration out of voice-only setup. */
    @Synchronized internal fun initialize(): Boolean {
        if (!installed() || context.directGlasses()) return false
        if (!initialized) initialized = try {
            Wearables.initialize(context).let { result ->
                result.isSuccess || result.errorOrNull() == WearablesError.ALREADY_INITIALIZED
            }
        } catch (_: LinkageError) { false } catch (_: Exception) { false }
        return initialized
    }

    private fun read(): CameraLink? {
        val mac = headsetIdentity(prefs.getString("device", null)) ?: return null
        val id = prefs.getString("camera", null)?.takeIf { it.isNotBlank() } ?: return null
        // The 0.5 consent screen approved ChatGPT only. Unknown newer values fail closed.
        val saved = prefs.getString("recipient", null) ?: PhotoRecipient.CHATGPT.name
        val recipient = PhotoRecipient.entries.firstOrNull { it.name == saved } ?: return null
        return CameraLink(mac, id, prefs.getString("cameraName", null).orEmpty(), recipient)
    }

    internal fun devices(): List<CameraDevice> = Wearables.devices.value.map { key ->
        val metadata = Wearables.devicesMetadata[key]?.value
        CameraDevice(key.identifier, metadata?.name?.ifBlank { null } ?: "Ray-Ban Meta",
            metadata?.linkState == LinkState.CONNECTED)
    }.sortedBy { it.name }

    internal suspend fun access(): CameraAccess {
        val result = Wearables.checkPermissionStatus(Permission.CAMERA)
        return when {
            result.getOrNull() == PermissionStatus.Granted -> CameraAccess.GRANTED
            result.getOrNull() == PermissionStatus.Denied -> CameraAccess.DENIED
            result.errorOrNull() in setOf(PermissionError.NO_DEVICE, PermissionError.NO_DEVICE_WITH_CONNECTION,
                PermissionError.CONNECTION_ERROR) -> CameraAccess.OFFLINE
            else -> CameraAccess.UNAVAILABLE
        }
    }

    internal suspend fun approve(pair: SavedHeadset, selected: CameraDevice, recipient: PhotoRecipient): Boolean {
        if (!initialize() || access() != CameraAccess.GRANTED || Wearables.registrationState.value != RegistrationState.REGISTERED ||
            selected !in devices() || !selected.connected || pair != headset.target.value ||
            pair.audio(audioChoices(context)) == null || !recipient.allowedIn(savedRoute(context))) return false
        val link = CameraLink(pair.address, selected.id, selected.name, recipient)
        PhotoShare.clear()
        prefs.edit {
            putString("device", link.address)
            putString("camera", link.identifier)
            putString("cameraName", link.name)
            putString("recipient", recipient.name)
        }
        current.value = link
        return true
    }

    internal fun disable() {
        current.value = null
        clear(context)
    }

    internal fun approvedFor(pair: SavedHeadset?) = current.value?.takeIf {
        it.address == pair?.address && it == read()
    }

    internal val lens = GlassesLens { source, recipient, active ->
        val link = approvedFor(headset.target.value) ?: throw CameraProblem(CAMERA_SETUP)
        if (!source.bluetooth || source.identity != link.address) throw CameraProblem(CAMERA_SETUP)
        if (recipient != link.recipient) throw CameraProblem(
            "Allow camera access for " + recipient.label + " under Glasses camera in Prism.")
        if (!lock.tryLock()) throw CameraProblem("The glasses camera is busy. Please ask again.")
        try {
            fun allowed() = active() && current.value === link && read() == link &&
                headset.target.value?.address == link.address &&
                recipient.allowedIn(savedRoute(context)) && source in audioChoices(context)
            if (!allowed()) throw CameraProblem(CAMERA_INTERRUPTED)
            if (!initialize()) throw CameraProblem(CAMERA_OFFLINE)
            val device = DeviceIdentifier(link.identifier)
            val jpeg = withTimeoutOrNull(14_000) {
                withTimeoutOrNull(3_500) {
                    Wearables.registrationState.first { it == RegistrationState.REGISTERED }
                } ?: throw CameraProblem(CAMERA_SETUP)
                withTimeoutOrNull(2_500) {
                    Wearables.devices.first { device in it }
                } ?: throw CameraProblem(CAMERA_OFFLINE)
                when (access()) {
                    CameraAccess.GRANTED -> Unit
                    CameraAccess.OFFLINE -> throw CameraProblem(CAMERA_OFFLINE)
                    CameraAccess.DENIED -> throw CameraProblem(CAMERA_PERMISSION)
                    CameraAccess.UNAVAILABLE -> throw CameraProblem(CAMERA_SETUP)
                }
                if (!allowed()) throw CameraProblem(CAMERA_INTERRUPTED)
                val data = singlePhoto(device, ::allowed)
                try {
                    withContext(Dispatchers.Default) { encodeGlassesPhoto(data) }
                } finally {
                    data.fill(0)
                }
            } ?: throw CameraProblem(NO_PHOTO)
            fun stillApproved() = allowed() && Wearables.registrationState.value == RegistrationState.REGISTERED &&
                device in Wearables.devices.value
            var handedOff = false
            try {
                // Permission may have been withdrawn during capture or image processing.
                if (!stillApproved()) throw CameraProblem(CAMERA_INTERRUPTED)
                when (withTimeoutOrNull(2_000) { access() }) {
                    CameraAccess.GRANTED -> Unit
                    CameraAccess.DENIED -> throw CameraProblem(CAMERA_PERMISSION)
                    else -> throw CameraProblem(CAMERA_OFFLINE)
                }
                if (!stillApproved()) throw CameraProblem(CAMERA_INTERRUPTED)
                CameraFrame(jpeg, ::stillApproved).also { handedOff = true }
            } finally {
                if (!handedOff) jpeg.fill(0)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (problem: CameraProblem) {
            throw problem
        } catch (_: LinkageError) {
            throw CameraProblem(CAMERA_OFFLINE)
        } catch (_: Exception) {
            throw CameraProblem(NO_PHOTO)
        } finally {
            lock.unlock()
        }
    }

    internal companion object {
        private const val BOOK = "prism_glasses_camera"
        fun clear(app: Context) {
            PhotoShare.clear()
            app.getSharedPreferences(BOOK, Context.MODE_PRIVATE).edit { clear() }
        }
    }
}

/** One bounded camera session. Listen for errors before starting each asynchronous DAT operation. */
internal suspend fun singlePhoto(device: DeviceIdentifier, allowed: () -> Boolean): ByteArray = coroutineScope {
    val session = Wearables.createSession(SpecificDeviceSelector(device)).getOrNull()
        ?: throw CameraProblem(CAMERA_OFFLINE)
    val watch = launch(start = CoroutineStart.UNDISPATCHED) {
        session.errors.collect { throw CameraProblem(CAMERA_OFFLINE) }
    }
    val guard = launch {
        while (isActive) {
            if (!allowed() || Wearables.registrationState.value != RegistrationState.REGISTERED ||
                device !in Wearables.devices.value) throw CameraProblem(CAMERA_INTERRUPTED)
            delay(200)
        }
    }
    try {
        session.start()
        val state = session.state.first { it == DeviceSessionState.STARTED || it == DeviceSessionState.STOPPED }
        if (state != DeviceSessionState.STARTED || !allowed()) throw CameraProblem(CAMERA_OFFLINE)
        val info = session.deviceInfo.value
        if (info.donState == DonState.DOFFED || info.hingeState == HingeState.CLOSED)
            throw CameraProblem("Put your glasses on before asking me to look.")
        val camera = session.addCamera().getOrNull()
            ?: throw CameraProblem("The glasses camera is unavailable. Check camera access in Prism.")
        try {
            // A new Photo instance for each question. No stream, frame collector or audio capability.
            captureOneStill(camera.photo) { allowed() && session.state.value == DeviceSessionState.STARTED }
        } finally {
            runCatching { camera.stop() }
        }
    } finally {
        guard.cancel()
        watch.cancel()
        runCatching { session.stop() }
    }
}

private const val MAX_CAPTURE_BYTES = 20_000_000

/** The DAT Photo capability starts on access and is terminal after stop. Observe every failure
 * before requesting a single image. A disconnect or slow transfer must never trigger another shot. */
internal suspend fun captureOneStill(photo: Photo, allowed: () -> Boolean): ByteArray = coroutineScope {
    val result = CompletableDeferred<ByteArray>()
    val requested = AtomicBoolean()
    val errors = launch(start = CoroutineStart.UNDISPATCHED) {
        photo.errors.collect { error ->
            val message = when (error) {
                PhotoError.PERMISSION_DENIED -> CAMERA_PERMISSION
                PhotoError.DEVICE_DISCONNECTED -> CAMERA_OFFLINE
                PhotoError.BUSY -> "The glasses camera is busy. Please ask again."
                PhotoError.DEVICE_HEALTH_CRITICAL -> "Your glasses need a break. Try the camera later."
                PhotoError.SETUP_FAILED, PhotoError.SERVICE_UNAVAILABLE ->
                    "Still photos are unavailable. Check your glasses update and camera access."
                else -> NO_PHOTO
            }
            throw CameraProblem(message)
        }
    }
    val progress = launch(start = CoroutineStart.UNDISPATCHED) {
        photo.transferProgressStream.collect { transfer ->
            if (!allowed()) throw CameraProblem(CAMERA_INTERRUPTED)
            if (transfer.totalBytes > MAX_CAPTURE_BYTES || transfer.bytesReceived > MAX_CAPTURE_BYTES)
                throw CameraProblem(NO_PHOTO)
        }
    }
    val images = launch(start = CoroutineStart.UNDISPATCHED) {
        photo.photoStream.collect { frame ->
            if (!requested.get() || result.isCompleted) return@collect
            if (!allowed()) throw CameraProblem(CAMERA_INTERRUPTED)
            if (frame.imageData.size !in 32..MAX_CAPTURE_BYTES) throw CameraProblem(NO_PHOTO)
            // Retain no SDK metadata, and never erase memory owned by the camera service.
            result.complete(frame.imageData.copyOf())
        }
    }
    try {
        photo.state.first { it == PhotoState.STARTED }
        currentCoroutineContext().ensureActive()
        if (!allowed()) throw CameraProblem(CAMERA_INTERRUPTED)
        requested.set(true)
        photo.capturePhoto(PhotoResolution.MEDIUM, PhotoQuality.HIGH)
        val bytes = result.await()
        if (!allowed()) {
            bytes.fill(0)
            throw CameraProblem(CAMERA_INTERRUPTED)
        }
        bytes
    } finally {
        requested.set(false)
        images.cancel()
        progress.cancel()
        errors.cancel()
        result.cancel()
        runCatching { photo.stop() }
    }
}

internal fun encodeGlassesPhoto(photo: ByteArray) = if (photo.size !in 32..MAX_CAPTURE_BYTES) null
    else toModelJpeg(photo)?.takeIf { it.size in 4..4_194_304 }
