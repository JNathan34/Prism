package com.macedonga.visor.connection

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.macedonga.visor.core.identity.IdentityStore
import com.macedonga.visor.log.EventLog
import com.macedonga.visor.phone.observeCompanions
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * A reboot or update can leave the glasses already in range, without a new presence event.
 * Starts the connection again, as [GlassesPresence] does, and asks Android for the presence once more.
 */
@AndroidEntryPoint
class AfterUpdate : BroadcastReceiver() {

    @Inject lateinit var store: IdentityStore

    @Inject lateinit var log: EventLog

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_BOOT_COMPLETED)) return
        if (GlassesService.stoppedByUser) return
        if (com.macedonga.visor.prism.savedRoute(context) != com.macedonga.visor.prism.Route.DIRECT) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val glasses = store.chosen()?.glassesAddress ?: return@launch
                if (!GlassesService.stoppedByUser) {
                    runCatching { observeCompanions(context, log, glasses) }
                    GlassesService.resumeIfAllowed(context)
                }
            } catch (_: Exception) {
                log.add("Waiting for the next glasses connection")
            } finally {
                pending.finish()
            }
        }
    }
}
