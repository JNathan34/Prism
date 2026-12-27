// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.core.assistant

/**
 * A reported wake, never an inferred one. Firmware may omit this metadata even with a trained
 * phrase on the device. Do not read the phrase from a command, the media route or a prior pair.
 */
data class FrameWake(val serial: String, val name: String, val custom: Boolean) {
    companion object {
        private val valid = Regex("""[\p{L}\p{N}][\p{L}\p{N} ’'\-]{1,38}[\p{L}\p{N}]""")

        private val reserved = setOf("meta", "heymeta", "muse", "heymuse")

        /** The same validation for the simple and advanced training screens. */
        fun trainable(text: String): Boolean {
            val name = text.trim()
            return name.length in 4..40 && valid.matches(name) && name.any(Char::isLetter) &&
                name.filter(Char::isLetterOrDigit).lowercase() !in reserved
        }

        fun from(serial: String?, field: String, builtIn: Boolean): FrameWake? {
            if (serial.isNullOrBlank() || field.length > 64) return null
            val name = field.trim().replace('_', ' ').replace(Regex(" +"), " ")
            if (!valid.matches(name)) return null
            val compact = name.replace(" ", "").lowercase()
            if (compact in setOf("muse", "heymuse")) return null
            if (builtIn || compact in setOf("meta", "heymeta")) return FrameWake(serial, "Hey Meta", false)
            // Keep the reported spelling, but make the usual lower-case underscored labels readable.
            val shown = if (name.lowercase() == name || name.uppercase() == name)
                name.lowercase().split(" ").joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }
            else name
            return FrameWake(serial, shown, true)
        }
    }
}

/** A number of firmwares return hey_jarvis for an enrollment sent as "Hey Jarvis". */
fun sameWakePhrase(a: String, b: String): Boolean {
    fun normalize(value: String) = value.filter(Char::isLetterOrDigit).lowercase()
    return normalize(a).let { it.isNotEmpty() && it == normalize(b) }
}
