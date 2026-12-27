// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.net.Uri
import com.macedonga.visor.core.identity.BuildConfig
import com.macedonga.visor.core.identity.IdentityBundle
import com.macedonga.visor.core.identity.IdentityStore
import com.macedonga.visor.core.identity.readPrivateKeyPem
import com.macedonga.visor.pairs.Pairs
import com.macedonga.visor.settings.BackupCrypto
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Base64
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

internal val canEnroll = BuildConfig.META_FRL_TOKEN.isNotBlank() &&
    BuildConfig.META_HW_TOKEN.isNotBlank() && BuildConfig.META_AR_TOKEN.isNotBlank()

/** No general settings restore, Meta account changes, network requests or controller handoff. */
class PairingTransfer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: IdentityStore,
    private val pairs: Pairs,
) {
    internal suspend fun preview(uri: Uri, passphrase: CharArray): IdentityBundle {
        var result: IdentityBundle? = null
        try {
            withContext(Dispatchers.IO) {
                require(uri.scheme == "content")
                check(store.all().isEmpty())
                val stream = requireNotNull(context.contentResolver.openInputStream(uri))
                result = stream.use { pairingFromBackup(it, passphrase) }
            }
            return checkNotNull(result)
        } catch (e: Exception) {
            result?.privateKeyPem?.fill(0)
            throw e
        } finally {
            passphrase.fill('\u0000')
        }
    }

    internal suspend fun save(pair: IdentityBundle) {
        // A composition can be disposed while Android Keystore is writing.
        val copy = pair.copy(privateKeyPem = pair.privateKeyPem.copyOf())
        try {
            withContext(Dispatchers.IO) {
                synchronized(store) {
                    check(store.all().isEmpty())
                    store.save(copy)
                    store.choose(copy.serial)
                }
                pairs.refresh()
            }
        } finally {
            copy.privateKeyPem.fill(0)
        }
    }
}

internal class PairingIssue(val reason: String) : Exception(reason)

private fun JsonObject.string(key: String) =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

private const val MAX_BACKUP = 8 * 1024 * 1024

internal fun pairingFromBackup(stream: InputStream, passphrase: CharArray): IdentityBundle {
    val bytes = ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val n = stream.read(chunk)
        if (n < 0) break
        if (bytes.size() + n > MAX_BACKUP) throw PairingIssue("Choose a backup smaller than 8 MB.")
        bytes.write(chunk, 0, n)
    }
    val envelope = Json.parseToJsonElement(bytes.toString("UTF-8")).jsonObject
    if (!BackupCrypto.isEncrypted(envelope)) throw PairingIssue(
        "This file is unencrypted. Create a Visor backup with Include keys and accounts turned on.")
    val root = Json.parseToJsonElement(BackupCrypto.decrypt(envelope, passphrase)).jsonObject
    require(root["visor"]?.jsonPrimitive?.intOrNull == 1)
    val credentials = root["credentials"]?.jsonObject
    val current = credentials?.string("currentSerial").orEmpty()
    val identities = credentials?.get("identities")?.jsonArray
    if (identities.isNullOrEmpty()) throw PairingIssue("No glasses pairing found. Back up your connected glasses in Visor.")
    val item = identities.map { it.jsonObject }.singleOrNull {
        current.isBlank() || it.string("serial") == current
    } ?: throw PairingIssue("Select one active pair in Visor, then create a new backup.")
    val serial = item.string("serial")
    val address = item.string("glasses_address").uppercase()
    require(serial.matches(Regex("[A-Za-z0-9_-]{1,64}")))
    require(com.macedonga.visor.connection.controllerAddress(address))
    val b64 = Base64.getDecoder()
    val deviceKey = item.string("device_public_key").takeIf { it.isNotEmpty() }?.let {
        require(it.length <= 128)
        b64.decode(it).also { key -> require(key.size == 64) }
    }
    val encoded = item.string("private_key_pem")
    require(encoded.length in 1..4096)
    val key = b64.decode(encoded)
    try {
        require(readPrivateKeyPem(key).algorithm.equals("EC", ignoreCase = true))
        return IdentityBundle(
            key, address, serial, item.string("created_at").take(64),
            item.string("provenance").take(40), item.string("state").take(40), deviceKey,
        )
    } catch (e: Exception) {
        key.fill(0)
        throw e
    }
}
