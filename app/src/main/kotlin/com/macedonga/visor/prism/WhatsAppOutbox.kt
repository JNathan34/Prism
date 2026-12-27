// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import com.macedonga.visor.core.assistant.Conversation
import com.macedonga.visor.core.assistant.Messaging
import com.macedonga.visor.core.assistant.SpokenCommands
import com.macedonga.visor.phone.ContactFinder
import com.macedonga.visor.phone.Pick
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** No model or external intent can call confirm. Drafts and spoken challenges stay in memory. */
@Singleton
class WhatsAppOutbox @Inject constructor(
    @ApplicationContext private val context: Context,
    private val contacts: ContactFinder,
    val link: PersonalLink,
) : SpokenCommands {
    private val gate = DraftGate(SystemClock::elapsedRealtime)
    private val lock = Mutex()
    private val shown = MutableStateFlow<Draft?>(null)
    val draft = shown.asStateFlow()
    @Volatile var messaging: Messaging? = null
    @Volatile private var awaiting: Prompt? = null

    /** A null target asks for a name. A non-null target asks only for the message body. */
    private data class Prompt(val source: Origin, val target: String?, val expires: Long, val reply: Conversation?)
    private fun now() = SystemClock.elapsedRealtime()
    private fun due(source: Origin) = awaiting?.takeIf { it.source == source && it.expires > now() }
    private fun staged(source: Origin) = gate.peek()?.takeIf { it.source == source }

    internal fun awaitingSpeech(source: Origin): Boolean =
        due(source) != null || staged(source)?.let { it.destination != Destination.APP } == true

    override fun reset() = cancelVoice(Origin.GLASSES)

    @Synchronized fun cancelVoice(origin: Origin? = null) {
        if (origin == null || awaiting?.source == origin) awaiting = null
        gate.endSession(origin)
        shown.value = gate.peek()
    }

    // Contact and notification lookups can finish after Bluetooth drops. A closed voice session
    // cancels its coroutine before clearing the gate. Serialise the final write with that clear so
    // no later connection can inherit a voice prompt or confirmation from an old lookup.
    private suspend inline fun publishIfActive(update: () -> Unit) {
        val job = currentCoroutineContext()
        synchronized(this) {
            job.ensureActive()
            update()
        }
    }

    fun discard(ticket: String) {
        gate.discardTicket(ticket)
        shown.value = gate.peek()
    }

    fun expire() { shown.value = gate.peek() }

    override fun handles(words: String, reply: Boolean): Boolean {
        val held = staged(Origin.GLASSES)
        if (due(Origin.GLASSES) != null || (held != null && held.destination != Destination.APP)) return true
        if (held != null && MessageIntent.parse(words) === MessageIntent.Cancel) return true
        if (reply && messaging?.lastAnnounced()?.isWhatsApp() == true) return true
        return when (MessageIntent.parse(words)) {
            null, MessageIntent.Cancel -> false
            else -> true
        }
    }

    override suspend fun hear(words: String, reply: Boolean, exact: String): String? =
        voice(Origin.GLASSES, words, reply, exact)

    suspend fun voice(source: Origin, words: String, reply: Boolean = false, exact: String = ""): String? =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val action = MessageIntent.parse(words)
                val held = staged(source)
                val prompt = due(source)
                if (action === MessageIntent.Cancel && (held != null || prompt != null)) {
                    if (held != null) discard(held.ticket)
                    cancelVoice(source)
                    return@withLock "Cancelled. Nothing was sent."
                }
                if (action === MessageIntent.Confirm) {
                    if (held == null) return@withLock "There’s no WhatsApp message waiting to send."
                    if (held.destination == Destination.APP) return@withLock "Open WhatsApp in Prism to review this draft. Nothing was sent."
                    return@withLock confirmLocked(held, source)
                }
                if (held != null && held.destination != Destination.APP) {
                    cancelVoice(source)
                    if (action == null) return@withLock "Message cancelled. Nothing was sent."
                }
                if (prompt != null) {
                    awaiting = null
                    if (prompt.target == null) {
                        val who = words.trim().trimEnd('.', '?', '!', ',')
                        if (who.isEmpty() || who.length > 80 || action != null) return@withLock "Please try again with one contact name."
                        return@withLock promptOrPrepare(source, who, "", null)
                    }
                    return@withLock prepareLocked(source, prompt.target, words.trim(), prompt.reply)
                }
                when {
                    action === MessageIntent.AskRecipient -> {
                        publishIfActive { awaiting = Prompt(source, null, now() + 35_000, null) }
                        "Who would you like to message on WhatsApp?"
                    }
                    action is MessageIntent.Draft -> promptOrPrepare(source, action.who, action.text, null)
                    action is MessageIntent.Reply || reply -> {
                        val requested = action as? MessageIntent.Reply
                        val app = messaging ?: return@withLock "Allow notification access in Prism to reply to WhatsApp."
                        val who = requested?.who.orEmpty()
                        val chat = if (who.isNotBlank()) {
                            app.chats().singleOrNull {
                                it.canReply && it.conversation.isWhatsApp() &&
                                    it.conversation.sender.trim().equals(who.trim(), ignoreCase = true)
                            }?.conversation ?: return@withLock "I need one matching WhatsApp notification. Use the exact conversation name."
                        } else app.lastAnnounced()?.takeIf { it.isWhatsApp() }
                            ?: return@withLock if (requested != null) "Try reply to Alex on WhatsApp, then say your message." else null
                        promptOrPrepare(source, chat.sender, requested?.text ?: exact, chat)
                    }
                    action === MessageIntent.Help -> "I couldn’t identify the message. Try saying, send a WhatsApp message."
                    else -> null
                }
            }
        }

    private suspend fun promptOrPrepare(source: Origin, who: String, body: String, reply: Conversation?): String {
        if (body.isNotBlank()) return prepareLocked(source, who, body, reply)
        publishIfActive { awaiting = Prompt(source, who, now() + 35_000, reply) }
        return "What would you like to say to $who on WhatsApp?"
    }

    suspend fun prepare(who: String, body: String): String = withContext(Dispatchers.IO) {
        lock.withLock {
            awaiting = null
            prepareLocked(Origin.SCREEN, who.trim(), body.trim(), null)
        }
    }

    /** A notification is only used for a reply to that exact conversation. New messages resolve the phone number. */
    private suspend fun prepareLocked(source: Origin, who: String, body: String, reply: Conversation?): String {
        currentCoroutineContext().ensureActive()
        gate.discard()
        shown.value = null
        if (body.isBlank() || who.isBlank()) return "Enter a recipient and a message."
        if (body.length > if (source == Origin.SCREEN) 2000 else 420) return "That message is too long. Shorten it and try again."
        val target: String
        val number: String
        val route: Destination
        var account = ""
        var device = ""
        if (reply != null) {
            if (!reply.isWhatsApp()) return "That isn’t a WhatsApp conversation."
            target = reply.sender
            number = ""
            route = Destination.NOTIFICATION
        } else {
            val person = when (val match = contacts.pick(who, "")) {
                is Pick.Not -> return when {
                    match.ask -> "There’s more than one match. Use a full contact name or number."
                    match.text.startsWith("No contact") -> "No contact matched. Check the name or use a full number."
                    else -> "Allow Contacts in Prism, or use a full number."
                }
                is Pick.One -> match.number
            }
            number = international(person.number) ?: return "Use a full number with the country code, such as plus four four for the UK."
            target = person.name.ifBlank { "+$number" }
            val status = link.status()
            account = status.last
            device = status.device
            route = if (status.linked) Destination.LINK else Destination.APP
        }
        val item = Draft(UUID.randomUUID().toString().replace("-", ""), source, target, number, body,
            now() + if (source == Origin.SCREEN || route == Destination.APP) 120_000 else 45_000,
            route, reply?.key.orEmpty(), account, device)
        publishIfActive {
            gate.stage(item)
            shown.value = item
        }
        val recipient = if (number.isNotEmpty() && target.any(Char::isLetter))
            "$target, number ending ${number.takeLast(4).toList().joinToString(" ")}" else target
        return if (route == Destination.APP) "WhatsApp draft for $recipient. $body. Review it in Prism and tap Send in WhatsApp."
        else "WhatsApp to $recipient. $body. Say send it, or cancel."
    }

    suspend fun confirmOnScreen(ticket: String): String = withContext(Dispatchers.IO) {
        lock.withLock {
            val held = gate.peek()?.takeIf { it.ticket == ticket } ?: return@withLock "Draft expired. Nothing was sent."
            confirmLocked(held, held.source)
        }
    }

    private suspend fun confirmLocked(item: Draft, source: Origin): String {
        currentCoroutineContext().ensureActive()
        val ready = gate.consume(source, item.ticket) ?: return "Draft expired. Nothing was sent."
        shown.value = null
        return when (ready.destination) {
            Destination.APP -> withContext(Dispatchers.Main) {
                val uri = Uri.Builder().scheme("https").authority("wa.me").appendPath(ready.number)
                    .appendQueryParameter("text", ready.body).build()
                val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull {
                    context.packageManager.getLaunchIntentForPackage(it) != null
                } ?: return@withContext "Install WhatsApp to open the draft."
                if (context.launchSafely(Intent(Intent.ACTION_VIEW, uri).setPackage(pkg))) "Tap Send in WhatsApp."
                else "WhatsApp couldn’t open the draft."
            }
            Destination.NOTIFICATION -> {
                val phone = messaging
                val current = phone?.chats()?.singleOrNull {
                    it.conversation.key == ready.replyKey && it.conversation.sender == ready.to &&
                        it.conversation.isWhatsApp() && it.canReply
                }?.conversation
                currentCoroutineContext().ensureActive()
                if (phone == null || current == null) "The WhatsApp notification changed. Nothing was sent."
                else if (phone.reply(current, ready.body) == null) "Reply passed to WhatsApp."
                else "I couldn’t confirm that reply. Check WhatsApp before trying again."
            }
            Destination.LINK -> {
                val current = link.status()
                currentCoroutineContext().ensureActive()
                if (!current.linked || current.device != ready.device) return "The linked account changed. Nothing was sent."
                when (link.send(ready.number, ready.body, ready.ticket, ready.device)) {
                    "accepted" -> "WhatsApp accepted your message to ${ready.to}."
                    "offline", "idle", "unlinked" -> "WhatsApp isn’t connected. Nothing was sent."
                    else -> "I couldn’t confirm the send. Check WhatsApp before trying again."
                }
            }
        }
    }

    fun international(value: String): String? {
        val s = value.trim().replace(Regex("[ ().-]"), "").replaceFirst(Regex("^00"), "+")
        if (s.matches(Regex("[+][1-9][0-9]{6,14}"))) return s.drop(1)
        if (!s.matches(Regex("[0-9]{7,15}"))) return null
        val region = runCatching { context.getSystemService(TelephonyManager::class.java)?.simCountryIso }
            .getOrNull().orEmpty().ifBlank { Locale.getDefault().country }
        return PhoneNumberUtils.formatNumberToE164(s, region.uppercase(Locale.ROOT))?.removePrefix("+")
    }

    private fun Conversation.isWhatsApp() = key.split('|').getOrNull(1) in setOf("com.whatsapp", "com.whatsapp.w4b")
}
