// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.macedonga.visor.core.assistant.AssistantConfig
import com.macedonga.visor.core.assistant.ModelRefused
import com.macedonga.visor.core.assistant.NotAllowed
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.assistant.Refusal
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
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
        "can you hear me", "are you there", "are you listening" -> "Yes, I can hear you."
        else -> null
    }
}

/** Safe for the lock screen. Keep addresses, account names and key contents out of notifications. */
internal fun AssistantConfig.voiceSetupHelp(allowed: Boolean): String = "Mic off. " + when {
    !hasModel && provider == Provider.CHATGPT -> "Sign in to ChatGPT in Prism."
    !hasModel && provider == Provider.OPENAI_COMPATIBLE -> "Add the server address in Prism."
    !hasModel -> "Add your " + provider.label + " key in Prism."
    answerModel.isBlank() -> "Choose a model for " + provider.label + " in Prism."
    !allowed -> "Review sharing with " + provider.label + " in Prism."
    else -> "Enable " + provider.label + " in Prism."
}

/** Spoken errors use a small local vocabulary. Never read raw server responses, URLs or account details aloud. */
internal fun spokenFailure(error: Exception, provider: Provider, photo: Boolean = false): String {
    val label = provider.label
    val refused = error as? ModelRefused
    val signIn = if (provider == Provider.CHATGPT) "Sign in to ChatGPT again in Prism."
        else "Check your $label key in Prism."
    return when {
        error is NotAllowed -> "Allow sharing with $label in Prism first."
        error is SocketTimeoutException -> "$label took too long to reply. Please try again."
        error is UnknownHostException -> "I can’t reach $label. Check your phone’s internet connection."
        error is IOException -> "The connection to $label dropped. Please try again."
        refused?.why == Refusal.PLAN -> "Allow Prism to use your ChatGPT plan in Usage settings."
        refused?.why == Refusal.CREDIT -> "Check the credit on your $label account."
        refused?.why == Refusal.LIMIT || refused?.code == 429 -> "You’ve reached the $label usage limit. Try again later."
        refused?.why == Refusal.KEY || refused?.code in setOf(401, 403) -> signIn
        refused?.why == Refusal.MODEL || refused?.code in setOf(400, 404, 422) ->
            if (photo) "ChatGPT couldn’t use that photo. Choose a model with image support in Prism."
            else "Check the model selected for $label in Prism."
        refused != null && refused.code >= 500 -> "$label is temporarily unavailable. Please try again."
        error.message?.startsWith("Use HTTPS") == true -> "Use a secure HTTPS connection for this assistant in Prism."
        error.message?.startsWith("No spoken answer") == true -> "$label didn’t return a spoken answer. Try another model."
        provider == Provider.CHATGPT && error.message in setOf("ChatGPT did not accept the renewed session",
            "not signed in to ChatGPT", "ChatGPT plan access not granted", "ChatGPT session changed",
            "Your ChatGPT sign-in expired. Sign in again under Assistant account.") -> signIn
        photo -> "I couldn’t get a description from ChatGPT. Please ask again for a new photo."
        else -> "I couldn’t get an answer from $label. Check your connection and assistant settings."
    }
}
