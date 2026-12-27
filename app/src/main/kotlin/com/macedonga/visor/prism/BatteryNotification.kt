// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.macedonga.visor.MainActivity
import com.macedonga.visor.R
import com.macedonga.visor.connection.GlassesService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BatteryDisplay(val label: String) { BOTH("Both"), FRAMES("Glasses"), CASE("Case") }

data class BatteryNotice(
    val enabled: Boolean = true,
    val display: BatteryDisplay = BatteryDisplay.BOTH,
    val actions: Boolean = true,
) {
    fun reading(frames: Int?, charging: Boolean, case: Int?, live: Boolean): String? {
        if (!enabled) return null
        val parts = buildList {
            if (display != BatteryDisplay.CASE && frames != null && frames in 0..100) {
                add("Glasses $frames%" + if (live && charging) " charging" else "")
            }
            if (display != BatteryDisplay.FRAMES && case != null && case in 0..100) add("Case $case%")
        }
        if (parts.isEmpty()) return null
        return (if (live) "" else "Last seen  ·  ") + parts.joinToString("  ·  ")
    }
}

@Singleton
class BatteryNotices @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("prism_notice", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(BatteryNotice(
        enabled = prefs.getBoolean("enabled", true),
        display = BatteryDisplay.entries.firstOrNull { it.name == prefs.getString("display", "") } ?: BatteryDisplay.BOTH,
        actions = prefs.getBoolean("actions", true),
    ))
    val choice = state.asStateFlow()

    fun save(notice: BatteryNotice) {
        prefs.edit().putBoolean("enabled", notice.enabled).putString("display", notice.display.name)
            .putBoolean("actions", notice.actions).apply()
        state.value = notice
    }
}

/** Native Android styling follows the shade on One UI. No custom layout, sound, full screen intent or transcript. */
internal fun Context.batteryNotification(title: String, reading: String?, buttons: Boolean): Notification {
    fun open(id: Int, where: String): PendingIntent = PendingIntent.getActivity(
        this, id, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, where),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return Notification.Builder(this, GlassesService.CHANNEL_ID)
        .setContentTitle(title)
        .setContentText(reading)
        .setSmallIcon(R.drawable.ic_stat_visor)
        .setContentIntent(open(10, MainActivity.OPEN_HOME))
        .setOngoing(true)
        .setShowWhen(false)
        .setOnlyAlertOnce(true)
        .setCategory(Notification.CATEGORY_STATUS)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .apply {
            if (buttons) {
                addAction(Notification.Action.Builder(null, "Gallery", open(11, MainActivity.OPEN_GALLERY)).build())
                addAction(Notification.Action.Builder(null, "Glasses", open(12, MainActivity.OPEN_GLASSES)).build())
            }
        }.build()
}
