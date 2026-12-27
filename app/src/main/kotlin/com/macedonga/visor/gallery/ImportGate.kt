package com.macedonga.visor.gallery

import com.macedonga.visor.settings.Need
import com.macedonga.visor.prism.LocalPermissionRequests
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.macedonga.visor.core.media.wifiIsOn

/** Asks for the import permissions and Wi-Fi, then runs the import. */
@Composable
fun rememberImportGate(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    val access = LocalPermissionRequests.current
    var afterWifi by remember { mutableStateOf<(() -> Unit)?>(null) }
    // Still off when the panel closes, the import itself says so.
    val wifiPanel = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val go = afterWifi
        afterWifi = null
        go?.invoke()
    }
    return { go ->
        fun ready() {
            if (!wifiIsOn(context)) {
                afterWifi = go
                runCatching { wifiPanel.launch(Intent(Settings.Panel.ACTION_WIFI)) }
            } else go()
        }
        if (Need.NEARBY.granted(context) && Need.WIFI.granted(context)) ready()
        else access.request(Need.NEARBY, Need.WIFI) { if (it) ready() }
    }
}
