// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject
import androidx.test.uiautomator.UiSelector
import cool.gravitas.palette.media.MediaRepository
import cool.gravitas.palette.media.PaletteFeatures
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 34)
class CompositionFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val repository = MediaRepository(context)

    @Test
    fun combinesTwoSavedStickersAndRestoresTheWorkspaceThroughOsNavigation() {
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("cmd overlay enable-exclusive --category --user 0 com.android.internal.systemui.navbar.gestural")
        val key = UUID.randomUUID().toString().take(8)
        val blue = fixture("Blue $key", Color.BLUE)
        val red = fixture("Red $key", Color.RED)
        val savedName = "${red.name} remix"
        try {
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
                click(await(UiSelector().descriptionStartsWith("${red.name}, ")))
                click(awaitText("Open in Studio"))
                awaitText("Sticker studio")
                click(awaitText("Add sticker"))
                awaitText("Add a sticker")
                edge(right = true)
                awaitText("Add a sticker")
                val search = await(UiSelector().description("Search stickers"))
                click(search)
                awaitIme(visible = true)
                assertTrue(search.setText("Blue"))
                edge(right = false)
                awaitIme(visible = false)
                awaitText("Add a sticker")
                click(awaitText(blue.name))

                val workspace = await(UiSelector().descriptionStartsWith("Sticker workspace"))
                val bounds = workspace.visibleBounds
                val inset = 10f * context.resources.displayMetrics.density
                val side = minOf(bounds.width(), bounds.height()) - 2 * inset
                fun x(pixel: Int) = (bounds.exactCenterX() + (pixel / 512f - .5f) * side).toInt()
                fun y(pixel: Int) = (bounds.exactCenterY() + (pixel / 512f - .5f) * side).toInt()
                assertTrue(device.swipe(x(232), y(232), x(372), y(232), 20))
                assertTrue(device.swipe(x(497), y(357), x(427), y(287), 20))

                val back = UiSelector().description("Move layer backward")
                val forward = UiSelector().description("Move layer forward")
                click(await(back))
                assertFalse(await(back).isEnabled)
                click(await(forward))
                assertFalse(await(forward).isEnabled)
                val adjust = UiSelector().description("Rotate or outline selected layer")
                click(await(adjust))
                click(await(UiSelector().description("Rotate right 90 degrees")))
                awaitText("Rotation · 90°")
                click(await(UiSelector().description("Remove the layer outline")))
                awaitText("Outline · None")
                val slider = await(UiSelector().description("Outline width")).visibleBounds
                device.executeShellCommand("input tap ${slider.right - 15} ${slider.centerY()}")
                val adjustedOutline = await(UiSelector().textMatches("Outline · (1[5-9]|20)")).text
                click(awaitText("Done"))
                device.takeScreenshot(File(context.getExternalFilesDir(null), "composition-workspace.png"))

                scenario.recreate()
                assertFalse(await(forward).isEnabled)
                edge(right = false)
                val confirmation = awaitText("Keep draft & go back")
                click(awaitText("Cancel"))
                assertTrue(confirmation.waitUntilGone(5000))
                awaitText("Sticker studio")
                edge(right = false)
                click(awaitText("Keep draft & go back"))
                awaitText("Open in Studio")
                edge(right = true)
                awaitText("Sticker studio")
                assertFalse(await(forward).isEnabled)
                click(await(adjust))
                awaitText("Rotation · 90°")
                awaitText(adjustedOutline)
                click(awaitText("Done"))
                assertNull(repository.list().find { it.name == savedName })

                click(awaitText("Save as new"))
                click(awaitText("Save sticker"))
                await(UiSelector().className("android.widget.TextView").text(savedName))
                click(awaitText("Open in Studio"))
                // The resulting sticker can itself be used as a layer in a new workspace.
                awaitText("Sticker studio")
                assertEquals(1, repository.list().count { it.name == savedName })
                val saved = repository.list().single { it.name == savedName }
                assertNotEquals(red.id, saved.id)
                assertNotEquals(blue.id, saved.id)
                assertTrue(repository.file(red).readBytes().contentEquals(fixtureBytes(Color.RED)))
                assertTrue(repository.file(blue).readBytes().contentEquals(fixtureBytes(Color.BLUE)))
                val output = requireNotNull(BitmapFactory.decodeFile(repository.file(saved).path))
                try {
                    assertEquals(512, output.width)
                    assertEquals(512, output.height)
                    assertEquals(0, Color.alpha(output.getPixel(35, 35)))
                    assertEquals(Color.RED, output.getPixel(150, 200))
                    assertEquals(Color.BLUE, output.getPixel(395, 200))
                    assertEquals(Color.WHITE, output.getPixel(430, 200))
                    assertEquals(Color.RED, output.getPixel(442, 200))
                    assertEquals(Color.RED, output.getPixel(395, 315))
                } finally {
                    output.recycle()
                }
                val clean = requireNotNull(BitmapFactory.decodeFile(requireNotNull(repository.stickerBaseFile(saved)).path))
                try { assertEquals(Color.RED, clean.getPixel(430, 200)) } finally { clean.recycle() }
            }
        } finally {
            repository.list().filter { it.id in setOf(red.id, blue.id) || it.name == savedName }.forEach { repository.delete(it.id) }
        }
    }

    private fun fixture(name: String, color: Int) = repository.save(
        PaletteFeatures.stickers, "image/png", fixtureBytes(color), name, emptyList(), "Studio fixtures",
    )

    private fun fixtureBytes(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        try {
            Canvas(bitmap).drawRect(64f, 64f, 448f, 448f, Paint().apply { this.color = color })
            return ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                it.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun edge(right: Boolean) {
        val width = device.displayWidth
        val y = (device.displayHeight * .45f).toInt()
        val start = if (right) width - 2 else 1
        val end = (width * if (right) .55f else .45f).toInt()
        device.executeShellCommand("input swipe $start $y $end $y 300")
        device.waitForIdle()
    }

    private fun awaitText(label: String) = await(UiSelector().textMatches("(?i)${Regex.escape(label)}"))

    private fun awaitIme(visible: Boolean) {
        val deadline = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < deadline) {
            val shown = device.executeShellCommand("dumpsys input_method | grep mInputShown")
                .contains("mInputShown=true")
            if (shown == visible) return
            SystemClock.sleep(100)
        }
        fail("Expected keyboard visibility to be $visible")
    }

    private fun await(selector: UiSelector): UiObject = device.findObject(selector).also {
        assertTrue("Expected $selector", it.waitForExists(8000))
    }

    private fun click(view: UiObject) {
        val bounds = view.visibleBounds
        assertFalse("Tap target has no visible bounds", bounds.isEmpty)
        device.executeShellCommand("input tap ${bounds.centerX()} ${bounds.centerY()}")
        device.waitForIdle()
    }
}
