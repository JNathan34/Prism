package com.macedonga.visor.core.assistant

import com.macedonga.visor.core.assistant.mcp.OAuthRedirects

/** A socket on 127.0.0.1 that a sign-in's browser comes back to. */
internal expect class Loopback {
    val port: Int

    /**
     * The first request to [path], as its full address; every request gets [LOOPBACK_ANSWER]. The socket is closed
     * after, and cancelling closes it.
     */
    suspend fun await(path: String): String
    fun close()
}

/** A [Loopback] at [port] or, with 0, any free one; bound before the browser opens. Throws when the port is taken. */
internal expect fun loopback(port: Int): Loopback

/** The answer to the browser: a page that sends the person back to the app. */
internal val LOOPBACK_ANSWER: ByteArray by lazy {
    // Only a credential-free return link is exposed to the Android scheme handler.
    val page = """
        <!doctype html><html lang="en"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <title>Return to Prism</title>
        <style>
        body{margin:0;background:#090a0e;color:#f6f7fc;font:16px system-ui;min-height:96vh;display:grid;place-items:center}
        main{text-align:center;padding:24px}h1{letter-spacing:-1px;font-size:34px;margin:16px 0 8px}
        p{color:#b0b4c1;margin:0 0 26px}a{display:inline-block;color:#090a0e;background:#f6f7fc;
        border-radius:999px;text-decoration:none;padding:16px 30px;font-weight:600}
        </style></head><body><main>
        <svg width="56" height="48" viewBox="0 0 56 48" fill="none" aria-hidden="true">
        <path d="M6 42 L28 6" stroke="#A4E2FF" stroke-width="10" stroke-linecap="round"/>
        <path d="M28 6 L50 42" stroke="#709CF5" stroke-width="10" stroke-linecap="round"/>
        <path d="M6 42 H50" stroke="#BCADFF" stroke-width="10" stroke-linecap="round"/></svg>
        <h1>Prism</h1><p>Check your sign-in back in the app.</p>
        <a href="${OAuthRedirects.APP}">Return to Prism</a></main>
        <script>history.replaceState(null,'','/');location.replace('${OAuthRedirects.APP}')</script>
        </body></html>
    """.trimIndent().encodeToByteArray()
    "HTTP/1.1 200 OK\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${page.size}\r\nConnection: close\r\n\r\n".encodeToByteArray() + page
}
