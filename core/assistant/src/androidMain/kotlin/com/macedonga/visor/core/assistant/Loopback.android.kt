package com.macedonga.visor.core.assistant

import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal actual class Loopback(private val server: ServerSocket) {
    actual val port: Int get() = server.localPort

    actual suspend fun await(path: String): String = coroutineScope {
        val port = server.localPort
        val watcher = launch { try { awaitCancellation() } finally { close() } }
        try {
            withContext(Dispatchers.IO) {
                var target = ""
                while (target.substringBefore('?') != path) {
                    target = server.accept().use { socket ->
                        socket.soTimeout = 2500
                        val line = try {
                            socket.getInputStream().bufferedReader().readLine().orEmpty()
                        } catch (_: java.net.SocketTimeoutException) { return@use "" }
                        val request = line.takeIf { it.startsWith("GET ") }?.split(' ')?.getOrNull(1).orEmpty()
                        socket.getOutputStream().apply {
                            write(if (request.substringBefore('?') == path) LOOPBACK_ANSWER else
                                "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".encodeToByteArray())
                            flush()
                        }
                        request
                    }
                }
                "http://127.0.0.1:$port$target"
            }
        } finally {
            watcher.cancel()
            close()
        }
    }

    actual fun close() {
        runCatching { server.close() }
    }
}

internal actual fun loopback(port: Int): Loopback = Loopback(ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")))
