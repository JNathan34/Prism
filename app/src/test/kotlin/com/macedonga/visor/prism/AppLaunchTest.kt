// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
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

    @Test fun firstLaunchAndProviderConnection() {
        ui.onNodeWithText("ChatGPT").assertDoesNotExist()
        ui.onNodeWithText("Open Meta AI").assertDoesNotExist()
        ui.onNodeWithText("Set up Prism").assertIsDisplayed()
        capture("launch")
        settings()
        capture("settings")
        choose("Assistant")
        ui.onNodeWithText("More assistants").assertIsDisplayed()
        capture("providers")
        choose("ChatGPT")
        ui.onNodeWithText("Sign in with ChatGPT").assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(Route.COMPANION, savedRoute(ui.activity))
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertFalse(view.connection.running.value)
            assertFalse(view.talk.state.value.active)
        }
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Assistant").assertIsDisplayed()
        choose("More assistants")
        ui.onNodeWithText("Groq").performScrollTo()
        ui.onNodeWithText("Custom server").performScrollTo()
        capture("providers-more")
        ui.onNodeWithText("Meta AI").performScrollTo().performClick()
        ui.onNodeWithText("Assistant account").assertIsDisplayed()
        ui.onNodeWithText("API key").assertIsDisplayed()
        ui.onNodeWithText("muse-ember-1.1").assertDoesNotExist()
        choose("Choose a specific model")
        ui.onNodeWithText("muse-ember-1.1").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Get an API key").performScrollTo().assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(Provider.META, ViewModelProvider(ui.activity)[PrismViewModel::class.java].store.config.value.provider)
            assertNull(shadowOf(ui.activity).nextStartedActivity)
        }
    }

    @Test fun noImplicitPairingOrMicrophoneAccess() {
        ui.onNodeWithText("Glasses").performClick()
        ui.onNodeWithContentDescription("Ray-Ban Meta Wayfarer").assertIsDisplayed()
        capture("glasses")
        ui.onNodeWithText("Import pairing backup").assertDoesNotExist()
        if (!canEnroll) {
            choose("Direct control")
            ui.onNodeWithText("Import pairing backup").performScrollTo().performClick()
            ui.onNodeWithText("Choose encrypted backup").performScrollTo().assertIsDisplayed()
            ui.runOnIdle { assertEquals(Route.META, savedRoute(ui.activity)) }
            back()
            back()
        }
        back()
        ui.onNodeWithText("WhatsApp").performClick()
        ui.onNodeWithText("Review message").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Settings").performClick()
        choose("More features")
        choose("Talk and Live")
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
        ui.onNodeWithText("Allow nearby devices").assertIsDisplayed()
        ui.onNodeWithText("Allow voice permissions").assertDoesNotExist()
        ui.onNodeWithText("Import pairing backup").assertDoesNotExist()
        ui.onNodeWithText("Microphone").assertDoesNotExist()
        capture("permissions")
        choose("All permissions")
        ui.onNodeWithText("Nearby devices").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Microphone").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Notifications").performScrollTo().assertIsDisplayed()
        choose("Optional permissions")
        ui.onNodeWithText("More device permissions").performScrollTo().assertIsDisplayed()
        back()
        settings()
        choose("More features")
        choose("Timed listening")
        ui.onNodeWithText("“Hey Jarvis”").assertIsDisplayed()
        ui.onNodeWithText("Assistant").assertIsDisplayed()
        ui.onNodeWithText("Set up auto-listening").performScrollTo().assertIsDisplayed()
        capture("handsfree")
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
        if (headsetIdentity(address) == null) ui.onNodeWithText("Timed listening").assertIsDisplayed()
        else ui.onNodeWithText("Setup & permissions").assertIsDisplayed()
    }

    @Test fun connectedGlassesLeadToOfflineCheckAndChatGptWithoutTakingControl() {
        simulateMediaAudio("AA:BB:CC:00:11:22")
        ui.onNodeWithText("Connected").assertIsDisplayed()
        ui.onNodeWithText("Choose an assistant").assertIsDisplayed()
        ui.onNodeWithText("Allow voice permissions").assertDoesNotExist()
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertEquals("AA:BB:CC:00:11:22", view.headset.target.value?.address)
            assertEquals(Route.META, savedRoute(ui.activity))
            assertFalse(view.talk.state.value.active)
        }
        choose("Choose an assistant")
        choose("ChatGPT")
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

    private fun installPhoneGemini(): ComponentName {
        val activity = ComponentName(GEMINI_APP, GEMINI_APP + ".Launcher")
        ui.runOnIdle {
            val manager = shadowOf(ui.activity.packageManager)
            manager.addActivityIfNotPresent(activity).apply { exported = true }
            manager.addIntentFilterForActivity(activity, IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            })
            assertEquals(activity, ui.activity.geminiLauncher()?.component)
        }
        return activity
    }

    @Test fun installedLauncherAloneDoesNotProveGeminiCanReceiveGlassesPhotos() {
        val component = installPhoneGemini()
        ui.runOnIdle {
            assertFalse(ui.activity.geminiAcceptsPhotos())
            val manager = shadowOf(ui.activity.packageManager)
            manager.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_SEND).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("image/*")
            })
            assertTrue(ui.activity.geminiAcceptsPhotos())
        }
        settings()
        choose("Assistant")
        choose("Gemini")
        choose("Use phone Gemini")
        ui.onNodeWithText("Link glasses").assertIsDisplayed()
        ui.onNodeWithText("Say “Hey Google”").assertIsDisplayed()
        ui.onNodeWithText("Link glasses").performClick()
        ui.onNodeWithText("Step 1 of 2").assertIsDisplayed()
        ui.onNodeWithText("Allow nearby devices").assertIsDisplayed()
        ui.onNodeWithText("Allow voice permissions").assertDoesNotExist()
    }

    @Test fun phoneGeminiNeedsNoPrismMicOrKeyAndAnAbortedKeySetupReturnsToIt() {
        val launcher = installPhoneGemini()
        simulateMediaAudio("AA:BB:CC:00:11:22")
        choose("Choose an assistant")
        choose("Gemini")
        ui.onNodeWithText("Use phone Gemini").assertIsDisplayed()
        ui.onNodeWithText("Set up with an API key").assertIsDisplayed()
        capture("gemini")
        choose("Use phone Gemini")
        ui.onNodeWithText("Say “Hey Google”").assertIsDisplayed()
        ui.onNodeWithText("Set up hands-free").assertDoesNotExist()
        ui.onNodeWithText("Open Gemini").performClick()
        ui.runOnIdle {
            val opened = shadowOf(ui.activity).nextStartedActivity
            assertEquals(launcher, opened.component)
            assertEquals(Intent.ACTION_MAIN, opened.action)
            assertNull(opened.data)
            assertNull(opened.extras)
            assertEquals(Route.PHONE_GEMINI, savedRoute(ui.activity))
            assertEquals(PackageManager.PERMISSION_DENIED, ui.activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
            assertNull(AutoListen(ui.activity).read())
            assertFalse(ViewModelProvider(ui.activity)[PrismViewModel::class.java].talk.state.value.active)
        }
        settings()
        ui.onNodeWithText("Wake phrase").assertDoesNotExist()
        capture("gemini-settings")
        choose("Customise Prism")
        ui.onNodeWithText("Voice shortcuts").assertDoesNotExist()
        ui.onNodeWithText("Wake phrase").assertDoesNotExist()
        ui.onNodeWithText("Bottom buttons").performScrollTo().assertIsDisplayed()
        back()
        choose("Setup & permissions")
        ui.onNodeWithText("Use Gemini on your phone").assertIsDisplayed()
        ui.onNodeWithText("Allow voice permissions").assertDoesNotExist()
        ui.onNodeWithText("Enable auto-listening").assertDoesNotExist()
        back()
        choose("Glasses camera")
        ui.onNodeWithText("A photo for Gemini").assertIsDisplayed()
        capture("gemini-camera")
        ui.onNodeWithText("Take a glasses photo").assertDoesNotExist()
        back()
        choose("Assistant")
        ui.onNodeWithText("Gemini").assertIsSelected()
        choose("Gemini")
        choose("Set up with an API key")
        ui.onNodeWithText("API key").assertIsDisplayed()
        ui.onNodeWithText("Open Google AI Studio").performScrollTo().assertIsDisplayed()
        back()
        ui.runOnIdle { assertEquals(Route.PHONE_GEMINI, savedRoute(ui.activity)) }
        back()
        ui.onNodeWithText("Gemini").assertIsSelected()
    }

    @Test fun geminiKeySetupRequiresApprovalAndOffersVoiceAccessOnlyAfterPairing() {
        simulateMediaAudio("AA:BB:CC:00:11:22")
        choose("Choose an assistant")
        choose("Gemini")
        choose("Set up with an API key")
        ui.onNodeWithText("API key").assertIsDisplayed()
        ui.onNodeWithText("Continue setup").assertDoesNotExist()
        capture("gemini-key")
        ui.onNode(hasSetTextAction()).performTextInput("local-fixture")
        choose("Save connection")
        ui.onNodeWithText("Send questions to Gemini?").assertIsDisplayed()
        ui.onNodeWithText("Not now").performClick()
        ui.onNodeWithText("Continue setup").assertDoesNotExist()
        choose("Review sharing permission")
        ui.onNodeWithText("Allow").performClick()
        ui.onNodeWithText("Continue setup").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Change API key").assertIsDisplayed()
        ui.onNodeWithText("Replace saved key").assertDoesNotExist()
        ui.onNodeWithText("Save connection").assertDoesNotExist()
        capture("gemini-configured")
        choose("Continue setup")
        ui.onNodeWithText("Allow voice permissions").assertIsDisplayed()
        ui.onNodeWithText("Gemini").assertIsDisplayed()
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            val current = view.store.config.value
            assertEquals(Route.COMPANION, view.mode.route.value)
            assertEquals(Provider.GEMINI, current.provider)
            assertEquals("gemini-3.5-flash-lite", current.answerModel)
            assertTrue(view.store.allows(current.service))
            assertFalse(view.talk.state.value.active)
            assertNull(view.vision.approved.value)
            assertEquals(PackageManager.PERMISSION_DENIED, ui.activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        }
        capture("gemini-voice-access")
    }

    @Test fun phoneGeminiStopsTheExistingListenerAndDoesNotRequireTheStandaloneLauncher() {
        ui.runOnIdle {
            assertNull(ui.activity.geminiLauncher())
            shadowOf(ui.activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS)
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            view.mode.selectProvider(Provider.CHATGPT)
            view.store.update { it.copy(chatGpt = "example@fixture.invalid", model = "Test model") }
            view.store.answer(view.store.config.value.service, true)
        }
        simulateMediaAudio("AA:BB:CC:00:11:22")
        choose("Enable auto-listening")
        ui.runOnIdle {
            assertNotNull(AutoListen(ui.activity).read())
            assertTrue(ViewModelProvider(ui.activity)[PrismViewModel::class.java].talk.state.value.automatic)
        }
        settings()
        choose("Assistant")
        choose("Gemini")
        ui.onNodeWithText("No standalone Gemini app", substring = true).assertIsDisplayed()
        choose("Use phone Gemini")
        ui.onNodeWithText("Gemini settings").assertIsDisplayed()
        ui.onNodeWithText("Open Gemini").assertDoesNotExist()
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        ui.waitForIdle()
        ui.runOnIdle {
            val view = ViewModelProvider(ui.activity)[PrismViewModel::class.java]
            assertEquals(Route.PHONE_GEMINI, savedRoute(ui.activity))
            assertNull(AutoListen(ui.activity).read())
            assertFalse(view.talk.state.value.active)
            assertFalse(view.connection.running.value)
            assertEquals("example@fixture.invalid", view.store.config.value.chatGpt)
        }
        settings()
        choose("Assistant")
        choose("ChatGPT")
        ui.runOnIdle {
            assertEquals(Route.COMPANION, savedRoute(ui.activity))
            assertNull(AutoListen(ui.activity).read())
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
        settings()
        choose("Hands-free")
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
        settings()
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
        ui.onNodeWithText("Glasses camera").assertIsDisplayed()
        ui.onNodeWithText("what am I looking at?", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Bluetooth carries sound only.", substring = true).performScrollTo().assertIsDisplayed()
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
        settings()
        choose("Customise Prism")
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
        back()
        capture("orchid")
    }

    @Test fun bottomButtonsCanBeReplacedAndStillNavigateToTheSelectedScreen() {
        settings()
        choose("Customise Prism")
        ui.onNodeWithText("Bottom buttons").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Position 2, Gallery").performClick()
        ui.onNodeWithText("Talk").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Position 2, Talk").assertIsSelected()
        capture("buttons")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        back()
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
        settings()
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
        ui.onNodeWithText("Voice and speed").assertDoesNotExist()
        settings()
        choose("Customise Prism")
        ui.onNodeWithText("Glasses name").performScrollTo().performTextReplacement("Jacob’s Wayfarers")
        ui.onNodeWithText("Claude").assertDoesNotExist()
        choose("Voice shortcuts")
        ui.onNodeWithText("Claude").performScrollTo().assertIsOn().performClick()
        ui.onNodeWithText("Grok").performScrollTo().assertIsOff().performClick()
        ui.onNodeWithText("Custom instructions").performScrollTo().performTextInput("Use British English")
        ui.onNodeWithText("Voice and speed").performScrollTo().performClick()
        ui.onNodeWithText("Ellis").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Grok").performScrollTo().assertIsOn()
        ui.onNodeWithText("Use British English").performScrollTo().assertExists()
        ui.onNodeWithText("Save").performClick()
        ui.onNodeWithText("Ellis").assertIsDisplayed()
        back()
        ui.onNodeWithText("Grok").assertDoesNotExist()
        ui.onNodeWithText("Jacob’s Wayfarers").assertIsDisplayed()
        ui.runOnIdle {
            val style = Personalisation.read(ui.activity)
            assertEquals(Provider.GROK, style.favourites.last())
            assertEquals("Use British English", ViewModelProvider(ui.activity)[PrismViewModel::class.java]
                .store.config.value.instructions)
        }
        settings()
        choose("Customise Prism")
        ui.onNodeWithText("Glasses name").performScrollTo().performTextReplacement("Another pair")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Discard").performClick()
        back()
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
        settings()
        choose("Assistant")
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
