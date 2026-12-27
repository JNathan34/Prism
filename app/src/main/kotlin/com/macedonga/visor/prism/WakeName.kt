// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import java.io.InputStream

/** The wake engine gets one validated, immutable name per session. No words become file paths. */
internal class WakeName private constructor(val name: String) {
    val phrase = "Hey $name"
    val meta get() = name == "Meta"
    private val prefix = Regex("""^(?:hey|hay)""" + (if (name == "Jarvis") """[,\s]*""" else """[,\s]+""") + Regex.escape(name) +
        """(?=$|[\s,.!?…:;-])[\s,.!?…:;-]*""", RegexOption.IGNORE_CASE)

    private val weakLead = Regex("""^(?:a|he|pay)[, .]*""" + Regex.escape(name) + """\b""", RegexOption.IGNORE_CASE)

    fun remove(text: String): String? {
        if (meta) return WakeWords.afterWake(text)
        val input = text.trim()
        val hit = prefix.find(input) ?: return null
        return input.substring(hit.range.last + 1).trim()
    }

    /** The acoustic spotter must also have matched the selected name. No approximate custom matches. */
    fun verify(text: String, retry: () -> String): String? {
        if (meta) return WakeWords.verifyHomophone(text, retry)
        remove(text)?.let { return it }
        // A different beginning may be a spoken quotation. Never strip a phrase from mid-sentence.
        if (!weakLead.containsMatchIn(text) && (name != "Jarvis" || !nearJarvis.containsMatchIn(text))) return null
        return remove(retry())
    }

    /** A clipped "Hey" can sound like "Harvis". Both passes must agree on the same
     * local assistant lookup or switch proposal. No message, confirmation, photo or AI turn. */
    fun localJarvis(first: String, second: String): String? {
        if (this !== JARVIS) return null
        val a = clippedJarvis.matchEntire(first)?.groupValues?.get(1) ?: return null
        val b = clippedJarvis.matchEntire(second)?.groupValues?.get(1) ?: return null
        return a.takeIf { VoiceSwitch.sameLocalRequest(a, b) }
    }

    /** Viterbi segmentation with the packaged English spotter's unigram vocabulary. */
    fun keywords(pieces: InputStream): String {
        val vocab = pieces.bufferedReader().useLines { lines ->
            lines.map { line -> line.substringBefore('\t') to line.substringAfter('\t').toDouble() }.toMap()
        }
        val word = "▁" + name.uppercase()
        val scores = DoubleArray(word.length + 1) { Double.NEGATIVE_INFINITY }
        val previous = IntArray(scores.size)
        scores[0] = 0.0
        for (stop in 1..word.length) {
            for (start in 0 until stop) {
                val score = scores[start] + (vocab[word.substring(start, stop)] ?: continue)
                if (score > scores[stop]) {
                    scores[stop] = score
                    previous[stop] = start
                }
            }
        }
        check(scores.last().isFinite())
        val tokens = mutableListOf<String>()
        var end = word.length
        while (end > 0) {
            val start = previous[end]
            tokens.add(word.substring(start, end))
            end = start
        }
        return "▁HE Y " + tokens.asReversed().joinToString(" ") + " @PRISM-NAME"
    }

    fun selected(tag: String) = if (meta) tag == "HEY-META" || tag == "HEY-MET-A" else tag == "PRISM-NAME"

    companion object {
        val META = WakeName("Meta")
        val JARVIS = WakeName("Jarvis")
        private val clippedJarvis = Regex("""(?:harvis|page arvis)[,\s]+(.+)""", RegexOption.IGNORE_CASE)
        private val nearJarvis = Regex("""^(?:p[ae]y?[, ]*jarvis|[ha]jarvis|harvis|(?:page|hage|age) arvis|hages?|(?:hey|hay)[, ]*(?:j[ae]rv(?:is|es|ice|us)|javas|jarm))\b""", RegexOption.IGNORE_CASE)
        private val valid = Regex("[a-zA-Z]{3,16}")
        fun parse(value: String?): WakeName? {
            val name = value?.trim()?.replaceFirst(Regex("""^hey\s+""", RegexOption.IGNORE_CASE), "") ?: return null
            if (!valid.matches(name)) return null
            return when (val title = name.lowercase().replaceFirstChar { it.uppercase() }) {
                "Meta" -> META
                "Jarvis" -> JARVIS
                else -> WakeName(title)
            }
        }
    }
}
