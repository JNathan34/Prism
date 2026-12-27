package com.macedonga.visor.core.assistant

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.macedonga.visor.core.connection.GlassesConnection
import com.macedonga.visor.core.media.AirshipReceiver
import com.macedonga.visor.core.media.ExtraFiles
import com.macedonga.visor.core.media.NAMESPACE_SHARING
import com.macedonga.visor.core.media.Offer
import com.macedonga.visor.core.media.Received
import com.macedonga.visor.core.protocol.PhoneOs
import com.macedonga.visor.core.session.DataXConnection
import kotlinx.coroutines.flow.Flow

/** The assistant on an Android phone: with its hearing and its voice, and the photo that comes over airship. */
fun Assistant(
    context: Context,
    connection: GlassesConnection,
    voice: SpeechOut,
    recognizer: FrameRecognizer,
    brain: Brain,
    store: AssistantConfigStore,
    airship: AirshipReceiver,
    diary: Diary,
    liveSession: Flow<DataXConnection?>,
    liveFrame: suspend () -> ByteArray?,
    camera: LiveAiCamera,
    glassesPhotos: GlassesPhotos,
    glassesVoice: () -> String?,
    liveAiDetailed: () -> Boolean,
    hearing: Hearing,
    processingTimeoutS: () -> Long?,
    phone: Phone,
    display: () -> Boolean,
    cameraAction: suspend (CameraAction) -> Boolean,
    apps: AppVoices,
): Assistant {
    val assistant = Assistant(
        connection, FrameEars(recognizer), voice, brain, store, diary, liveSession, liveFrame, camera, glassesPhotos, glassesVoice,
        liveAiDetailed, hearing, processingTimeoutS, phone, display, cameraAction, apps,
        speechPrefs = context.getSharedPreferences("speech", Context.MODE_PRIVATE),
        appLocale = { context.resources.configuration.locales[0] },
        // Android 17 asks a permission of an app that reaches a home address (#184).
        lanBlocked = { Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission(LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED },
        modelJpeg = { toModelJpeg(it) },
        os = PhoneOs.ANDROID,
    )
    airship.extras += object : ExtraFiles {
        override fun wants(offer: Offer): Boolean = assistant.wantsFile(offer.namespace, offer.size, offer.namespace == NAMESPACE_SHARING, offer)

        // Read here, because the receiver deletes the file.
        override fun take(received: Received) = assistant.takeFile(received.file.readBytes(), received.offer.namespace, received.offer, received.verified)

        override fun peek(received: Received) = assistant.peekFile(received.offer.size) { received.file.readBytes() }
    }
    return assistant
}

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

/** Opus arrives on the frames' data stream. Automatic English transcription runs locally. */
class FrameEars(private val recognizer: FrameRecognizer) : SpeechIn {
    override fun ears(
        locale: Locale,
        onUtterance: (text: String, startMs: Long, endMs: Long) -> Unit,
        onProblem: (String) -> Unit,
        onDone: () -> Unit,
        keepAudio: Boolean,
    ): Ears = GlassesEars(
        recognizer.takeIf { locale.language == "en" || locale.language.isBlank() },
        onUtterance, onProblem, onDone, keepAudio,
    )

    override fun prepare(locale: Locale, note: (String) -> Unit) {
        if (locale.language == "en" || locale.language.isBlank()) recognizer.prepare()
    }

    override fun opusDecoder(): OpusDecoder = MediaOpusDecoder()

    override val supportsHeadsetTake = false
    override suspend fun headsetTake(address: String?, ms: Long, note: (String) -> Unit, peak: (Int) -> Unit): ByteArray? =
        null // Prism never opens a Bluetooth call channel, even when training a phrase.
}
