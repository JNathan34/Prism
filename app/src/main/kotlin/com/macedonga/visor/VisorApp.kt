package com.macedonga.visor

import android.app.Application
import com.macedonga.visor.link.DesktopDoor
import com.macedonga.visor.outside.KitHost
import com.macedonga.visor.prism.retirePhoneListener
import com.macedonga.visor.connection.GlassesService
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/** Activates the local integration hosts. Prism does not subscribe to the upstream release feed. */
@HiltAndroidApp
class VisorApp : Application() {

    @Inject
    lateinit var kit: KitHost

    @Inject
    lateinit var computers: DesktopDoor

    override fun onCreate() {
        super.onCreate()
        retirePhoneListener()
        GlassesService.restorePause(this)
        // Keep transcripts and device traffic out of debug logs by default.
        // No upstream APK checks. Prism has its own package and signing key.
        kit.start()
        computers.start()
    }
}
