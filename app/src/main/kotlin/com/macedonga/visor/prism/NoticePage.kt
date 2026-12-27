// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.app.NotificationManager
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.PhoneAccessKey
import com.macedonga.visor.connection.GlassesService
import com.macedonga.visor.settings.Need
import com.macedonga.visor.ui.VisorIcons as Icons

@Composable
internal fun NoticePage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val state = glassesState(view)
    val notice by view.notices.choice.collectAsStateWithLifecycle()
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    var available by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        GlassesService.createNotificationChannel(context)
        granted = Need.NOTIFY.granted(context)
        available = manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(GlassesService.CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
        onPauseOrDispose {}
    }
    Page("Notifications", back) {
        Group {
            PrismToggle("Battery status", "Show the latest charge in the notification panel.",
                notice.enabled, { Icon(Icons.Battery, null, Modifier.size(24.dp), tint = White) }) {
                view.notices.save(notice.copy(enabled = it))
            }
        }
        if (notice.enabled) {
            Section("Show battery for")
            Group {
                Column(Modifier.selectableGroup()) {
                    for ((i, display) in BatteryDisplay.entries.withIndex()) {
                        if (i != 0) Rule(18.dp)
                        Option(when (display) {
                            BatteryDisplay.BOTH -> "Glasses and case"
                            BatteryDisplay.FRAMES -> "Glasses only"
                            BatteryDisplay.CASE -> "Case only"
                        }, display == notice.display) {
                            view.notices.save(notice.copy(display = display))
                        }
                    }
                }
            }
            Group {
                PrismToggle("Quick buttons", "Open Gallery or My glasses.",
                    notice.actions, { Icon(Icons.Apps, null, Modifier.size(24.dp), tint = White) }) {
                    view.notices.save(notice.copy(actions = it))
                }
            }
            val current = notice.reading(state.battery, state.charging, state.case, state.connected)
            Note(current ?: "Battery levels appear when your glasses report them. Case updates can take longer.")
        }
        if (!granted) {
            Detail(Icons.Bell, "Notifications are off", "Allow notifications in Permissions.") { open(PhoneAccessKey) }
        } else {
            if (!available) Note("Android has hidden the connection notification.")
            else Note("Android keeps a quiet connection notice while Prism runs. You can hide it in Android settings.")
            Group {
                MenuRow(Icons.Bell, "Android notification settings") {
                    context.launchSafely(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, GlassesService.CHANNEL_ID))
                }
            }
        }
    }
}