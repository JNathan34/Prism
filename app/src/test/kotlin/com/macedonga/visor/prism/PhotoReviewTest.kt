// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import com.macedonga.visor.core.design.VisorTheme
import java.io.ByteArrayOutputStream
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h892dp-port-xhdpi")
class PhotoReviewTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val frames = mutableListOf<ByteArray>()
    private var permitted = true

    @After fun clear() { PhotoShare.clear() }

    private fun page(withGemini: Boolean) {
        if (withGemini) {
            val target = ComponentName(GEMINI_APP, GEMINI_APP + ".Receive")
            val manager = shadowOf(ui.activity.packageManager)
            manager.addActivityIfNotPresent(target).apply { exported = true }
            manager.addIntentFilterForActivity(target, IntentFilter(Intent.ACTION_SEND).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("image/jpeg")
            })
        }
        val pixels = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        pixels.eraseColor(Color.rgb(10, 20, 250))
        val bytes = ByteArrayOutputStream().use { out ->
            pixels.compress(Bitmap.CompressFormat.JPEG, 95, out)
            out.toByteArray()
        }
        ui.setContent {
            VisorTheme {
                Column {
                    PhotoReviewControls { active ->
                        assertTrue(active())
                        val copy = bytes.copyOf()
                        frames.add(copy)
                        CameraFrame(copy) { active() && permitted }
                    }
                }
            }
        }
        ui.onNodeWithText("Take a glasses photo").assertIsDisplayed()
        ui.onNodeWithText("Share with Gemini").assertDoesNotExist()
        assertTrue(frames.isEmpty())
        assertTrue(ui.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        assertNull(shadowOf(ui.activity).nextStartedActivity)
    }

    private fun take() {
        ui.onNodeWithText("Take a glasses photo").performClick()
        ui.waitUntil(timeoutMillis = 5_000) {
            ui.onAllNodesWithContentDescription("Photo from your glasses").fetchSemanticsNodes().isNotEmpty()
        }
        assertNull(shadowOf(ui.activity).nextStartedActivity)
    }

    @Test fun sendRequiresASecondTapAndGoesOnlyToTheSpecificImageHandler() {
        page(withGemini = true)
        take()
        val original = frames.single().copyOf()
        ui.onNodeWithText("Share with Gemini").assertIsDisplayed().performClick()
        ui.onNodeWithText("Take a glasses photo").assertIsDisplayed()
        val sent = requireNotNull(shadowOf(ui.activity).nextStartedActivity)
        assertEquals(Intent.ACTION_SEND, sent.action)
        assertEquals(GEMINI_APP, sent.`package`)
        assertEquals("image/jpeg", sent.type)
        assertTrue(sent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, sent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val uri = requireNotNull(sent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertArrayEquals(original, PhotoShare.copy(uri))
        assertTrue(frames.single().all { it == 0.toByte() })
    }

    @Test fun genericPhotoSharingUsesTheSystemChooserAndDiscardRevokesThePreview() {
        page(withGemini = false)
        take()
        ui.onNodeWithText("Share with Gemini").assertDoesNotExist()
        ui.onNodeWithText("Discard photo").performClick()
        ui.onNodeWithText("Take a glasses photo").assertIsDisplayed()
        assertTrue(frames.single().all { it == 0.toByte() })
        assertNull(shadowOf(ui.activity).nextStartedActivity)
        take()
        ui.onNodeWithText("Share photo…").performClick()
        ui.onNodeWithText("Take a glasses photo").assertIsDisplayed()
        val chooser = requireNotNull(shadowOf(ui.activity).nextStartedActivity)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val intent = requireNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertNull(intent.`package`)
        assertEquals(2, frames.size)
        assertTrue(frames.all { shot -> shot.all { it == 0.toByte() } })
    }

    @Test fun losingTheCameraOrLeavingThePageClearsTheFrameWithoutSendingIt() {
        page(withGemini = true)
        take()
        permitted = false
        ui.mainClock.advanceTimeBy(600)
        ui.onNodeWithText("Take a glasses photo").assertIsDisplayed()
        assertTrue(frames.single().all { it == 0.toByte() })
        permitted = true
        take()
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        ui.onNodeWithContentDescription("Photo from your glasses").assertDoesNotExist()
        ui.onNodeWithText("Take a glasses photo").assertIsDisplayed()
        assertNull(shadowOf(ui.activity).nextStartedActivity)
        assertEquals(2, frames.size)
        assertTrue(frames.all { shot -> shot.all { it == 0.toByte() } })
    }
}
