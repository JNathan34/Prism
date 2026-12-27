// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.graphics.Bitmap
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.macedonga.visor.MainActivity
import com.macedonga.visor.VisorApp
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.assistant.service
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.util.ReflectionHelpers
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

    @Test fun newPhoneCanReachHandsFreeWithoutVisorOrPermissions() {
        ui.onNodeWithText("Pair glasses with Prism").performScrollTo().performClick()
        ui.onNodeWithText("Pair glasses").assertIsDisplayed()
        ui.onNodeWithText("Allow Nearby devices").assertIsDisplayed()
        ui.onNodeWithText("Use a Visor pairing").assertDoesNotExist()
        capture("bluetooth")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Glasses").performClick()
        ui.onNodeWithText("Hands-free").performClick()
        ui.onNodeWithText("“Hey Meta”").assertIsDisplayed()
        ui.onNodeWithText("ChatGPT").assertIsDisplayed()
        ui.onNodeWithText("30 min").assertIsSelected()
        capture("handsfree")
        ui.onNodeWithText("Until stopped").performClick().assertIsSelected()
        ui.onNodeWithText("Start listening").assertDoesNotExist()
        ui.onNodeWithText("Choose glasses").performScrollTo().performClick()
        ui.onNodeWithText("Pair glasses").assertIsDisplayed()
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertEquals(Route.META, view.mode.route.value)
            assertNull(view.headset.target.value)
            assertFalse(view.talk.state.value.active)
            assertFalse(view.connection.running.value)
        }
    }

    private fun simulateCallAudio(address: String) {
        ui.runOnIdle {
            val app = ui.activity.application
            shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            shadowOf(app.getSystemService(BluetoothManager::class.java).adapter).setState(BluetoothAdapter.STATE_ON)
            val audio = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO).build()
            val port = ReflectionHelpers.getField<Any>(audio, "mPort")
            ReflectionHelpers.setField(port, "mAddress", address)
            ReflectionHelpers.setField(port, "mName", "Ray-Ban Meta 1234")
            shadowOf(app.getSystemService(AudioManager::class.java)).setAvailableCommunicationDevices(listOf(audio))
        }
        ui.onNodeWithText("Pair glasses with Prism").performScrollTo().performClick()
        ui.onNodeWithText("Connected for calls").assertIsDisplayed()
        ui.onNodeWithText("Ray-Ban Meta 1234").performClick()
        ui.onNodeWithText("Hands-free").assertIsDisplayed()
    }

    @Test fun connectedGlassesLeadToOfflineCheckAndChatGptWithoutTakingControl() {
        simulateCallAudio("AA:BB:CC:00:11:22")
        ui.onNodeWithText("Bluetooth call audio connected").assertIsDisplayed()
        ui.onNodeWithText("Test “Hey Meta” offline").performScrollTo().assertIsDisplayed()
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertEquals("AA:BB:CC:00:11:22", view.headset.target.value?.address)
            assertEquals(Route.META, savedRoute(ui.activity))
            assertFalse(view.talk.state.value.active)
        }
        ui.onNodeWithText("Set up ChatGPT").performScrollTo().performClick()
        ui.onNodeWithText("Sign in with ChatGPT").assertIsDisplayed()
        ui.runOnIdle { assertEquals(Route.COMPANION, savedRoute(ui.activity)) }
    }

    @Test fun hiddenBluetoothAddressIsNeverSavedOrAssignedToTheTile() {
        simulateCallAudio("02:00:00:00:00:00")
        ui.onNodeWithText("Connected · Only for this session").assertIsDisplayed()
        ui.onNodeWithText("Start from Quick Settings").assertDoesNotExist()
        ui.onNodeWithText("Listen on connect").assertDoesNotExist()
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertNull(view.headset.target.value)
            assertNull(view.takeOneUse())
            assertFalse(view.talk.state.value.active)
        }
    }

    @Test fun automaticListeningRequiresAnExplicitChoiceAndCanBeTurnedOff() {
        ui.runOnIdle {
            shadowOf(ui.activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS)
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            view.store.useAssistant(Provider.CHATGPT)
            view.store.update { it.copy(chatGpt = "example@fixture.invalid", model = "Test model") }
            view.store.answer(view.store.config.value.service, true)
        }
        simulateCallAudio("AA:BB:CC:00:11:22")
        ui.onNodeWithText("Listen on connect").performScrollTo().assertIsDisplayed()
        capture("auto-setup")
        ui.onNodeWithText("Listen on connect").performClick()
        ui.onNodeWithText("Listen on connect?").assertIsDisplayed()
        ui.onNodeWithText("Cancel").performClick()
        ui.runOnIdle {
            assertNull(AutoListen(ui.activity).read())
            assertFalse(ViewModelProvider(ui.activity)[PrismViewModel::class.java].talk.state.value.active)
        }
        ui.onNodeWithText("Listen on connect").performClick()
        ui.onNodeWithText("Turn on").performClick()
        ui.onNodeWithText("Waiting for glasses").assertIsDisplayed()
        ui.onNodeWithText("Pause").assertIsDisplayed()
        capture("auto-standby")
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertEquals("AA:BB:CC:00:11:22", AutoListen(ui.activity).read()?.headset?.address)
            assertTrue(view.talk.state.value.automatic)
            assertNull(view.talk.requested)
            assertFalse(view.connection.running.value)
        }
        ui.onNodeWithText("Turn off auto-listening").performClick()
        ui.onNodeWithText("Listen on connect").performScrollTo().assertIsDisplayed()
        ui.runOnIdle { assertNull(AutoListen(ui.activity).read()) }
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
