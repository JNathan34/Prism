// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.macedonga.visor.MainActivity
import com.macedonga.visor.VisorApp
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

/** Launch the manifest activity with the production Hilt graph. No permissions, services, paired devices or logins. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [35], application = VisorApp::class, qualifiers = "w412dp-h892dp-port-xhdpi")
class AppLaunchTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun capture(name: String) {
        ui.waitForIdle()
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        val dst = File("build/screens/$name.png")
        dst.parentFile?.mkdirs()
        dst.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun firstLaunchAndProviderConnection() {
        ui.onNodeWithText("Meta AI").assertIsSelected()
        ui.onNodeWithText("Open Meta AI").assertIsDisplayed()
        capture("launch")
        ui.onNodeWithText("ChatGPT").performClick()
        ui.onNodeWithText("Sign in with ChatGPT").assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(Route.COMPANION, savedRoute(ui.activity))
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertFalse(view.connection.running.value)
            assertFalse(view.talk.state.value.active)
        }
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Set up ChatGPT").assertIsDisplayed()
        ui.onNodeWithText("All assistants").performClick()
        ui.onNodeWithText("Choose an assistant").assertIsDisplayed()
        capture("providers")
    }

    @Test fun noImplicitPairingOrMicrophoneAccess() {
        ui.onNodeWithText("Glasses").performClick()
        ui.onNodeWithText("Ray-Ban Meta Wayfarer").assertIsDisplayed()
        capture("glasses")
        if (!canEnroll) {
            ui.onNodeWithText("Use a Visor pairing").performScrollTo().performClick()
            ui.onNodeWithText("Choose encrypted backup").performScrollTo().assertIsDisplayed()
            ui.runOnIdle { assertEquals(Route.META, savedRoute(ui.activity)) }
            ui.onNodeWithContentDescription("Back").performClick()
        }
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("WhatsApp").performClick()
        ui.onNodeWithText("Review message").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithText("Talk").performClick()
        ui.onNodeWithText("Set up ChatGPT").assertIsDisplayed()
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertEquals(Route.META, view.mode.route.value)
            assertFalse(view.talk.state.value.active)
            assertFalse(view.connection.running.value)
        }
    }

    @Test fun offlineNoticesAndSettingsAreReachable() {
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithText("About Prism").performScrollTo().performClick()
        ui.onNodeWithText("Licences and notices").performScrollTo().performClick()
        ui.waitUntil(timeoutMillis = 12_000) {
            ui.onAllNodesWithText("GNU AFFERO GENERAL PUBLIC LICENSE", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("GNU AFFERO GENERAL PUBLIC LICENSE", substring = true).assertIsDisplayed()
        ui.runOnIdle { assertEquals(Route.META, savedRoute(ui.activity)) }
    }
}
