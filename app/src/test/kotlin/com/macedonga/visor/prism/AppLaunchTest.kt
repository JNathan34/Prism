// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.util.ReflectionHelpers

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

    private fun settings() = ui.onNodeWithContentDescription("Settings").performClick()
    private fun choose(label: String) = ui.onNodeWithText(label).performScrollTo().performClick()
    private fun back() = ui.onNodeWithContentDescription("Back").performClick()

    @Test fun browserCanReturnToTheInstalledAppWithoutCredentialsInTheLink() {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("uk.plexpoint.prism:/oauth"))
            .addCategory(android.content.Intent.CATEGORY_BROWSABLE)
        val activity = ui.activity.packageManager.resolveActivity(intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        assertEquals(ui.activity.packageName, activity?.activityInfo?.packageName)
        assertEquals(com.macedonga.visor.OAuthRedirectActivity::class.java.name, activity?.activityInfo?.name)
    }

    private fun view() = ViewModelProvider(ui.activity)[PrismViewModel::class.java]

    @Test fun firstLaunchAndPrivateImportAreSeparateFromAccountSetup() {
        ui.onNodeWithText("Set up glasses").assertIsDisplayed()
        ui.onNodeWithText("ChatGPT").assertDoesNotExist()
        ui.onNodeWithText("Gemini").assertDoesNotExist()
        ui.onNodeWithText("Connect your glasses").assertIsDisplayed()
        capture("launch")
        choose("Set up glasses")
        ui.onNodeWithText("Import pairing").assertIsDisplayed()
        capture("pairing")
        choose("I need a backup")
        ui.onNodeWithText("3. Stop Visor").performScrollTo().assertIsDisplayed()
        choose("Import pairing")
        ui.onNodeWithText("Choose encrypted backup").assertIsDisplayed()
        capture("transfer")
        assertEquals(Route.IDLE, savedRoute(ui.activity))
        assertNull(shadowOf(ui.activity.application).nextStartedActivity)
    }

    @Test fun geminiNeverOpensThePhoneAssistant() {
        val current = view()
        settings()
        capture("settings")
        choose("Assistant")
        ui.onNodeWithText("Gemini").assertIsDisplayed()
        capture("assistant")
        choose("Change assistant")
        ui.onNodeWithText("Meta AI").assertIsDisplayed()
        ui.onNodeWithText("Grok").assertIsDisplayed()
        capture("assistants")
        choose("Gemini")
        ui.onNodeWithText("Open Google AI Studio").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Android couldn’t protect", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Ask Gemini").assertDoesNotExist()
        ui.onNodeWithText("Open Gemini").assertDoesNotExist()
        ui.onNodeWithText("Sign in with Google").assertDoesNotExist()
        assertEquals(Provider.GEMINI, current.store.config.value.provider)
        assertFalse(current.store.config.value.readyForVoice)
        capture("gemini")
        choose("Save connection")
        ui.onNodeWithText("Enter your API key.").assertIsDisplayed()
        assertFalse(current.store.config.value.readyForVoice)
        assertNull(shadowOf(ui.activity.application).nextStartedActivity)
    }

    @Test fun notificationPreferencesTakeEffectWithoutOpeningAnotherApp() {
        val model = view()
        settings()
        choose("Notifications")
        ui.onNodeWithText("Glasses and case").assertIsSelected()
        capture("notifications")
        choose("Case only")
        choose("Quick buttons")
        ui.runOnIdle { assertEquals(BatteryNotice(true, BatteryDisplay.CASE, false), model.notices.choice.value) }
        choose("Battery status")
        ui.onNodeWithText("Case only").assertDoesNotExist()
        back()
        choose("Notifications")
        ui.onNodeWithText("Battery status").assertIsOff()
        choose("Battery status")
        ui.onNodeWithText("Case only").assertIsSelected()
        assertNull(shadowOf(ui.activity.application).nextStartedActivity)
    }

    @Test fun audioPortsAreNeverListedEvenWhenOneImpersonatesRayBan() {
        val app = ui.activity.application
        val manager = app.getSystemService(AudioManager::class.java)
        val names = listOf("Oculus Nova Pro Wireless", "Ray-Ban Meta 1234", "Phone microphone")
        fun port(type: Int, index: Int): AudioDeviceInfo {
            val audio = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
            val port = ReflectionHelpers.getField<Any>(audio, "mPort")
            ReflectionHelpers.setField(port, "mAddress", "FA:BB:CC:11:22:0$index")
            ReflectionHelpers.setField(port, "mName", names[index])
            return audio
        }
        ui.runOnIdle {
            shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            shadowOf(app.getSystemService(BluetoothManager::class.java).adapter).setState(BluetoothAdapter.STATE_ON)
            shadowOf(manager).setOutputDevices(listOf(port(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 0),
                port(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 1)))
            shadowOf(manager).setInputDevices(listOf(port(AudioDeviceInfo.TYPE_BUILTIN_MIC, 2)))
        }
        fun absent() {
            for (name in names) ui.onNodeWithText(name, substring = true).assertDoesNotExist()
            ui.onNodeWithText("Connected for media").assertDoesNotExist()
            ui.onNodeWithText("Connected").assertDoesNotExist()
        }
        absent()
        ui.onNodeWithText("Glasses").performClick()
        absent()
        back()
        settings()
        choose("Wake phrase")
        absent()
        ui.onNodeWithText("Train a custom phrase").assertDoesNotExist()
        assertEquals(AudioManager.MODE_NORMAL, manager.mode)
        assertNull(manager.communicationDevice)
        assertEquals(Route.IDLE, savedRoute(app))
    }

    @Test fun singlePermissionsPageHasNoPhoneMicOrPhoneCamera() {
        settings()
        choose("Permissions")
        ui.onNodeWithText("Nearby devices").assertIsDisplayed()
        ui.onNodeWithText("Auto-reconnect").assertIsDisplayed()
        capture("permissions")
        choose("Other permissions")
        for (name in listOf("Microphone", "Camera", "Phone microphone", "Allow microphone"))
            ui.onNodeWithText(name).assertDoesNotExist()
        assertEquals(Route.IDLE, savedRoute(ui.activity))
    }

    @Test fun appearanceUpdatesImmediatelyAndDarkModeSurvivesBack() {
        settings()
        choose("Appearance")
        choose("Dark")
        ui.onNodeWithText("Dark").assertIsSelected()
        capture("appearance")
        assertEquals(ThemeMode.DARK, Personalisation.read(ui.activity).theme)
        back()
        capture("settings-dark")
        choose("Appearance")
        choose("Light")
        ui.onNodeWithText("Light").assertIsSelected()
        assertEquals(ThemeMode.LIGHT, Personalisation.read(ui.activity).theme)
        choose("System")
        assertEquals(ThemeMode.SYSTEM, Personalisation.read(ui.activity).theme)
        choose("Bottom buttons")
        capture("buttons")
    }

    @Test fun speechChoiceIsPersistedWithoutPlayingOnAndroid() {
        val model = view()
        settings()
        choose("Assistant")
        choose("Voice and speed")
        ui.onNodeWithText("Iris").assertIsSelected()
        capture("voice")
        choose("Max")
        ui.onNodeWithText("Max").assertIsSelected()
        assertEquals(PrismVoice.MAX, VoiceStyle.read(ui.activity, model.store.config.value.provider).voice)
        choose("Built-in voice")
        ui.onNodeWithText("Built-in voice").assertIsSelected()
        assertEquals(com.macedonga.visor.core.assistant.TtsPath.GLASSES, model.store.config.value.tts)
        choose("Iris")
        back()
        choose("Visual questions")
        capture("vision")
        assertNull(shadowOf(ui.activity.application).nextStartedActivity)
    }

    // Keep the simulated unavailable-KeyStore failure in its own Android 14 process, separate from
    // the new-install screenshots. The warning is deliberately sticky until a real app restart.
    @Test @Config(sdk = [34]) fun leavingAnUnconfiguredAssistantPreservesTheWorkingAccount() {
        val model = view()
        ui.runOnIdle {
            model.mode.selectProvider(Provider.GEMINI)
            model.store.update { it.copy(apiKey = "local-test", model = "flash") }
            model.store.answer(model.store.config.value.service, true)
        }
        settings()
        choose("Assistant")
        choose("Change assistant")
        choose("Meta AI")
        ui.onNodeWithText("Connect assistant").assertIsDisplayed()
        back()
        ui.runOnIdle {
            assertEquals(Provider.GEMINI, model.store.config.value.provider)
            assertEquals("local-test", model.store.config.value.apiKey)
            assertEquals("flash", model.store.config.value.answerModel)
        }
    }

    @Test fun signedOutProviderDoesNotLaunchItsCompanion() {
        settings()
        choose("Assistant")
        choose("Change assistant")
        choose("ChatGPT")
        ui.onNodeWithText("Sign in with ChatGPT").assertIsDisplayed()
        capture("account")
        assertNull(shadowOf(ui.activity.application).nextStartedActivity)
    }


    @Test fun chatsOpenInsidePrismAndDoNotActivatePhoneVoice() {
        val app = ui.activity.application
        ui.onNodeWithText("Chats").performClick()
        ui.onNodeWithText("Set up glasses").assertDoesNotExist()
        ui.onNodeWithText("Set up assistant").assertIsDisplayed()
        capture("chats")
        ui.onNodeWithText("Set up assistant").performClick()
        ui.onNodeWithText("Connect Gemini").assertIsDisplayed()
        assertEquals(Route.IDLE, savedRoute(app))
        assertNull(shadowOf(app).nextStartedActivity)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun messagesOpenWithoutLaunchingAnotherAppOrContactingAnAccount() {
        val app = ui.activity.application
        ui.onNodeWithText("WhatsApp").performClick()
        ui.onNodeWithText("Hands-free messages").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("WhatsApp").assertIsDisplayed()
        capture("whatsapp")
        assertEquals(Route.IDLE, savedRoute(app))
        assertNull(shadowOf(app).nextStartedActivity)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun galleryOpensWithoutReconnectingAndCustomButtonsDoNotChangeTheRoute() {
        val ctx = ui.activity.application
        ui.onNodeWithText("Gallery").performClick()
        ui.onNodeWithText("Set up glasses").assertDoesNotExist()
        ui.onNodeWithText("Connect your glasses").assertDoesNotExist()
        ui.onNodeWithText("Note where photos were taken").assertDoesNotExist()
        ui.waitUntil(5000) { ui.onAllNodesWithText("No captures yet").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("No captures yet").assertIsDisplayed()
        ui.onNodeWithText("My glasses").assertIsDisplayed()
        capture("gallery")
        assertEquals(Route.IDLE, savedRoute(ctx))
        assertNull(shadowOf(ctx).nextStartedActivity)
        assertNull(shadowOf(ctx).nextStartedService)
        ui.runOnIdle {
            val changed = HomeButton.defaults.place(2, HomeButton.VOICE)
            assertEquals(4, changed.distinct().size)
            assertEquals(SoundKey, changed[2].destination())
            assertEquals(com.macedonga.visor.MediaKey, changed[1].destination())
            assertEquals(changed, HomeButton.restore(changed.joinToString(",") { it.name }))
        }
    }
}
