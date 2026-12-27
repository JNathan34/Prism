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

/** The wake-word session and phone audio are independent. Never acquire the former on first launch. */
enum class Route { META, COMPANION, DIRECT, PHONE_GEMINI }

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
    return Route.entries.firstOrNull { it.name == name } ?: Route.META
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

    fun selectProvider(provider: Provider) {
        if (current.value == Route.META || current.value == Route.PHONE_GEMINI) remember(Route.COMPANION)
        store.useAssistant(provider)
    }

    /** Changes require a tap. The persisted policy also covers sticky service and companion restarts. */
    fun switch(to: Route): Boolean {
        if (to == Route.DIRECT) {
            if (!store.config.value.enabled) store.update { it.copy(enabled = true) }
            remember(to)
            return true
        }
        if (current.value == Route.DIRECT && (live.usingWifi || media.importing.value)) {
            Toast.makeText(context, "Stop Live or finish importing before switching.", Toast.LENGTH_LONG).show()
            return false
        }
        remember(to)
        pairs.stopPeek()
        outbox.cancelVoice()
        if (connection.running.value || !GlassesService.stoppedByUser) GlassesService.disconnect(context)
        return true
    }

    private fun remember(next: Route) {
        if (next != current.value) PhotoShare.clear()
        if (next != Route.COMPANION) AutoListen(context).clear()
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
