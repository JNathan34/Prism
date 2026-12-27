// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** JNI is optional for source-only builds. Official-app drafts still work without it. */
internal object WhatsAppNative {
    val present by lazy { runCatching { System.loadLibrary("prismwa") }.isSuccess }
    external fun command(data: ByteArray): ByteArray?
}

data class LinkResult(val state: String, val code: String = "", val last: String = "", val device: String = "") {
    val linked get() = state == "linked" && device.isNotBlank()
}

@Singleton
class PersonalLink @Inject constructor(@ApplicationContext context: Context) {
    private val directory = File(context.noBackupFilesDir, "prism-link")

    suspend fun status(): LinkResult = if (directory.exists()) invoke("status") else LinkResult("idle")
    suspend fun pair(number: String) = invoke("pair", number)
    suspend fun cancel() = invoke("cancel")
    suspend fun unlink() = invoke("unlink")
    suspend fun forget() = invoke("forget")
    internal suspend fun send(number: String, text: String, ticket: String, device: String) =
        invoke("send", number, text, ticket, device).state

    private suspend fun invoke(op: String, number: String = "", text: String = "", ticket: String = "", device: String = "") =
        withContext(Dispatchers.IO) {
            if (!WhatsAppNative.present) return@withContext LinkResult("unavailable")
            try {
                val input = JSONObject().put("op", op).put("dir", directory.absolutePath)
                    .put("number", number).put("text", text).put("ticket", ticket).put("device", device)
                val data = WhatsAppNative.command(input.toString().toByteArray()) ?: error("No reply")
                val result = JSONObject(String(data, Charsets.UTF_8))
                LinkResult(result.getString("state"), result.optString("code"), result.optString("last"), result.optString("device"))
            } catch (_: Exception) {
                LinkResult(if (op == "send") "uncertain" else "failed")
            } catch (_: LinkageError) {
                LinkResult("unavailable")
            }
        }
}
