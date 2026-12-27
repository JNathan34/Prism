// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// Spell out adjacent numbers so the same neural voices never read 1:14 as "one hundred and fourteen".
private val small = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(' ')
private val tens = listOf("", "", "twenty", "thirty", "forty", "fifty")
private val ordinal = "zeroth first second third fourth fifth sixth seventh eighth ninth tenth eleventh twelfth thirteenth fourteenth fifteenth sixteenth seventeenth eighteenth nineteenth".split(' ')

private fun dayOfMonth(day: Int) = when (day) {
    in 1..19 -> ordinal[day]
    20 -> "twentieth"
    30 -> "thirtieth"
    else -> tens[day / 10] + "-" + ordinal[day % 10]
}

private fun clock(now: ZonedDateTime): String {
    if (now.minute == 0 && now.hour == 0) return "midnight"
    if (now.minute == 0 && now.hour == 12) return "noon"
    val hour = small[(now.hour % 12).takeUnless { it == 0 } ?: 12]
    val minute = when (val m = now.minute) {
        0 -> ""
        in 1..9 -> " oh " + small[m]
        in 10..19 -> " " + small[m]
        else -> " " + tens[m / 10] + if (m % 10 == 0) "" else "-" + small[m % 10]
    }
    return hour + minute + if (now.hour < 12) " A M" else " P M"
}

/** Exact, self-contained queries only. Message and assistant-switch prompts always get first refusal. */
internal fun instantReply(words: String, now: ZonedDateTime = ZonedDateTime.now()): String? {
    val text = words.trim().lowercase().replace('’', '\'').trimEnd('.', '?', '!', ',', ' ')
    return when (text) {
        "what time is it", "what's the time", "what is the time", "tell me the time", "time please" ->
            "It’s " + clock(now) + "."
        "what day is it", "what's the date", "what is the date", "what's today's date", "what day is it today" ->
            "It’s " + now.format(DateTimeFormatter.ofPattern("EEEE", Locale.UK)) + ", the " +
                dayOfMonth(now.dayOfMonth) + " of " + now.format(DateTimeFormatter.ofPattern("MMMM", Locale.UK)) + "."
        "test my voice", "test your voice", "test the voice" -> "This is how I sound through your glasses."
        "can you hear me", "are you there", "are you listening" -> "Yes, I can hear you."
        else -> null
    }
}
