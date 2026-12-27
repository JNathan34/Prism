package com.macedonga.visor.media

import com.macedonga.visor.settings.Need
import com.macedonga.visor.prism.LocalPermissionRequests
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.provider.Settings
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.macedonga.visor.core.media.LiveWifi
import com.macedonga.visor.core.media.lanReachable
import com.macedonga.visor.core.media.localNetworkAllowed
import com.macedonga.visor.core.media.wifiDirectAllowed
import com.macedonga.visor.core.media.wifiIsOn
import com.macedonga.visor.shared.LiveHost

/** The Live on Android: the shared screen, with the permissions, the Wi-Fi panel and the window only this phone has. */
@Composable
fun LiveRoute(onClose: (streamed: Boolean) -> Unit, onSettings: () -> Unit, onOpen: () -> Unit, model: LiveViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val activity = LocalActivity.current as? ComponentActivity
    val pip = rememberInPip(activity)

    fun checkAllowed(wifi: LiveWifi) = if (wifi == LiveWifi.DIRECT) wifiDirectAllowed(context) else localNetworkAllowed(context)

    var allowed by remember { mutableStateOf(checkAllowed(model.settings.value.wifi)) }
    val access = LocalPermissionRequests.current
    fun review(wifi: LiveWifi) {
        access.request(if (wifi == LiveWifi.DIRECT) Need.WIFI else Need.NETWORK) { ok ->
            allowed = checkAllowed(model.settings.value.wifi)
            if (ok && allowed) model.start()
        }
    }
    val video = rememberLiveVideo(model.live)
    LiveScreen(
        model,
        LiveHost(
            video = video,
            allowed = allowed,
            check = { wifi -> checkAllowed(wifi).also { allowed = it } },
            ask = ::review,
            onAllow = { review(model.settings.value.wifi) },
            wifiOn = { wifi -> if (wifi == LiveWifi.NETWORK) lanReachable(context) else wifiIsOn(context) },
            onWifi = { runCatching { context.startActivity(Intent(Settings.Panel.ACTION_WIFI)) } },
            pip = pip,
            inPip = { activity?.isInPictureInPictureMode == true },
            window = { live, closing ->
                // Leaving the app goes to picture in picture.
                LaunchedEffect(activity, live) {
                    activity?.setPictureInPictureParams(
                        PictureInPictureParams.Builder().setAspectRatio(Rational(9, 16)).setAutoEnterEnabled(live).setSeamlessResizeEnabled(true).build(),
                    )
                }
                DisposableEffect(activity) {
                    onDispose { activity?.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) }
                }
                Immersive(activity, hidden = !closing)
            },
        ),
        onClose, onSettings, onOpen,
    )
}

/** The Live's settings on Android. */
@Composable
fun LiveSettingsRoute(model: LiveViewModel = hiltViewModel()) = LiveSettingsScreen(model)

@Composable
private fun rememberInPip(activity: ComponentActivity?): Boolean {
    var pip by remember { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { pip = it.isInPictureInPictureMode }
        activity?.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity?.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return pip
}

/** Full screen and awake, upright, with the bars out of the way until a swipe brings them; back while [hidden] is false. */
@Composable
private fun Immersive(activity: ComponentActivity?, hidden: Boolean) {
    val view = LocalView.current
    LaunchedEffect(hidden) {
        val bars = activity?.window?.let { WindowCompat.getInsetsController(it, view) } ?: return@LaunchedEffect
        if (hidden) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.statusBars())
    }
    DisposableEffect(activity, view) {
        val window = activity?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        view.keepScreenOn = true
        val orientation = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose {
            bars?.show(WindowInsetsCompat.Type.systemBars())
            view.keepScreenOn = false
            if (orientation != null) activity.requestedOrientation = orientation
        }
    }
}
