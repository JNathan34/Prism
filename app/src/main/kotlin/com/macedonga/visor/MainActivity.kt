package com.macedonga.visor

import com.macedonga.visor.prism.directGlasses
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.macedonga.visor.core.identity.IdentityStore
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.mutableStateOf
import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.link.DesktopDoor
import com.macedonga.visor.log.EventLog
import com.macedonga.visor.phone.observeCompanions
import com.macedonga.visor.settings.AiConsentAsk
import com.macedonga.visor.update.Updates
import com.macedonga.visor.update.openLink
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/** Hosts every screen; notifications, shortcuts and the tile open their place here. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var updates: Updates
    @Inject lateinit var log: EventLog
    @Inject lateinit var identities: IdentityStore
    @Inject lateinit var computers: DesktopDoor
    @Inject lateinit var assistant: AssistantConfigStore

    /** Places to open, from a notification: each is taken once. */
    private val opens = Channel<String>(Channel.CONFLATED)

    // The demo, in memory only: a new launch opens on the welcome again.
    private val demo = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = dark, navigationBarStyle = dark)
        val open = if (savedInstanceState == null) intent?.let { it.getStringExtra(EXTRA_OPEN) ?: computerOf(it) } else null
        open?.let(::take)
        setContent {
            com.macedonga.visor.prism.PrismStyle {
                if (demo.value) DemoRoute(onLeave = { demo.value = false })
                else {
                    VisorNav(opens.receiveAsFlow(), onDemo = { demo.value = true })
                    AiConsentAsk(assistant)
                }
            }
        }
    }

    // Also after the system's association dialog, which returns here.
    override fun onResume() {
        super.onResume()
        if (demo.value || !directGlasses()) return
        lifecycleScope.launch(Dispatchers.IO) {
            val address = runCatching { identities.chosen()?.glassesAddress }.getOrNull() ?: return@launch
            observeCompanions(this@MainActivity, log, address)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        (intent.getStringExtra(EXTRA_OPEN) ?: computerOf(intent))?.let(::take)
    }

    // A computer's code, read by a camera app or opened from the site: the Computers page asks whether to link it.
    private fun computerOf(intent: Intent): String? =
        intent.takeIf { it.action == Intent.ACTION_VIEW }?.dataString?.takeIf(computers::read)?.let { OPEN_COMPUTERS }

    // The update notification comes here, not to the browser: a PendingIntent stays explicit.
    private fun take(open: String) {
        if (open == OPEN_UPDATE) updates.newer.value?.let { openLink(this, it.url) } else opens.trySend(open)
    }

    companion object {
        const val OPEN_UPDATE = "update"
        const val EXTRA_OPEN = "open"
        const val OPEN_GALLERY = "gallery"
        const val OPEN_HOME = "prism_home"
        const val OPEN_GLASSES = "prism_glasses"
        const val OPEN_LIVE = "live"
        const val OPEN_META_AI = "metaai"
        const val OPEN_ACCOUNTS = "accounts"
        const val OPEN_COMPUTERS = "computers"
    }
}
