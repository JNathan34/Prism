// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import com.macedonga.visor.connection.GlassesService
import com.macedonga.visor.core.assistant.AssistantConfig
import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.connection.GlassesConnection
import com.macedonga.visor.core.media.LiveStream
import com.macedonga.visor.core.media.MediaImport
import com.macedonga.visor.pairs.Pairs
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** IDLE keeps the saved pairing intact and stops Prism's controller. Only DIRECT accepts turns. */
enum class Route { IDLE, DIRECT }

val Provider.label: String get() = when (this) {
    Provider.OPENAI_COMPATIBLE -> "Custom server"
    Provider.OPENAI -> "OpenAI API"
    else -> title
}

val AssistantConfig.readyForVoice: Boolean
    get() = hasModel && answerModel.isNotBlank() &&
        (provider != Provider.OPENAI_COMPATIBLE || baseUrl.isNotBlank())

private const val BOOK = "prism_routing"
private const val KEY = "route"

fun savedRoute(context: Context): Route {
    val name = context.getSharedPreferences(BOOK, Context.MODE_PRIVATE).getString(KEY, null)
    return if (name == Route.DIRECT.name) Route.DIRECT else Route.IDLE
}

/** A 0.6 media preference, even one with a matching name, is never an authenticated glasses identity. */
internal fun Context.retirePhoneListener() {
    val routing = getSharedPreferences(BOOK, Context.MODE_PRIVATE)
    if (routing.getBoolean("frames_only", false)) return
    getSharedPreferences("prism_headset", Context.MODE_PRIVATE).edit().clear().apply()
    getSystemService(android.app.NotificationManager::class.java)?.let {
        it.cancel(42)
        it.cancel(43)
    }
    routing.edit().putBoolean("prefer_gemini", routing.getString(KEY, "") == "PHONE_GEMINI")
        .putString(KEY, savedRoute(this).name).putBoolean("frames_only", true).apply()
}

fun Context.directGlasses() = savedRoute(this) == Route.DIRECT

@Singleton
class PrismMode @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: AssistantConfigStore,
    private val connection: GlassesConnection,
    private val pairs: Pairs,
    private val live: LiveStream,
    private val media: MediaImport,
    private val outbox: WhatsAppOutbox,
) {
    private val current = MutableStateFlow(savedRoute(context))
    val route = current.asStateFlow()

    init {
        val prefs = context.getSharedPreferences(BOOK, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("native_voice", false)) {
            val was = store.config.value
            if (prefs.getBoolean("prefer_gemini", false) || (!was.hasModel && was.provider == Provider.CHATGPT)) {
                store.switchProvider(Provider.GEMINI)
            }
            // Preserve intentionally chosen controller voices on upgrade. The previous portable
            // voices were selected for a different phone mode, and are now used on the frames.
            if (current.value != Route.DIRECT && was.tts == com.macedonga.visor.core.assistant.TtsPath.GLASSES) {
                store.update { it.copy(tts = com.macedonga.visor.core.assistant.TtsPath.PHONE, alwaysPhoto = false) }
            }
            prefs.edit().putBoolean("native_voice", true).apply()
        }
    }

    fun selectProvider(provider: Provider) {
        store.useAssistant(provider)
    }

    fun switch(to: Route): Boolean {
        if (to == Route.DIRECT) {
            remember(to)
            return true
        }
        if (current.value == Route.DIRECT && (live.usingWifi || media.importing.value)) {
            Toast.makeText(context, "Finish the import or end Live before disconnecting.", Toast.LENGTH_LONG).show()
            return false
        }
        remember(to)
        pairs.stopPeek()
        outbox.cancelVoice()
        if (connection.running.value || !GlassesService.stoppedByUser) GlassesService.disconnect(context)
        return true
    }

    private fun remember(next: Route) {
        context.getSharedPreferences(BOOK, Context.MODE_PRIVATE).edit().putString(KEY, next.name).apply()
        current.value = next
    }
}

fun Context.launchApp(packageName: String) {
    val intent = packageManager.getLaunchIntentForPackage(packageName)
    if (intent != null) launchSafely(intent)
    else Toast.makeText(this, "That app isn’t installed.", Toast.LENGTH_SHORT).show()
}

fun Context.launchSafely(intent: Intent): Boolean = runCatching {
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
}.getOrElse {
    Toast.makeText(this, "No app could open this on your phone.", Toast.LENGTH_LONG).show()
    false
}

fun Context.openBluetooth() = launchSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
