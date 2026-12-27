package com.macedonga.visor.link

import com.macedonga.visor.settings.Need
import com.macedonga.visor.prism.LocalPermissionRequests
import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macedonga.visor.computers.ComputersPage
import com.macedonga.visor.computers.ComputersPageModel
import com.macedonga.visor.core.media.localNetworkAllowed
import com.macedonga.visor.res.Res
import com.macedonga.visor.res.computers_camera_denied
import com.macedonga.visor.res.computers_network_denied
import com.macedonga.visor.ui.allows
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class ComputersModel @Inject constructor(door: DesktopDoor) : ViewModel() {
    val page = ComputersPageModel(door, viewModelScope)
}

/** The computers Visor is linked with, on the shared page; Android's camera reads the code. */
@Composable
fun ComputersScreen(model: ComputersModel = hiltViewModel()) {
    val context = LocalContext.current
    val access = LocalPermissionRequests.current
    val page = model.page
    var scanning by rememberSaveable { mutableStateOf(false) }

    ComputersPage(
        page,
        onLink = {
            if (context.allows(Manifest.permission.CAMERA)) scanning = true
            else access.request(Need.CAMERA) { if (it) scanning = true else page.say(Res.string.computers_camera_denied) }
        },
        onAccept = { code ->
            if (localNetworkAllowed(context)) {
                page.accept(code)
            } else {
                page.hold(code)
                access.request(Need.NETWORK) {
                    if (it) page.acceptHeld() else page.say(Res.string.computers_network_denied)
                }
            }
        },
    )

    if (scanning) {
        BackHandler { scanning = false }
        CodeScanner(
            onRead = { text -> page.door.read(text).also { if (it) scanning = false } },
            onClose = { scanning = false },
        )
    }
}
