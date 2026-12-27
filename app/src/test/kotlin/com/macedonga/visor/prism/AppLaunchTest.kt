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
        ui.onNodeWithText("ChatGPT").assertIsSelected()
        ui.onNodeWithText("Open Meta AI").assertDoesNotExist()
        ui.onNodeWithText("Set up Prism").assertIsDisplayed()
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
        ui.onNodeWithText("Set up Prism").assertIsDisplayed()
        ui.onNodeWithText("All assistants").performClick()
        ui.onNodeWithText("Choose an assistant").assertIsDisplayed()
        capture("providers")
        ui.onNodeWithText("Groq").performScrollTo()
        ui.onNodeWithText("Custom server").performScrollTo()
        capture("providers-more")
        ui.onNodeWithText("Meta AI").performScrollTo().performClick()
        ui.onNodeWithText("Assistant account").assertIsDisplayed()
        ui.onNodeWithText("API key").assertIsDisplayed()
        ui.onNodeWithText("muse-ember-1.1").assertIsDisplayed()
        ui.onNodeWithText("Get an API key").performScrollTo().assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(Provider.META, ViewModelProvider(ui.activity)[PrismViewModel::class.java].store.config.value.provider)
            assertNull(shadowOf(ui.activity).nextStartedActivity)
        }
    }

    @Test fun noImplicitPairingOrMicrophoneAccess() {
        ui.onNodeWithText("Glasses").performClick()
        ui.onNodeWithText("Ray-Ban Meta Wayfarer").assertIsDisplayed()
        capture("glasses")
        if (!canEnroll) {
            ui.onNodeWithText("Import pairing backup").performScrollTo().performClick()
            ui.onNodeWithText("Choose encrypted backup").performScrollTo().assertIsDisplayed()
            ui.runOnIdle { assertEquals(Route.META, savedRoute(ui.activity)) }
            ui.onNodeWithContentDescription("Back").performClick()
        }
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("WhatsApp").performClick()
        ui.onNodeWithText("Review message").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithText("Talk").performScrollTo().performClick()
        ui.onNodeWithText("Set up ChatGPT").assertIsDisplayed()
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertEquals(Route.META, view.mode.route.value)
            assertFalse(view.talk.state.value.active)
            assertFalse(view.connection.running.value)
        }
    }

    @Test fun newPhoneCanReachHandsFreeWithoutVisorOrPermissions() {
        ui.onNodeWithText("Set up Prism").performScrollTo().performClick()
        ui.onNodeWithText("Setup & permissions").assertIsDisplayed()
        ui.onNodeWithText("Nearby devices").assertIsDisplayed()
        ui.onNodeWithText("Microphone").assertIsDisplayed()
        ui.onNodeWithText("Notifications").assertIsDisplayed()
        ui.onNodeWithText("Allow voice permissions").assertIsDisplayed()
        ui.onNodeWithText("Import pairing backup").assertDoesNotExist()
        capture("permissions")
        ui.onNodeWithText("Optional permissions").performScrollTo().performClick()
        ui.onNodeWithText("More device permissions").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Glasses").performClick()
        ui.onNodeWithText("Hands-free").performClick()
        ui.onNodeWithText("“Hey Jarvis”").assertIsDisplayed()
        ui.onNodeWithText("ChatGPT").assertIsDisplayed()
        ui.onNodeWithText("Set up auto-listening").assertIsDisplayed()
        ui.onNodeWithText("30 min").assertDoesNotExist()
        capture("handsfree")
        ui.onNodeWithText("One-time session").performScrollTo().performClick()
        ui.onNodeWithText("30 min").performScrollTo().assertIsSelected()
        ui.onNodeWithText("Until stopped").performClick().assertIsSelected()
        ui.onNodeWithText("Start listening").assertDoesNotExist()
        ui.onAllNodesWithText("Choose glasses").onLast().performScrollTo().performClick()
        ui.onNodeWithText("Pair glasses").assertIsDisplayed()
        ui.onNodeWithText("Setup & permissions").performScrollTo().assertIsDisplayed()
        capture("bluetooth")
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertEquals(Route.META, view.mode.route.value)
            assertNull(view.headset.target.value)
            assertFalse(view.talk.state.value.active)
            assertFalse(view.connection.running.value)
        }
    }

    private fun simulateMediaAudio(address: String) {
        ui.runOnIdle {
            val app = ui.activity.application
            shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            shadowOf(app.getSystemService(BluetoothManager::class.java).adapter).setState(BluetoothAdapter.STATE_ON)
            val audio = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()
            val port = ReflectionHelpers.getField<Any>(audio, "mPort")
            ReflectionHelpers.setField(port, "mAddress", address)
            ReflectionHelpers.setField(port, "mName", "Ray-Ban Meta 1234")
            shadowOf(app.getSystemService(AudioManager::class.java)).setOutputDevices(listOf(audio))
        }
        ui.onNodeWithText("Glasses").performClick()
        ui.onNodeWithText("Pair glasses with Prism").performScrollTo().performClick()
        ui.onNodeWithText("Connected for media").assertIsDisplayed()
        ui.onNodeWithText("Ray-Ban Meta 1234").performClick()
        if (headsetIdentity(address) == null) ui.onNodeWithText("Hands-free").assertIsDisplayed()
        else ui.onNodeWithText("Setup & permissions").assertIsDisplayed()
    }

    @Test fun connectedGlassesLeadToOfflineCheckAndChatGptWithoutTakingControl() {
        simulateMediaAudio("AA:BB:CC:00:11:22")
        ui.onNodeWithText("Connected for media").assertIsDisplayed()
        ui.onNodeWithText("Allow voice permissions").assertIsDisplayed()
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertEquals("AA:BB:CC:00:11:22", view.headset.target.value?.address)
            assertEquals(Route.META, savedRoute(ui.activity))
            assertFalse(view.talk.state.value.active)
        }
        ui.onNodeWithText("Connect your assistant").performScrollTo().performClick()
        ui.onNodeWithText("Sign in with ChatGPT").assertIsDisplayed()
        ui.runOnIdle { assertEquals(Route.COMPANION, savedRoute(ui.activity)) }
    }

    @Test fun hiddenBluetoothAddressIsNeverSavedOrAssignedToTheTile() {
        simulateMediaAudio("02:00:00:00:00:00")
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
        simulateMediaAudio("AA:BB:CC:00:11:22")
        ui.onNodeWithText("Enable auto-listening").performScrollTo().assertIsDisplayed()
        capture("auto-setup")
        ui.onNodeWithText("Test “Hey Jarvis” offline").performScrollTo().assertIsDisplayed()
        ui.runOnIdle {
            assertNull(AutoListen(ui.activity).read())
            assertFalse(ViewModelProvider(ui.activity)[PrismViewModel::class.java].talk.state.value.active)
        }
        ui.onNodeWithText("Enable auto-listening").performScrollTo().performClick()
        ui.onNodeWithText("Waiting for glasses").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Manage hands-free").performScrollTo().performClick()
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
        ui.onNodeWithText("Turn off auto-listening").performScrollTo().performClick()
        ui.onNodeWithText("Talk").assertIsDisplayed()
        ui.runOnIdle { assertNull(AutoListen(ui.activity).read()) }
    }

    @Test fun changeWakeNameBeforeGrantingAnyPhoneAccess() {
        ui.onNodeWithText("Set up Prism").performScrollTo().performClick()
        ui.onNodeWithText("Wake phrase").performScrollTo().performClick()
        ui.onNodeWithText("Hey Meta").performScrollTo().assertIsDisplayed()
        capture("wake")
        ui.onNodeWithText("Custom name").performScrollTo().performClick()
        ui.onNodeWithText("Save wake phrase").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextInput("Cody")
        ui.onNodeWithText("Hey Cody").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Save wake phrase").performScrollTo().performClick()
        ui.onNodeWithText("Hey Cody").performScrollTo().assertIsDisplayed()
        ui.runOnIdle {
            assertEquals("Cody", Personalisation.read(ui.activity).wakeName)
            assertNull(AutoListen(ui.activity).read())
        }
        ui.onNodeWithText("Wake phrase").performScrollTo().performClick()
        ui.onNodeWithText("Hey Meta").performScrollTo().performClick()
        ui.onNodeWithText("Save wake phrase").performScrollTo().performClick()
        ui.runOnIdle { assertEquals("Meta", Personalisation.read(ui.activity).wakeName) }
    }

    @Test fun glassesCameraDoesNotAskForPhoneCameraOrStartAService() {
        ui.onNodeWithText("Glasses").performClick()
        ui.onNodeWithText("Glasses camera").performScrollTo().performClick()
        ui.onNodeWithText("Ask about your view").assertIsDisplayed()
        ui.onNodeWithText("what am I looking at?", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Voice still works with Prism alone.", substring = true).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Allow glasses camera").assertDoesNotExist()
        capture("glasses-camera")
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertFalse(view.talk.state.value.active)
            assertNull(view.vision.approved.value)
            assertFalse(view.connection.running.value)
            assertEquals(android.content.pm.PackageManager.PERMISSION_DENIED, ui.activity.checkSelfPermission(Manifest.permission.CAMERA))
        }
    }

    @Test fun appearanceAndVoicesAreEditableWithoutMicrophonePermission() {
        ui.onNodeWithContentDescription("Customise Prism").performClick()
        capture("customise")
        ui.onNodeWithContentDescription("Orchid").performClick()
        ui.onNodeWithText("Voice and speed").performScrollTo().performClick()
        ui.onNodeWithText("Jasper").performClick()
        ui.onNodeWithContentDescription("Preview Iris").assertIsDisplayed()
        capture("voices")
        ui.runOnIdle {
            assertEquals(PrismVoice.JASPER, VoiceStyle.read(ui.activity).voice)
            assertEquals(Finish.ORCHID, Personalisation.read(ui.activity).finish)
            assertFalse(ViewModelProvider(ui.activity)[PrismViewModel::class.java].talk.state.value.active)
        }
        ui.onNodeWithText("Voice model terms").performScrollTo().performClick()
        ui.waitUntil(timeoutMillis = 12_000) {
            ui.onAllNodesWithText("BigScience Open RAIL-M", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        capture("orchid")
    }

    @Test fun bottomButtonsCanBeReplacedAndStillNavigateToTheSelectedScreen() {
        ui.onNodeWithContentDescription("Customise Prism").performClick()
        ui.onNodeWithText("Bottom buttons").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Position 2, Gallery").performClick()
        ui.onNodeWithText("Talk").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Position 2, Talk").assertIsSelected()
        capture("buttons")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Gallery").assertDoesNotExist()
        ui.onNodeWithText("Talk").performClick()
        ui.onNodeWithText("Set up ChatGPT").assertIsDisplayed()
        ui.runOnIdle {
            val buttons = Personalisation.read(ui.activity).buttons
            assertEquals(HomeButton.TALK, buttons[1])
            assertEquals(listOf(HomeButton.WHATSAPP, HomeButton.TALK, HomeButton.GLASSES, HomeButton.CHATS),
                buttons.place(0, HomeButton.WHATSAPP))
            assertEquals(4, HomeButton.restore("WHATSAPP,WHATSAPP,INVALID").distinct().size)
        }
    }

    @Test fun voiceOverridesFollowTheAssistantAndRevertCleanly() {
        ui.onNodeWithText("Voice and speed").performScrollTo().performClick()
        ui.onNodeWithText("Jasper").performClick()
        ui.onNodeWithText("Separate voice for ChatGPT").performScrollTo().assertIsOff().performClick()
        ui.onNodeWithText("June").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("June").assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(PrismVoice.JASPER, VoiceStyle.read(ui.activity, Provider.CLAUDE).voice)
            assertEquals(PrismVoice.JUNE, VoiceStyle.read(ui.activity, Provider.CHATGPT).voice)
        }
        ui.onNodeWithText("Voice and speed").performClick()
        ui.onNodeWithText("Separate voice for ChatGPT").performScrollTo().assertIsOn().performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Jasper").assertIsDisplayed()
        assertFalse(VoiceStyle.separate(ui.activity, Provider.CHATGPT))
    }

    @Test fun shortcutsNameAndReplyStyleSurvivePreviewAndSaveOnlyOnRequest() {
        ui.onNodeWithText("Voice and speed").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Customise Prism").performClick()
        ui.onNodeWithText("Glasses name").performScrollTo().performTextReplacement("Jacob’s Wayfarers")
        ui.onNodeWithText("Claude").performScrollTo().assertIsOn().performClick()
        ui.onNodeWithText("Grok").performScrollTo().assertIsOff().performClick()
        ui.onNodeWithText("Custom instructions").performScrollTo().performTextInput("Use British English")
        ui.onNodeWithText("Voice and speed").performScrollTo().performClick()
        ui.onNodeWithText("Ellis").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Grok").performScrollTo().assertIsOn()
        ui.onNodeWithText("Use British English").performScrollTo().assertExists()
        ui.onNodeWithText("Save").performClick()
        ui.onNodeWithText("Grok").assertIsDisplayed()
        ui.onNodeWithText("Jacob’s Wayfarers").assertIsDisplayed()
        ui.onNodeWithText("Ellis").assertIsDisplayed()
        ui.runOnIdle {
            val style = Personalisation.read(ui.activity)
            assertEquals(Provider.GROK, style.favourites.last())
            assertEquals("Use British English", ViewModelProvider(ui.activity)[PrismViewModel::class.java]
                .store.config.value.instructions)
        }
        ui.onNodeWithContentDescription("Customise Prism").performClick()
        ui.onNodeWithText("Glasses name").performScrollTo().performTextReplacement("Another pair")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Discard").performClick()
        ui.onNodeWithText("Jacob’s Wayfarers").assertIsDisplayed()
    }

    @Test fun browserCanReturnToTheInstalledAppWithoutCredentialsInTheLink() {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("uk.plexpoint.prism:/oauth"))
            .addCategory(android.content.Intent.CATEGORY_BROWSABLE)
        val activity = ui.activity.packageManager.resolveActivity(intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        assertEquals(ui.activity.packageName, activity?.activityInfo?.packageName)
        assertEquals(com.macedonga.visor.OAuthRedirectActivity::class.java.name, activity?.activityInfo?.name)
    }

    @Test fun leavingAnUnconfiguredAssistantPreservesTheWorkingAccount() {
        val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
        ui.runOnIdle {
            view.mode.selectProvider(Provider.GEMINI)
            view.store.update { it.copy(apiKey = "local-test", model = "flash") }
            view.store.answer(view.store.config.value.service, true)
        }
        ui.onNodeWithText("Gemini").assertIsSelected()
        ui.onNodeWithText("Meta AI").performClick()
        ui.onNodeWithText("Assistant account").assertIsDisplayed()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Gemini").assertIsSelected()
        ui.runOnIdle {
            assertEquals("local-test", view.store.config.value.apiKey)
            assertEquals("flash", view.store.config.value.answerModel)
            assertFalse(view.talk.state.value.active)
        }
    }

    @Test fun anExistingGrantAndApprovedAssistantResumeOnVisibleLaunchOnly() {
        simulateMediaAudio("AA:BB:CC:00:11:22")
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            shadowOf(ui.activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS)
            view.mode.selectProvider(Provider.GEMINI)
            view.store.update { it.copy(apiKey = "mock", model = "flash") }
            view.store.answer(view.store.config.value.service, true)
            val saved = requireNotNull(view.headset.target.value)
            assertNotNull(AutoListen(ui.activity).enable(saved))
            assertFalse(view.talk.state.value.active)
        }
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        ui.waitForIdle()
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertTrue(view.talk.state.value.automatic)
            assertTrue(view.talk.state.value.waiting)
            view.talk.stop()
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
