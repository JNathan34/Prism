// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.edit
import com.macedonga.visor.MainActivity
import com.macedonga.visor.R
import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.ui.allows
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** The tile can open a microphone only through a private activity after a user tap and unlock. */
@AndroidEntryPoint
class TalkTile : TileService() {
    @Inject lateinit var talk: TalkController
    @Inject lateinit var store: AssistantConfigStore

    override fun onStartListening() {
        val tile = qsTile ?: return
        val active = talk.state.value.active
        tile.label = getString(R.string.prism_talk)
        val wake = getSharedPreferences("quick_talk", Context.MODE_PRIVATE).contains("wake")
        tile.subtitle = when {
            savedRoute(this) == Route.PHONE_GEMINI -> if (geminiLauncher() != null) "Open Gemini" else "Gemini settings"
            talk.state.value.automatic -> "Turn off auto-listening"
            active -> "End conversation"
            wake -> Personalisation.read(this).phrase
            else -> store.config.value.provider.label
        }
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val action = {
            if (talk.state.value.active) {
                talk.stop()
                onStartListening()
            } else {
                val intent = Intent(this, TileTalkActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY)
                if (Build.VERSION.SDK_INT >= 34) {
                    startActivityAndCollapse(PendingIntent.getActivity(this, 311, intent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(intent)
                }
            }
        }
        if (isLocked) unlockAndRun(action) else action()
    }
}

/** No intent extras are accepted. Any missing permission, uncertain route or unconfigured model opens the picker. */
@AndroidEntryPoint
class TileTalkActivity : ComponentActivity() {
    @Inject lateinit var talk: TalkController
    @Inject lateinit var store: AssistantConfigStore
    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) { handled = true; finish() }
    }

    override fun onResume() {
        super.onResume()
        if (handled) return
        handled = true
        val config = store.config.value
        if (savedRoute(this) == Route.PHONE_GEMINI) {
            if (openPhoneGemini()) {
                finish()
                return
            }
        } else if (!talk.state.value.active && savedRoute(this) != Route.META && config.enabled &&
            config.readyForVoice && store.allows(config.service) && allows(Manifest.permission.RECORD_AUDIO) &&
            allows(Manifest.permission.BLUETOOTH_CONNECT)) {
            val prefs = getSharedPreferences("quick_talk", Context.MODE_PRIVATE)
            val target = prefs.getString("headset", null)?.takeIf { prefs.getBoolean("phone_mic_approved", false) }
            val wake = WakeDuration.entries.firstOrNull { it.name == prefs.getString("wake", null) }
            val audio = audioChoices(this).singleOrNull { it.bluetooth && it.identity == target && target != null }
            // Only reuse the exact Bluetooth address the user marked, never another headset or the phone.
            if (audio != null && (!prefs.contains("wake") ||
                    (wake != null && canShowVoice(this) && savedRoute(this) == Route.COMPANION))) {
                talk.start(audio, live = false, wake = wake)
            }
        }
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_OPEN, "prism_talk"))
        finish()
    }
}

internal fun addTalkTile(context: Context, target: AudioChoice?, wake: WakeDuration? = null) {
    val settings = context.getSharedPreferences("quick_talk", Context.MODE_PRIVATE)
    val saved = target?.takeIf { it.bluetooth }?.identity
    settings.edit {
        putString("headset", saved)
        putBoolean("phone_mic_approved", saved != null)
        putString("wake", wake?.name.takeIf { saved != null })
    }
    fun tip(text: String) { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    if (Build.VERSION.SDK_INT < 33) {
        tip("Add Talk to Prism from Edit in Quick Settings.")
        return
    }
    runCatching {
        context.getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(context, TalkTile::class.java), context.getString(R.string.prism_talk),
            Icon.createWithResource(context, R.drawable.ic_stat_visor), context.mainExecutor
        ) { answer ->
            when (answer) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                    tip(if (saved != null) "Talk shortcut set to ${target.name}." else "The tile opens Talk.")
                else -> {
                    settings.edit {
                        remove("headset")
                        remove("wake")
                    }
                    tip("Add Talk to Prism from Edit in Quick Settings.")
                }
            }
        }
    }.onFailure { tip("Add Talk to Prism from Edit in Quick Settings.") }
}
