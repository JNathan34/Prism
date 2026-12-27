package com.macedonga.visor.core.assistant

import com.macedonga.visor.core.protocol.Wire
import com.macedonga.visor.core.protocol.uuidText
import com.macedonga.visor.core.session.DataXConnection
import com.macedonga.visor.core.session.DataXMessage
import com.macedonga.visor.core.session.Responder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

const val SVC_GLASSES_PHOTO = 53

/**
 * svc53: the photo the glasses take for a question about what they see. Type 1 opens it with the image's id
 * (16 raw bytes, the id the question's request names), type 2 carries the HEIC in pieces, type 3 closes it. It can
 * land before the question does, so the last few are kept by id.
 */
class GlassesPhotos : Responder {
    private val parts = ByteArrayOutputStream()
    private var id = ""
    private var owner: DataXConnection? = null
    private var channel = 0
    private var next = 0L

    class Arrival(val id: String, val bytes: ByteArray, val source: DataXConnection, val sequence: Long)
    private val recent = LinkedHashMap<String, Arrival>()

    private val _arrived = MutableSharedFlow<Arrival>(extraBufferCapacity = 4)
    val arrived: SharedFlow<Arrival> = _arrived.asSharedFlow()

    // A transfer can start before a question arrives. A named request can claim the
    // matching ID. An anonymous request can only use a transfer begun after its turn.
    fun sequence(): Long = synchronized(recent) { next }

    override suspend fun respond(message: DataXMessage, connection: DataXConnection) {
        val arrived = synchronized(recent) {
            val port = message.info.channelId
            if (message.info.messageType == 1) {
                reset()
                owner = connection
                channel = port
                next++
                id = runCatching { Wire.parse(message.payload).bytes(1) }.getOrNull()
                    ?.takeIf { it.size == 16 }?.let(::uuidText).orEmpty()
                return
            }
            if (owner !== connection || channel != port) return
            when (message.info.messageType) {
                2 -> {
                    if (message.payload.size > MAX_BYTES - parts.size()) reset()
                    else parts.write(message.payload)
                    return
                }
                3 -> {
                    val result = Arrival(id, parts.toByteArray(), connection, next)
                    reset()
                    if (result.bytes.isEmpty()) return
                    if (result.id.isNotEmpty()) {
                        recent[result.id.lowercase()] = result
                        while (recent.size > KEPT) recent.remove(recent.keys.first())
                    }
                    result
                }
                else -> return
            }
        }
        _arrived.tryEmit(arrived)
    }

    fun take(id: String, source: DataXConnection): ByteArray? = synchronized(recent) {
        val key = id.lowercase()
        if (recent[key]?.source === source) recent.remove(key)?.bytes else null
    }

    override suspend fun closed(channelId: Int, connection: DataXConnection) {
        synchronized(recent) { if (owner === connection && channelId == channel) reset() }
    }

    private fun reset() {
        owner = null
        channel = 0
        id = ""
        parts.reset()
    }

    fun clear() = synchronized(recent) {
        reset()
        recent.clear()
    }

    private companion object {
        const val MAX_BYTES = 20_000_000
        const val KEPT = 4
    }
}
