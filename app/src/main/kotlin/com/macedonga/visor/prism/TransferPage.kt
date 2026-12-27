// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macedonga.visor.core.identity.IdentityBundle
import com.macedonga.visor.settings.WrongPassphraseException
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun TransferPage(view: PrismViewModel, back: () -> Unit) {
    PrivateScreen()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pairs by view.pairs.stored.collectAsStateWithLifecycle()
    // Sensitive values belong to this screen only. Never save them in navigation or instance state.
    var file by remember { mutableStateOf<Uri?>(null) }
    var password by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<IdentityBundle?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            preview?.privateKeyPem?.fill(0)
            password = ""
        }
    }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected ->
        if (selected != null) {
            file = selected
            password = ""
            message = ""
        }
    }
    Page("Visor pairing", back) {
        val bundle = preview
        when {
            saved -> {
                Detail(Icons.Check, "Pairing saved", "Meta keeps control until you choose Switch to Prism.", Mint)
                Note("Remove the temporary backup from your phone and its recycle bin once you no longer need it. It may contain account keys.")
                Action("Back to glasses", icon = Icons.Glasses, onClick = back)
            }
            !pairs.isNullOrEmpty() -> {
                Detail(Icons.Glasses, "Already paired", "A transfer can’t replace an existing pairing. Manage the saved glasses first.")
                Action("Go back", onClick = back)
            }
            bundle != null -> {
                Detail(Icons.Glasses, "Glasses ending in " + bundle.serial.takeLast(4),
                    "Only this pairing will be stored on this phone. Your sign-ins, other pairs and settings stay as they are.")
                Note("This does not connect to the glasses yet. Before switching, choose an assistant and test it with Talk.")
                Action(if (busy) "Saving…" else "Save pairing", enabled = !busy, icon = Icons.Shield) {
                    busy = true
                    message = ""
                    scope.launch {
                        try {
                            view.transfer.save(bundle)
                            saved = true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            message = "The pairing couldn’t be saved. Unlock your phone and check the saved glasses."
                        } finally {
                            bundle.privateKeyPem.fill(0)
                            preview = null
                            busy = false
                        }
                    }
                }
                Action("Cancel", enabled = !busy, primary = false, onClick = back)
            }
            else -> {
                Note("Optional direct control", color = Ice)
                Note("Keep Meta in charge and use Bluetooth Talk to skip this step. Direct control in this build needs your own pairing from Visor.")
                Group {
                    Detail(Icons.Download, "1   Set up in Visor", "Import photos in Meta AI first. Pair in the published Visor app on this phone. Switching can require pairing again.") {
                        context.launchSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/macedonga/visor/releases/latest")))
                    }
                    Rule()
                    Detail(Icons.Archive, "2   Back up in Visor", "In Back up and restore, turn on Include keys and accounts. Save with a passphrase. Disconnect Visor.")
                    Rule()
                    Detail(Icons.Shield, "3   Review the pairing", "Choose your encrypted file. Prism opens it locally and only keeps the active pairing if you confirm.")
                }
                Action(if (file == null) "Choose encrypted backup" else "Choose a different file",
                    enabled = !busy, icon = Icons.Archive, primary = file == null) {
                    choose.launch(arrayOf("*/*"))
                }
                if (file != null) {
                    Field("Backup passphrase", password, { if (!busy) password = it }, hidden = true, type = KeyboardType.Password)
                    Action(if (busy) "Checking…" else "Review pairing", enabled = !busy && password.isNotEmpty()) {
                        val uri = file ?: return@Action
                        busy = true
                        message = ""
                        val passphrase = password.toCharArray()
                        password = ""
                        scope.launch {
                            try {
                                preview = view.transfer.preview(uri, passphrase)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: WrongPassphraseException) {
                                message = "Incorrect passphrase or damaged file. Check both and try again."
                            } catch (e: PairingIssue) {
                                message = e.reason
                            } catch (_: Exception) {
                                message = "Unable to read this pairing. Choose an encrypted Android backup from Visor."
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            }
        }
        if (message.isNotEmpty()) Note(message, color = Lilac)
    }
}
