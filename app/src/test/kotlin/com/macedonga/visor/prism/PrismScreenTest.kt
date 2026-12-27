// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism
import com.macedonga.visor.core.assistant.AssistantPhase
import com.macedonga.visor.settings.WakeWordModel
import com.macedonga.visor.settings.WakeStep
import kotlinx.coroutines.flow.MutableStateFlow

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
    private var current by mutableStateOf(HomeState())
    private var opened: NavKey? = null
    private var dark by mutableStateOf(false)

    private fun home(scale: Float = 1f) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                VisorTheme(colors = prismColors(dark)) {
                    PrismHome(current) { opened = it }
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

    @Test @Config(qualifiers = "w375dp-h730dp-port-xhdpi")
    fun compactScreen() {
        home()
        compose.onNodeWithText("Set up glasses").performScrollTo().assertIsDisplayed()
        picture("compact")
    }

    @Test @Config(qualifiers = "w800dp-h375dp-land-xhdpi")
    fun landscape() {
        home()
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        compose.onNodeWithText("Set up glasses").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(DevicesKey, opened)
        picture("landscape")
    }

    @Test @Config(qualifiers = "w375dp-h760dp-port-xhdpi")
    fun largeType() {
        home(2f)
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        compose.onNodeWithText("Set up glasses").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(DevicesKey, opened)
        compose.onNodeWithText("WhatsApp").assertIsDisplayed()
        picture("large-type")
    }

    @Test @Config(qualifiers = "w850dp-h1250dp-port-mdpi")
    fun tablet() {
        home()
        compose.onNodeWithText("Set up glasses").assertIsDisplayed()
        picture("tablet")
    }

    private val active = HomeState(
        hasPair = true, direct = true, connected = true, allowed = true,
        enabled = true, configured = true, phase = AssistantPhase.LISTENING, selected = Provider.GEMINI,
        battery = 82, case = 65, custom = true, name = "Hey Jarvis", wakeEnabled = true, assistantEnabled = true,
    )

    @Test fun trainedGlassesReturnToGeminiInBothThemes() {
        current = active
        home()
        compose.onNodeWithText("Say “Hey Jarvis”").assertIsDisplayed()
        compose.onNodeWithText("Gemini is ready on your glasses.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Glasses 82%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Case 65%").assertIsDisplayed()
        compose.onNodeWithText("Change assistant").assertDoesNotExist()
        compose.onNodeWithText("ChatGPT").assertDoesNotExist()
        picture("home-light")
        compose.runOnIdle { dark = true }
        picture("home-dark")
        compose.onNodeWithText("Say “Hey Jarvis”").performClick()
        assertEquals(WakeKey, opened)
        compose.runOnIdle { current = active.copy(custom = false) }
        compose.onNodeWithText("Say “Hey Meta”").assertIsDisplayed()
        compose.runOnIdle { current = active.copy(custom = true, name = null) }
        compose.onNodeWithText("Your wake phrase is on").assertIsDisplayed()
        compose.onNodeWithText("Say “Hey Meta”").assertDoesNotExist()
    }

    @Test fun setupNeverLooksConnectedAndDoesNotAdvertiseOtherHeadsets() {
        home()
        compose.onNodeWithText("Set up glasses").assertIsDisplayed().performClick()
        assertEquals(DevicesKey, opened)
        compose.onNodeWithText("Connected").assertDoesNotExist()
        compose.onNodeWithText("Connected for media").assertDoesNotExist()
        compose.onNodeWithText("WhatsApp").assertIsDisplayed()
        compose.onNodeWithText("Glasses").assertIsDisplayed()
        compose.onNodeWithText("Gallery").assertIsDisplayed()
        compose.onNodeWithContentDescription("Settings").performClick()
        assertEquals(OptionsKey, opened)
        compose.runOnIdle { dark = true }
        picture("launch-dark")
    }

    @Test fun onlyAnApprovedRegisteredSessionShouldRecommendAWakePhrase() {
        assertEquals(VoiceHubKey, active.copy(configured = false).prompt().page)
        assertEquals(WakeKey, active.copy(custom = false, wakeEnabled = false).prompt().page)
        assertEquals(WakeKey, active.copy(assistantEnabled = false).prompt().page)
        assertEquals(VoiceHubKey, active.copy(enabled = false).prompt().page)
        assertEquals(VoiceHubKey, active.copy(phase = AssistantPhase.WAITING).prompt().page)
        assertEquals(DevicesKey, active.copy(connected = false).prompt().page)
        assertEquals(DevicesKey, active.copy(direct = false).prompt().page)
        assertEquals(DevicesKey, active.copy(rejected = true).prompt().page)
        assertEquals("Say “Hey Jarvis”", active.copy(wakeEnabled = false).prompt().title)
        val separate = active.copy(separateServer = true)
        assertEquals("Custom phrase uses a different server", separate.prompt().title)
        assertEquals(WakeKey, separate.prompt().page)
        assertEquals("Say “Hey Meta”", separate.copy(custom = false).prompt().title)
        assertEquals(true, activeCustomPhrase(true, null, true, false))
        assertEquals(false, activeCustomPhrase(true, "false", true, false))
        assertNull(activeCustomPhrase(false, "true", null, false))
    }

    @Test @Config(qualifiers = "w320dp-h620dp-port-xhdpi")
    fun narrowConnectedLayout() {
        current = active
        home()
        compose.onNodeWithText("Say “Hey Jarvis”").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        compose.onNodeWithText("WhatsApp").assertIsDisplayed()
        picture("compact-ready")
    }

    @Test fun wakeOptionsDoNotReplaceAReportedPhraseOnEntryAndDisableWritesWhileBusy() {
        var restoring = 0
        var trainings = 0
        var saving by mutableStateOf(false)
        current = active.copy(tone = true)
        compose.setContent {
            VisorTheme(colors = prismColors(false)) {
                Page("Wake phrase", {}) {
                    WakeOptions(current, "Hey Jarvis", saving, enable = { fail("assistant was enabled") },
                        train = { trainings++ }, change = { _, _ -> fail("unsolicited write") }, restore = { restoring++ })
                }
            }
        }
        compose.onNodeWithText("Last wake").assertIsDisplayed()
        compose.onNodeWithText("Switch to Hey Meta").assertIsDisplayed()
        compose.onNodeWithText("Train a different phrase").assertIsEnabled()
        assertEquals(0, restoring)
        assertEquals(0, trainings)
        picture("wake")
        compose.runOnIdle { saving = true }
        compose.onNodeWithText("Train a different phrase").assertIsNotEnabled()
        compose.onNodeWithText("Switch to Hey Meta").performClick()
        compose.runOnIdle { assertEquals(0, restoring); saving = false }
        compose.onNodeWithText("Switch to Hey Meta").performClick()
        compose.runOnIdle { assertEquals(1, restoring); current = active.copy(custom = false) }
        compose.onNodeWithText("Use “Hey Jarvis”").assertIsDisplayed()
        compose.onNodeWithText("Train a custom phrase").performClick()
        compose.runOnIdle { assertEquals(1, trainings) }
    }

    @Test fun trainOnePhraseWithThreeRecordingsAndReleaseOnBack() {
        var closed = false
        var leaving = false
        val fake = object : WakeWordModel {
            override val enrolled = MutableStateFlow<String?>(null)
            override val phase = MutableStateFlow(AssistantPhase.LISTENING)
            override val level = MutableStateFlow(.68f)
            override val step = MutableStateFlow<WakeStep>(WakeStep.Phrase)
            override val phrase = MutableStateFlow("")
            override fun enter() {}
            override fun leave() { leaving = true }
            override fun turnOff() = error("Never disable an existing wake on entry")
            override fun setPhrase(text: String) { phrase.value = text }
            override fun begin() { step.value = WakeStep.Take(0) }
            override fun record() {
                val n = 1 + (step.value as WakeStep.Take).index
                step.value = if (n == 3) WakeStep.Enrolling else WakeStep.Take(n)
            }
            override fun retry() { step.value = WakeStep.Phrase }
        }
        var show by mutableStateOf(true)
        compose.setContent {
            VisorTheme(colors = prismColors(true)) {
                if (show) TrainPhrase(fake, null, false, "en_US", {}) { closed = true; show = false }
            }
        }
        compose.onNodeWithText("Hey Jarvis").assertIsDisplayed()
        compose.onNodeWithText("Start training").performClick()
        assertEquals("Hey Jarvis", fake.phrase.value)
        for (n in 1..3) {
            compose.onNodeWithText("Sample $n of 3").assertIsDisplayed()
            if (n == 2) picture("wake-training")
            compose.onNodeWithText("Record").performClick()
        }
        compose.onNodeWithText("Phrase learned").assertDoesNotExist()
        compose.runOnIdle { fake.step.value = WakeStep.Enrolled("Hey Jarvis") }
        compose.onNodeWithText("Phrase learned").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle { assertTrue(closed && leaving) }
    }
}
