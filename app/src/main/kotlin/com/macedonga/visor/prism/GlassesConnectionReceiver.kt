// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothLeAudio
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.IntentCompat
import com.macedonga.visor.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A system Bluetooth event may wake the app after a reboot. It cannot give the app microphone
 * access. While the service is running it simply refreshes the route. Otherwise offer a user tap.
 */
@AndroidEntryPoint
class GlassesConnectionReceiver : BroadcastReceiver() {
    @Inject lateinit var controller: TalkController

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val auto = AutoListen(app)
        val grant = auto.read() ?: return
        // A reboot or APK update can leave an already-connected headset with no new ACL event.
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (!controller.state.value.active) checkForReminder(app, auto, grant)
            return
        }
        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            ?: return
        if (headsetIdentity(device.address) != grant.headset.address) return
        val profile = intent.action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED ||
            (Build.VERSION.SDK_INT >= 33 && intent.action == BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
        val lost = when {
            profile -> when (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)) {
                BluetoothProfile.STATE_CONNECTED -> false
                BluetoothProfile.STATE_DISCONNECTING, BluetoothProfile.STATE_DISCONNECTED -> true
                else -> return
            }
            intent.action == BluetoothDevice.ACTION_ACL_CONNECTED -> false
            intent.action == BluetoothDevice.ACTION_ACL_DISCONNECTED -> true
            else -> return
        }
        controller.reminderCheck?.cancel()
        if (lost) auto.dismissReminder()
        if (controller.state.value.active) {
            // Losing a BLE side link need not mean losing a classic headset. Consult Android’s
            // current media devices on ACL changes. A media-profile disconnect stops audio immediately.
            controller.connectionChanged?.invoke(when {
                !profile -> ConnectionSignal.REFRESH
                lost -> ConnectionSignal.PROFILE_LOST
                else -> ConnectionSignal.PROFILE_CONNECTED
            })
            return
        }
        if (!lost) checkForReminder(app, auto, grant)
    }

    private fun checkForReminder(app: Context, auto: AutoListen, grant: AutoGrant) {
        if (grant.paused || !auto.allowed()) return
        controller.reminderCheck?.cancel()
        val pending = goAsync()
        controller.reminderCheck = CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                // Android can advertise the headset seconds before the media audio port exists.
                for (waitMs in listOf(0L, 400L, 800L, 1_600L, 2_400L)) {
                    delay(waitMs)
                    if (controller.state.value.active || grant != auto.read() || !auto.allowed()) break
                    if (grant.headset.audio(audioChoices(app)) != null) {
                        offerResume(app, grant)
                        break
                    }
                }
            } finally {
                pending?.finish()
            }
        }
    }
}

@SuppressLint("MissingPermission") // auto.allowed checks POST_NOTIFICATIONS and the channel.
internal fun offerResume(context: Context, grant: AutoGrant) {
    val auto = AutoListen(context)
    if (grant.paused || grant != auto.read() || !auto.allowed() ||
        grant.headset.audio(audioChoices(context)) == null) return
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(voiceChannel())
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    val resume = PendingIntent.getForegroundService(context, 85,
        Intent(context, TalkService::class.java).setAction(AutoListen.RESUME)
            .setIdentifier(grant.token).putExtra(AutoListen.TOKEN, grant.token), flags)
    val disable = controlAction(context, grant, AutoListen.DISABLE)
    val notification = Notification.Builder(context, "prism_voice")
        .setSmallIcon(R.drawable.ic_stat_visor).setOnlyAlertOnce(true)
        .setContentTitle("Glasses connected · Mic off")
        .setContentText("Tap to resume “${Personalisation.read(context).phrase}” with the phone mic.")
        .setContentIntent(resume).setAutoCancel(true)
        .addAction(Notification.Action.Builder(null, "Resume listening", resume).build())
        .addAction(Notification.Action.Builder(null, "Turn off", disable).build())
        .build()
    runCatching { manager.notify(AutoListen.REMINDER, notification) }
}

/** Different verbs and grants get different immutable actions, including during rapid double taps. */
internal fun controlAction(context: Context, grant: AutoGrant, action: String): PendingIntent {
    val resume = action == AutoListen.UNPAUSE
    val intent = Intent(context, if (resume) TalkService::class.java else AutoControlReceiver::class.java)
        .setAction(action).setIdentifier(grant.token).putExtra(AutoListen.TOKEN, grant.token)
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    return if (resume) PendingIntent.getForegroundService(context, 86, intent, flags)
    else PendingIntent.getBroadcast(context, 86, intent, flags)
}

@AndroidEntryPoint
class AutoControlReceiver : BroadcastReceiver() {
    @Inject lateinit var controller: TalkController

    override fun onReceive(context: Context, intent: Intent) {
        val auto = AutoListen(context)
        val grant = auto.read() ?: return
        if (grant.token != intent.getStringExtra(AutoListen.TOKEN)) return
        val state = controller.state.value
        when (intent.action) {
            AutoListen.DISABLE -> {
                auto.clear()
                if (state.automatic) controller.stop()
            }
            AutoListen.PAUSE -> {
                auto.dismissReminder()
                if (state.automatic && !state.muted) controller.toggleMute()
                else auto.pause(grant.token, true)
            }
        }
    }
}

internal fun voiceChannel() =
    NotificationChannel("prism_voice", "Voice sessions", NotificationManager.IMPORTANCE_LOW)
