// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

/** Feed TTS at a natural break, without waiting for the entire model response.
 * Avoid boundaries inside decimals, web addresses, email addresses or fragments of a word. */
class VoiceBuffer {
    private var waiting = ""
    private var first = true

    fun feed(more: String, end: Boolean = false): List<String> {
        waiting += more
        val result = mutableListOf<String>()
        while (waiting.isNotBlank()) {
            val minimum = if (first) 26 else 72
            val soft = if (first) 76 else 150
            val breakAt = waiting.indices.firstOrNull { pos ->
                val ch = waiting[pos]
                val spaceAfter = waiting.getOrNull(pos + 1)?.isWhitespace() == true
                when {
                    ch == '\n' -> true
                    spaceAfter && ch in ".!?" -> true
                    pos >= minimum && spaceAfter && ch in ",;:—" -> true
                    pos >= soft && ch.isWhitespace() -> true
                    pos >= 800 -> true
                    else -> false
                }
            }?.plus(1) ?: if (end) waiting.length else break
            val line = waiting.take(breakAt).trim().replace(Regex("[*_#]"), "")
            waiting = waiting.drop(breakAt).trimStart()
            if (line.isNotBlank()) {
                result += line
                first = false
            }
        }
        return result
    }
}
