// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.macedonga.visor.core.assistant.GlassesPhotos
import com.macedonga.visor.core.assistant.SVC_GLASSES_PHOTO
import com.macedonga.visor.core.protocol.HeaderFlags
import com.macedonga.visor.core.protocol.MessageInfo
import com.macedonga.visor.core.protocol.Wire
import com.macedonga.visor.core.protocol.uuidText
import com.macedonga.visor.core.session.ChannelRegistry
import com.macedonga.visor.core.session.DataXConnection
import com.macedonga.visor.core.session.DataXMessage
import com.macedonga.visor.core.session.SecureLink
import com.macedonga.visor.core.transport.Transport
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

/** Decoded, synthetic photo packets only. Opening the transport is an error. */
class PhotoTransferTest {
    private fun source() = DataXConnection(SecureLink(object : Transport {
        override suspend fun connect() = error("No link")
        override suspend fun send(frame: ByteArray) = error("No sender")
        override suspend fun receive(): ByteArray = error("No source")
        override fun close() = Unit
    }), ChannelRegistry())

    private val inbox = GlassesPhotos()
    private val a = source()
    private val b = source()
    private val id = ByteArray(16) { (it + 1).toByte() }
    private val key = uuidText(id)
    private suspend fun part(type: Int, data: ByteArray = byteArrayOf(), port: Int = 15, sender: DataXConnection = a) {
        val info = MessageInfo(HeaderFlags(), data.size, port, SVC_GLASSES_PHOTO, type)
        inbox.respond(DataXMessage(info, data), sender)
    }

    @Test fun onePhotoCannotMixTwoConnectionsOrBeClaimedTwice() = runBlocking {
        val next = async(start = CoroutineStart.UNDISPATCHED) { inbox.arrived.first() }
        val before = inbox.sequence()
        part(1, Wire.fieldBytes(1, id))
        part(2, byteArrayOf(1, 2))
        part(2, byteArrayOf(3), port = 16)
        part(2, byteArrayOf(4), sender = b)
        part(3, sender = b)
        part(2, byteArrayOf(5, 6))
        part(3)
        val photo = withTimeout(2_000) { next.await() }
        assertSame(a, photo.source)
        assertTrue(photo.sequence > before)
        assertEquals(key, photo.id)
        assertArrayEquals(byteArrayOf(1, 2, 5, 6), photo.bytes)
        assertNull(inbox.take(key, b))
        assertSame(photo.bytes, inbox.take(key.uppercase(), a))
        assertNull(inbox.take(key, a))
    }

    @Test fun closedPartialAndOversizedTransfersNeverBecomeTheNextPhoto() = runBlocking {
        val block = ByteArray(1_000_000)
        part(1, Wire.fieldBytes(1, id))
        part(2, block)
        inbox.closed(15, a)
        part(3)
        assertNull(inbox.take(key, a))
        part(1, Wire.fieldBytes(1, id))
        repeat(21) { part(2, block) }
        part(3)
        assertNull(inbox.take(key, a))
        part(1, Wire.fieldBytes(1, id))
        part(2, byteArrayOf(1))
        inbox.clear()
        part(2, byteArrayOf(2))
        part(3)
        assertNull(inbox.take(key, a))
        part(1, Wire.fieldBytes(1, id))
        part(2, byteArrayOf(3))
        part(3)
        inbox.clear()
        assertNull(inbox.take(key, a))
        assertEquals(4L, inbox.sequence())
    }
}
