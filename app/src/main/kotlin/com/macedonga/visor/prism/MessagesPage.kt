// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.PhoneAccessKey
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.settings.Need
import com.macedonga.visor.settings.openAppPage
import com.macedonga.visor.settings.openListenerPage
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class LinkAction { AGREE, UNLINK, FORGET }

@Composable
internal fun MessagesPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    PrivateScreen()
    val context = LocalContext.current
    val box = view.outbox
    val link = box.link
    val scope = rememberCoroutineScope()
    val draft by box.draft.collectAsStateWithLifecycle()
    val route by view.mode.route.collectAsStateWithLifecycle()
    var who by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var linkNote by remember { mutableStateOf("") }
    var action by remember { mutableStateOf<LinkAction?>(null) }
    var busy by remember { mutableStateOf(false) }
    var linkBusy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(LinkResult("loading")) }
    var showLink by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var contacts by remember { mutableStateOf(Need.CONTACTS.granted(context)) }
    var denied by remember { mutableStateOf(false) }
    var listener by remember { mutableStateOf(Need.LISTENER.granted(context)) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        contacts = Need.CONTACTS.granted(context)
        denied = !contacts
    }
    fun refresh() {
        scope.launch {
            val latest = link.status()
            if (!linkBusy) status = latest
            if (latest.linked) { code = ""; number = ""; showLink = false }
        }
    }
    LifecycleResumeEffect(Unit) {
        contacts = Need.CONTACTS.granted(context)
        listener = Need.LISTENER.granted(context)
        box.expire()
        refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(draft?.ticket) {
        val item = draft ?: return@LaunchedEffect
        delay((item.expires - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        box.expire()
    }
    LaunchedEffect(status.state) {
        if (status.state != "waiting") return@LaunchedEffect
        while (status.state == "waiting") {
            delay(1250)
            if (linkBusy) continue
            val latest = link.status()
            if (!linkBusy) {
                status = latest
                if (latest.linked) {
                    showLink = false
                    code = ""
                    number = ""
                    linkNote = "Device linked. Check this device in WhatsApp."
                } else if (latest.state != "waiting") {
                    code = ""
                    linkNote = "Pairing ended. Check Linked devices in WhatsApp before trying again."
                }
            }
        }
    }
    fun runLink(task: suspend () -> LinkResult) {
        if (linkBusy || busy) return
        linkBusy = true
        linkNote = ""
        draft?.let { box.discard(it.ticket) }
        scope.launch {
            try {
                val result = task()
                code = result.code
                status = if (result.state in setOf("offline", "revoke", "invalid", "failed")) link.status() else result
                linkNote = when (result.state) {
                    "unavailable" -> "Linked devices aren’t included on this build. Use the official draft option."
                    "storage" -> "Can’t open the linked-device store. Check free space and Linked devices in WhatsApp."
                    "offline", "revoke" -> "Couldn’t reach WhatsApp. Check Linked devices there before trying again."
                    "invalid" -> "Use your full WhatsApp number with country code."
                    "failed" -> "Couldn’t create a code. Check the number, connection and Linked devices in WhatsApp."
                    "idle" -> "No active link on this phone. Verify your devices in WhatsApp."
                    else -> ""
                }
            } finally { linkBusy = false }
        }
    }
    Page("WhatsApp", back, { RoundAction(Icons.Share, "Open WhatsApp") { context.launchApp("com.whatsapp") } }) {
        val item = draft
        if (item != null) {
            DraftPreview(item, busy, confirm = {
                if (!busy) {
                    busy = true
                    note = "Working…"
                    scope.launch {
                        try {
                            note = box.confirmOnScreen(item.ticket)
                            who = ""
                            body = ""
                        } finally { busy = false }
                    }
                }
            }, cancel = {
                box.discard(item.ticket)
                note = "Cancelled. Nothing was sent."
            })
        } else {
            Group {
                Detail(Icons.Chat, if (status.linked) "Linked device · •••• ${status.last}" else "Send with WhatsApp",
                    if (status.linked) "Review each message in Prism or confirm by voice."
                    else "Prism prepares the draft. You tap Send in WhatsApp.", tint = Mint)
            }
            Field("Contact name or full number", who, { who = it.take(120) })
            Field("Message", body, { body = it.take(2000) }, lines = 5)
            Action(if (busy) "Working…" else "Review message", icon = Icons.Chat,
                enabled = who.isNotBlank() && body.isNotBlank() && !busy && !linkBusy) {
                busy = true
                note = ""
                scope.launch {
                    try {
                        val result = box.prepare(who, body)
                        if (box.draft.value == null) note = result
                    } finally { busy = false }
                }
            }
        }
        if (note.isNotBlank()) Note(note, color = Ice)
        Section("Hands-free messages")
        Note("Try “Hey Meta, WhatsApp Alex saying I’m on my way.” For prompts, say “Hey Meta, send a WhatsApp message.” Listen to the readback before saying “send it” or “cancel”. Voice sending needs a linked device or an eligible notification. Live audio has no message commands.")
        if (route != Route.DIRECT) {
            Detail(Icons.Ear, "Hands-free with Prism", "Detect “Hey Meta” on this phone.") { open(HandsFreeKey) }
            Detail(Icons.Glasses, "Use Meta AI", "End the Prism session and enable Meta’s wake phrase to use your official WhatsApp link.") {
                context.launchApp(META_PACKAGE)
            }
        }
        Group {
            Detail(Icons.People, if (contacts) "Contacts allowed" else "Use contact names",
                if (contacts) "Names are matched on this phone." else "Optional if you use full phone numbers.") {
                when {
                    contacts -> open(PhoneAccessKey)
                    denied -> openAppPage(context)
                    else -> request.launch(Need.CONTACTS.ask(context))
                }
            }
            Rule()
            Detail(Icons.Bell, if (listener) "Notification access enabled" else "Reply to notifications",
                "Say “reply to Alex on WhatsApp saying …” for a matching notification. Android grants access to notifications across apps.") {
                if (listener) open(PhoneAccessKey) else openListenerPage(context)
            }
        }
        Section("Linked device")
        when {
            linkBusy || status.state == "loading" -> Note("Checking the connection…")
            status.linked -> {
                Note("Linked to the number ending in ${status.last}. This unofficial link can send one-to-one text messages from your account.")
                Action("Unlink device", danger = true, enabled = !busy) { action = LinkAction.UNLINK }
                Action("Forget local session", primary = false, enabled = !busy) { action = LinkAction.FORGET }
            }
            status.state == "waiting" -> {
                if (code.isNotBlank()) {
                    Group {
                        Text(code, Modifier.fillMaxWidth().padding(16.dp), textAlign = TextAlign.Center,
                            style = Visor.type.title, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, color = Mint)
                    }
                    Note("In WhatsApp, choose Linked devices → Link a device → Link with phone number instead. Enter this code only on your own phone. It expires shortly. Never share it.")
                    Action("Open WhatsApp") { context.launchApp("com.whatsapp") }
                } else Note("A link is pending. If you lost the code, cancel it and request a new one.")
                Action("Cancel pairing", primary = false) { runLink { link.cancel() } }
            }
            status.state == "storage" -> {
                Note("Check your device list in WhatsApp before clearing this phone’s session.")
                Action("Forget local session", danger = true) { action = LinkAction.FORGET }
            }
            status.state == "unavailable" -> Note("Use WhatsApp drafts on this device.")
            showLink -> {
                Note("Use your own WhatsApp number, including + and the country code. The linked device may appear as Chrome (Android).")
                Field("Your WhatsApp number", number, { number = it.take(28) }, type = KeyboardType.Phone)
                Action("Request pairing code", enabled = !busy && number.isNotBlank()) {
                    val digits = box.international(number)
                    if (!number.trim().startsWith("+") || digits == null) linkNote = "Enter your number starting with + and the country code."
                    else runLink { link.pair(digits) }
                }
                Action("Cancel", primary = false) { showLink = false; number = ""; linkNote = "" }
            }
            else -> {
                Note("Optional and unofficial. A linked device can send messages and receive account data. WhatsApp may restrict your account. Normal drafts work without a link.")
                Action("Link my WhatsApp", icon = Icons.Plug, primary = false, enabled = !busy) { action = LinkAction.AGREE }
            }
        }
        if (linkNote.isNotBlank()) Note(linkNote, color = Ice)
        Detail(Icons.Info, "About unofficial apps") {
            context.launchSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://faq.whatsapp.com/378279804439436")))
        }
    }
    action?.let { decision ->
        val (title, text, button) = when (decision) {
            LinkAction.AGREE -> Triple("Link an unofficial device?",
                "Prism uses Whatsmeow on this phone. A linked device has account access, including messages. Session keys stay in app storage. WhatsApp may limit or block the account. You can revoke access in Linked devices.", "I understand")
            LinkAction.UNLINK -> Triple("Unlink this device?", "Prism will ask WhatsApp to sign this device out. Your messages stay in WhatsApp.", "Unlink")
            LinkAction.FORGET -> Triple("Remove the local session?", "This removes the keys on this phone only. Revoke the device separately in WhatsApp under Linked devices.", "Forget")
        }
        AlertDialog(onDismissRequest = { action = null }, title = { Text(title) }, text = { Text(text) },
            confirmButton = { TextButton(onClick = {
                action = null
                when (decision) {
                    LinkAction.AGREE -> { showLink = true; linkNote = "" }
                    LinkAction.UNLINK -> runLink { link.unlink() }
                    LinkAction.FORGET -> runLink { link.forget() }
                }
            }) { Text(button) } },
            dismissButton = { TextButton(onClick = { action = null }) { Text("Cancel") } })
    }
}

@Composable
internal fun DraftPreview(draft: Draft, busy: Boolean, confirm: () -> Unit, cancel: () -> Unit) {
    Group {
        Column(Modifier.fillMaxWidth().padding(19.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Note(when (draft.destination) {
                Destination.APP -> "Open a draft in WhatsApp"
                Destination.LINK -> "Send from •••• ${draft.account}"
                Destination.NOTIFICATION -> "Reply to a notification"
            }, color = Mint)
            Text(draft.to, color = White, style = Visor.type.heading)
            if (draft.number.isNotEmpty() && draft.to != "+${draft.number}") Note("+${draft.number}")
            HorizontalDivider(color = RowLine)
            Text(draft.body, color = White, style = Visor.type.body)
        }
    }
    Action(if (draft.destination == Destination.APP) "Continue in WhatsApp" else "Send now",
        icon = Icons.Send, enabled = !busy, onClick = confirm)
    Action("Cancel", primary = false, enabled = !busy, onClick = cancel)
}
