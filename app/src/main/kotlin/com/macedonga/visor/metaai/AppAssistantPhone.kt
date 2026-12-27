package com.macedonga.visor.metaai

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.macedonga.visor.core.media.localNetworkAllowed
import com.macedonga.visor.settings.Need
import com.macedonga.visor.prism.LocalPermissionRequests
import com.macedonga.visor.settings.rememberOnResume
import com.macedonga.visor.ui.copy
import com.macedonga.visor.ui.paste
import java.io.File

/** The assistant's pages on Android: Custom Tabs, the clipboard, the share sheet, the permissions and the speech recogniser. */
class AppAssistantPhone(private val context: Context) : AssistantPhone {

    override fun browse(url: String) {
        val uri = Uri.parse(url)
        runCatching {
            CustomTabsIntent.Builder().setShowTitle(true).setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK).build().launchUrl(context, uri)
        }.onFailure {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    override fun copy(text: String, label: String) = copy(context, text, label)

    override fun paste(): String? = paste(context)

    override fun share(text: String, photo: String?) {
        val intent = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, text)
        val file = photo?.let(::File)?.takeIf { it.exists() }
        if (file != null) {
            intent.type = "image/jpeg"
            intent.putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(context, context.packageName + ".files", file))
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            intent.type = "text/plain"
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    @Composable
    override fun language(): String = LocalConfiguration.current.locales[0].toLanguageTag()

    @Composable
    override fun composerMic(onRefused: () -> Unit): Access {
        val access = LocalPermissionRequests.current
        var allowed by rememberOnResume { Need.MIC.granted(context) }
        return Access(allowed) {
            access.request(Need.MIC) { ok -> allowed = ok; if (!ok) onRefused() }
        }
    }

    @Composable
    override fun settingsMic(): Access = composerMic {}

    @Composable
    override fun askMicThen(then: () -> Unit): () -> Unit {
        val next by rememberUpdatedState(then)
        val access = LocalPermissionRequests.current
        return { if (Need.MIC.granted(context)) next() else access.request(Need.MIC) { if (it) next() } }
    }

    @Composable
    override fun localNetwork(onGranted: () -> Unit): Access {
        val access = LocalPermissionRequests.current
        val granted by rememberUpdatedState(onGranted)
        var allowed by remember { mutableStateOf(localNetworkAllowed(context)) }
        fun refresh() {
            val now = localNetworkAllowed(context)
            val changed = now && !allowed
            allowed = now
            if (changed) granted()
        }
        LifecycleResumeEffect(Unit) {
            refresh()
            onPauseOrDispose { }
        }
        return Access(allowed) { access.request(Need.NETWORK) { refresh() } }
    }

    override suspend fun reachesLocalNetwork(url: String): Boolean = com.macedonga.visor.settings.reachesLocalNetwork(url)

    @Composable
    override fun rememberEars(listener: HeldEars.Listener): HeldEars = remember { PhoneEars(context, listener) }
}

/** The assistant's pages under [content] run on this phone. */
@Composable
fun WithAssistantPhone(content: @Composable () -> Unit) {
    val context = LocalContext.current
    CompositionLocalProvider(LocalAssistantPhone provides remember(context) { AppAssistantPhone(context) }, content = content)
}
