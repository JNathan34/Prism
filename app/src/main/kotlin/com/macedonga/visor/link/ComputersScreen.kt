package com.macedonga.visor.link

import com.macedonga.visor.settings.Need
import com.macedonga.visor.prism.LocalPermissionRequests
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macedonga.visor.computers.ComputersPage
import com.macedonga.visor.computers.ComputersPageModel
import com.macedonga.visor.core.media.localNetworkAllowed
import com.macedonga.visor.res.Res
import com.macedonga.visor.res.computers_other_code
import com.macedonga.visor.res.computers_network_denied
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class ComputersModel @Inject constructor(door: DesktopDoor) : ViewModel() {
    val page = ComputersPageModel(door, viewModelScope)
}

/** Read the selected QR image locally. The app never takes over the phone's camera. */
@Composable
fun ComputersScreen(model: ComputersModel = hiltViewModel()) {
    val context = LocalContext.current
    val access = LocalPermissionRequests.current
    val page = model.page
    val scope = rememberCoroutineScope()
    val image = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val code = withContext(Dispatchers.IO) { readComputerCode(context, uri) }
            if (code == null || !page.door.read(code)) page.say(Res.string.computers_other_code)
        }
    }

    ComputersPage(
        page,
        onLink = { image.launch(arrayOf("image/*")) },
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
}
