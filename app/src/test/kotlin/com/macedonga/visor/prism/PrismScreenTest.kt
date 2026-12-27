// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.design.VisorTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h892dp-port-xhdpi")
class PrismScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var current by mutableStateOf(HomeState(Route.META, null, false, false, null, false, false, false))
    private var opened: NavKey? = null
    private var primary: HomeAction? = null

    private fun home(scale: Float = 1f) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                VisorTheme {
                    PrismHome(current, { opened = it }) { primary = it }
                }
            }
        }
    }

    private fun picture(name: String) {
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/screens/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        assertTrue(bitmap.width > 300 && bitmap.height > 300)
    }

    @Test fun oneActionAndNoProviderPickerOnHome() {
        home()
        listOf("ChatGPT", "Gemini", "Meta AI", "All assistants", "Voice and speed").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        picture("home")
        compose.onNodeWithText("Set up Prism").assertIsDisplayed().performClick()
        assertEquals(HomeAction.SETUP, primary)
        compose.runOnIdle {
            current = current.copy(route = Route.COMPANION, selected = Provider.CHATGPT, ready = true,
                calling = true, savedBluetooth = true, connected = true, handsFree = true,
                automatic = true, phase = VoicePhase.ARMED, permissions = true)
        }
        compose.onNodeWithText("Say “Hey Jarvis”").assertIsDisplayed()
        picture("active")
        compose.onNodeWithText("Pause listening").assertIsDisplayed().performClick()
        assertEquals(HomeAction.PAUSE, primary)
        compose.runOnIdle { current = current.copy(paused = true) }
        compose.onNodeWithText("Listening paused").assertIsDisplayed()
        compose.onNodeWithText("Resume listening").assertIsDisplayed().performClick()
        assertEquals(HomeAction.RESUME, primary)
        compose.runOnIdle {
            current = current.copy(calling = false, handsFree = false, automatic = false, phase = VoicePhase.IDLE, paused = false)
        }
        compose.onNodeWithText("WhatsApp").performClick()
        assertEquals(MessagesKey, opened)
        compose.onNodeWithContentDescription("Settings").performClick()
        assertEquals(OptionsKey, opened)
        compose.runOnIdle { current = current.copy(route = Route.DIRECT, connected = true, battery = 82L, hasPair = true) }
        compose.onNodeWithText("82%").assertIsDisplayed()
        compose.onNodeWithText("Glasses").performClick()
        assertEquals(com.macedonga.visor.HomeKey, opened)
        picture("direct-fixture")
    }

    @Test fun phoneGeminiHomeShowsTheExistingPhoneWakePhraseAndNoPrismListeningControls() {
        current = current.copy(route = Route.PHONE_GEMINI, selected = Provider.GEMINI, ready = true,
            savedBluetooth = true, connected = true, permissions = true, launcher = true)
        home()
        compose.onNodeWithText("Say “Hey Google”").assertIsDisplayed()
        compose.onNodeWithText("Pause listening").assertDoesNotExist()
        picture("gemini-phone")
        compose.onNodeWithText("Open Gemini").assertIsDisplayed().performClick()
        assertEquals(HomeAction.GEMINI, primary)
        compose.runOnIdle { current = current.copy(launcher = false) }
        compose.onNodeWithText("Gemini settings").performClick()
        assertEquals(HomeAction.GOOGLE_SETTINGS, primary)
        compose.runOnIdle { current = current.copy(connected = false) }
        compose.onNodeWithText("Waiting for glasses").assertIsDisplayed()
        compose.onNodeWithText("Check connection").performClick()
        assertEquals(HomeAction.DEVICE, primary)
    }

    @Test @Config(qualifiers = "w375dp-h730dp-port-xhdpi")
    fun compactScreen() {
        home()
        compose.onNodeWithText("Set up Prism").performScrollTo().assertIsDisplayed()
        picture("compact")
    }

    @Test @Config(qualifiers = "w800dp-h375dp-land-xhdpi")
    fun landscape() {
        home()
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        compose.onNodeWithText("Set up Prism").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(HomeAction.SETUP, primary)
        picture("landscape")
    }

    @Test @Config(qualifiers = "w375dp-h760dp-port-xhdpi")
    fun largeType() {
        home(2f)
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        compose.onNodeWithText("Set up Prism").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(HomeAction.SETUP, primary)
        compose.onNodeWithText("WhatsApp").assertIsDisplayed()
        picture("large-type")
    }

    @Test @Config(qualifiers = "w850dp-h1250dp-port-mdpi")
    fun tablet() {
        home()
        compose.onNodeWithText("Set up Prism").assertIsDisplayed()
        picture("tablet")
    }

    @Test fun handsFreeShowsWhichPhraseArmsTheNextTurn() {
        var state by mutableStateOf(VoiceState(VoicePhase.ARMED, device = "Wayfarer", wake = WakeDuration.MANUAL, automatic = true))
        var interrupted = false
        var stopped = false
        compose.setContent {
            VisorTheme {
                HandsFreePanel(state, "ChatGPT", "Iris", false, {}, {}, {}, { interrupted = true }, { stopped = true })
            }
        }
        compose.onNodeWithText("Say “Hey Jarvis”").assertIsDisplayed()
        compose.onNodeWithText("Ready · Phone mic").assertIsDisplayed()
        compose.onNodeWithText("Phone mic level").assertDoesNotExist()
        compose.onNodeWithText("Interrupt").assertDoesNotExist()
        compose.onNodeWithText("End session").assertDoesNotExist()
        compose.onNodeWithText("Pause").assertIsDisplayed()
        picture("armed-fixture")
        compose.runOnIdle { state = state.copy(phase = VoicePhase.LOOKING, heard = "What am I looking at?") }
        compose.onNodeWithText("Looking through your glasses…").assertIsDisplayed()
        compose.onNodeWithText("Interrupt").performClick()
        assertTrue(interrupted)
        compose.runOnIdle { state = state.copy(phase = VoicePhase.ARMED, wake = WakeDuration.TEST, automatic = false, heard = "") }
        compose.onNodeWithText("Offline test").assertIsDisplayed()
        compose.onNodeWithText("Phone mic level").assertIsDisplayed()
        compose.runOnIdle { state = state.copy(firstSoundMs = 222, level = 47) }
        compose.onNodeWithText("Reply sent to Wayfarer.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Finish test").performScrollTo().performClick()
        assertTrue(stopped)
        compose.runOnIdle { state = state.copy(wake = WakeDuration.HOUR) }
        compose.onNodeWithText("Stop listening").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("End session").assertDoesNotExist()
    }

    @Test fun voiceControls() {
        var muted = false
        var ended = false
        compose.setContent {
            VisorTheme {
                ConversationScreen("Gemini Live", VoiceState(VoicePhase.LISTENING, true, "Wayfarer"), false,
                    {}, { muted = true }, {}, { ended = true }, {})
            }
        }
        compose.onNodeWithText("Listening").assertIsDisplayed()
        picture("talk-fixture")
        compose.onNodeWithText("Mute").performClick()
        compose.onNodeWithText("End session").performClick()
        assertTrue(muted && ended)
    }
}
