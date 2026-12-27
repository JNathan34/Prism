// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.core.assistant

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A key stays in the Android Keystore. Only the platform cipher handles encryption and authentication. */
private object DeviceKey {
    private const val NAME = "uk.plexpoint.prism.accounts.v1"
    private const val PROVIDER = "AndroidKeyStore"
    val key: SecretKey by lazy {
        val keys = KeyStore.getInstance(PROVIDER).apply { load(null) }
        keys.getKey(NAME, null) as? SecretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }
}

private val problem = MutableStateFlow(false)
val credentialStorageProblem = problem.asStateFlow()

internal fun protectedPreferences(context: Context, name: String) = ProtectedPreferences(
    context.getSharedPreferences(name, Context.MODE_PRIVATE), name,
) { DeviceKey.key }

/**
 * A narrow wrapper for the fields shared with the multiplatform assistant. Returning this editor from
 * EVERY method matters: store updates often start with a boolean and chain multiple secret values.
 * If device storage is unavailable a secret may be used in this process, never written as plain text.
 */
class ProtectedPreferences(
    private val raw: SharedPreferences, private val domain: String, private val key: () -> SecretKey,
) : SharedPreferences by raw {
    private val temporary = mutableMapOf<String, String>()
    private val fields = when (domain) {
        "chatgpt_plan" -> setOf("access", "refresh", "id_token", "email", "subject")
        "mcp" -> setOf("servers")
        else -> setOf("api_key", "tts_api_key", "live_api_key", "phrase_api_key", "chatgpt",
            "provider_slots", "live_provider_slots")
    }

    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")
    private fun binding(name: String) = "Prism.v1/$domain/$name".toByteArray(Charsets.UTF_8)

    private fun seal(name: String, value: String): String {
        val cipher = cipher()
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(binding(name))
        val iv = cipher.iv
        check(iv.size == 12)
        val bytes = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return PREFIX + Base64.getEncoder().encodeToString(iv + bytes)
    }

    private fun open(name: String, value: String): String {
        require(value.startsWith(PREFIX))
        val bytes = Base64.getDecoder().decode(value.substring(PREFIX.length))
        require(bytes.size >= 28)
        val cipher = cipher()
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(binding(name))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    @Synchronized override fun getString(key: String?, defValue: String?): String? {
        if (key == null || key !in fields) return raw.getString(key, defValue)
        temporary[key]?.let { return it }
        val stored = raw.getString(key, null) ?: return defValue
        if (stored.isEmpty()) return stored
        return try { open(key, stored) } catch (_: Exception) { problem.value = true; defValue }
    }

    override fun edit(): SharedPreferences.Editor = ProtectedEditor(raw.edit())

    private inner class ProtectedEditor(
        private val base: SharedPreferences.Editor,
    ) : SharedPreferences.Editor {
        private val changed = mutableMapOf<String, String?>()
        private var clearing = false
        override fun putString(key: String?, value: String?) = apply {
            if (key == null || key !in fields) {
                base.putString(key, value)
            } else {
                changed[key] = null
                if (value.isNullOrEmpty()) base.putString(key, value)
                else try {
                    base.putString(key, seal(key, value))
                } catch (_: Exception) {
                    problem.value = true
                    changed[key] = value
                    base.remove(key)
                }
            }
        }
        override fun putBoolean(key: String?, value: Boolean) = apply { base.putBoolean(key, value) }
        override fun putFloat(key: String?, value: Float) = apply { base.putFloat(key, value) }
        override fun putInt(key: String?, value: Int) = apply { base.putInt(key, value) }
        override fun putLong(key: String?, value: Long) = apply { base.putLong(key, value) }
        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { base.putStringSet(key, values) }
        override fun remove(key: String?) = apply {
            if (key in fields && key != null) changed[key] = null
            base.remove(key)
        }
        override fun clear() = apply { clearing = true; base.clear() }

        private fun finish() {
            if (clearing) temporary.clear()
            for ((name, value) in changed) {
                if (value == null) temporary.remove(name) else temporary[name] = value
            }
            changed.clear()
            clearing = false
        }
        override fun commit(): Boolean = synchronized(this@ProtectedPreferences) { finish(); base.commit() }
        override fun apply() = synchronized(this@ProtectedPreferences) { finish(); base.apply() }
    }

    private companion object { const val PREFIX = "prism:v1:" }
}
