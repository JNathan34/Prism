// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.core.assistant

/**
 * A small grammar for an explicit, present-tense request about the wearer's view.
 * Calling code handles a pending message or confirmation first. Do not search the middle of
 * a message, quoted text, or model output for trigger words.
 */
object VisualQuestion {
    private val punctuation = Regex("""[,.?!:;\s…]+""")
    private val request = Regex(
        """(?:please )?(?:(?:can|could|would) you )?(?:tell me )?(?:""" +
            """what (?:am i|are we) (?:looking at|seeing)(?: right now)?|""" +
            """what (?:i'm|i am) looking at(?: right now)?|""" +
            """what (?:can|do) you see(?: (?:right now|in front of me|through my glasses))?|""" +
            """(?:what is|what's|whats) (?:right )?in front of me|""" +
            """(?:what is|what's|whats) (?:this|that)(?: (?:thing|object|plant|building|in front of me))?|""" +
            """(?:describe|identify) (?:this|that|this object|the scene|my surroundings|my view|what you see|what i'm looking at|what i am looking at|what's in front of me|what is in front of me)|""" +
            """(?:read|translate) (?:this|that|the) (?:sign|label|menu|text|page)|""" +
            """what does (?:this|that|the) (?:sign|label|menu|text|page) say""" +
        """)(?: please)?"""
    )

    /** A Bluetooth wake phrase has already been stripped by the verified on-device detector. */
    fun matches(question: String): Boolean {
        if (question.length !in 8..170) return false
        val normalized = question.lowercase().replace('’', '\'').replace(punctuation, " ").trim()
        return request.matches(normalized)
    }
}
