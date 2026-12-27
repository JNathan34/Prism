// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.meta.wearable.dat.camera.photo.Photo
import com.meta.wearable.dat.camera.photo.types.PhotoCaptureData
import com.meta.wearable.dat.camera.photo.types.PhotoError
import com.meta.wearable.dat.camera.photo.types.PhotoQuality
import com.meta.wearable.dat.camera.photo.types.PhotoResolution
import com.meta.wearable.dat.camera.photo.types.PhotoState
import com.meta.wearable.dat.camera.photo.types.PhotoTransferProgress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class StandalonePhotoTest {
    private class Still : Photo {
        override val state = MutableStateFlow(PhotoState.STARTING)
        override val photoStream = MutableSharedFlow<PhotoCaptureData>(replay = 1)
        override val transferProgressStream = MutableSharedFlow<PhotoTransferProgress>(replay = 1)
        override val errors = MutableSharedFlow<PhotoError>(replay = 1)
        val requested = CompletableDeferred<Unit>()
        var attempts = 0
        var stopped = 0
        override fun capturePhoto(resolution: PhotoResolution, quality: PhotoQuality) {
            assertEquals(PhotoState.STARTED, state.value)
            assertEquals(PhotoResolution.MEDIUM, resolution)
            assertEquals(PhotoQuality.HIGH, quality)
            assertEquals(1, photoStream.subscriptionCount.value)
            assertEquals(1, errors.subscriptionCount.value)
            assertEquals(1, transferProgressStream.subscriptionCount.value)
            attempts++
            requested.complete(Unit)
        }
        override fun stop() { stopped++; state.value = PhotoState.STOPPED }
        override fun close() = stop()
        fun cleanedUp() {
            assertEquals(0, photoStream.subscriptionCount.value)
            assertEquals(0, errors.subscriptionCount.value)
            assertEquals(0, transferProgressStream.subscriptionCount.value)
            assertEquals(1, stopped)
        }
    }

    @Test fun oldPhotoIsIgnoredAndNewCaptureIsIsolatedAndClosed() = runBlocking {
        val still = Still()
        still.photoStream.emit(PhotoCaptureData(ByteArray(64), ByteArray(5), 1L))
        val image = ByteArray(96) { it.toByte() }
        val result = async(start = CoroutineStart.UNDISPATCHED) { captureOneStill(still) { true } }
        assertEquals(0, still.attempts)
        still.state.value = PhotoState.STARTED
        withTimeout(1_000) { still.requested.await() }
        still.transferProgressStream.emit(PhotoTransferProgress(64L, 96L))
        still.photoStream.emit(PhotoCaptureData(image, ByteArray(16) { 1 }, 2L))
        val delivered = withTimeout(1_000) { result.await() }
        assertArrayEquals(image, delivered)
        delivered.fill(0)
        assertEquals(25, image[25].toInt())
        assertEquals(1, still.attempts)
        still.cleanedUp()
    }

    @Test fun deniedBusyDisconnectOversizeAndRevocationDoNotRetryTheShutter() = runBlocking {
        for (problem in listOf(PhotoError.PERMISSION_DENIED, PhotoError.BUSY, PhotoError.DEVICE_DISCONNECTED,
                PhotoError.CAPTURE_FAILURE, null)) {
            val still = Still()
            still.state.value = PhotoState.STARTED
            val result = async(start = CoroutineStart.UNDISPATCHED) {
                runCatching { captureOneStill(still) { true } }.exceptionOrNull()
            }
            withTimeout(1_000) { still.requested.await() }
            if (problem == null) still.transferProgressStream.emit(PhotoTransferProgress(1L, 30_000_000L))
            else still.errors.emit(problem)
            val error = withTimeout(1_000) { result.await() } as CameraProblem
            if (problem == PhotoError.PERMISSION_DENIED) assertEquals(CAMERA_PERMISSION, error.spoken)
            assertEquals(1, still.attempts)
            still.cleanedUp()
        }
        val denied = Still()
        denied.state.value = PhotoState.STARTED
        val failure = runCatching { captureOneStill(denied) { false } }.exceptionOrNull()
        assertEquals(CAMERA_INTERRUPTED, (failure as CameraProblem).spoken)
        assertEquals(0, denied.attempts)
        denied.cleanedUp()
    }

    @Test fun lossOfApprovalAfterTheShutterDiscardsTheFrame() = runBlocking {
        val still = Still()
        var granted = true
        still.state.value = PhotoState.STARTED
        val task = async(start = CoroutineStart.UNDISPATCHED) {
            runCatching { captureOneStill(still) { granted } }.exceptionOrNull()
        }
        withTimeout(1_000) { still.requested.await() }
        granted = false
        still.photoStream.emit(PhotoCaptureData(ByteArray(96), ByteArray(8), 1L))
        val failure = withTimeout(1_000) { task.await() }
        assertEquals(CAMERA_INTERRUPTED, (failure as CameraProblem).spoken)
        assertEquals(1, still.attempts)
        still.cleanedUp()
    }

    @Test fun cancelDuringSetupOrTransferAlwaysClosesPhoto() = runBlocking {
        for (started in listOf(false, true)) {
            val still = Still()
            if (started) still.state.value = PhotoState.STARTED
            val task = async(start = CoroutineStart.UNDISPATCHED) { captureOneStill(still) { true } }
            if (started) withTimeout(1_000) { still.requested.await() }
            task.cancelAndJoin()
            assertEquals(if (started) 1 else 0, still.attempts)
            still.cleanedUp()
        }
    }
}
