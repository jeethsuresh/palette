// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import cool.gravitas.palette.media.MediaRepository
import cool.gravitas.palette.media.PaletteFeatures
import cool.gravitas.palette.stickers.StickerCanvas
import cool.gravitas.palette.stickers.StickerDocument
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StudioFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    @Test @SdkSuppress(minSdkVersion = 34)
    fun realMaskStrokeSurvivesRotationAndOsBackForwardWithoutSavingAgain() {
        device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("cmd overlay enable-exclusive --category --user 0 com.android.internal.systemui.navbar.gestural")
        val repository = MediaRepository(context)
        val initialCount = repository.list().size
        val oldFolders = context.cacheDir.listFiles().orEmpty().map { it.name }.toSet()
        val photo = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(255, 210, 180)) }
        android.graphics.Canvas(photo).apply {
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(105, 65, 190) }
            drawCircle(230f, 256f, 150f, paint)
            paint.color = Color.WHITE; drawCircle(190f, 230f, 17f, paint); drawCircle(270f, 230f, 17f, paint)
        }
        val bytes = ByteArrayOutputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
        photo.recycle()
        val item = repository.save(PaletteFeatures.stickers, "image/png", bytes, "Studio navigation fixture", emptyList(), "Test fixtures")
        try {
            val uri = repository.uri(item)
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_SEND; type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("Synthetic photo", uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                awaitCanvas(scenario)
                val rect = Rect()
                scenario.onActivity { activity -> assertTrue(requireNotNull(canvas(activity.window.decorView)).getGlobalVisibleRect(rect)) }
                assertTrue(device.swipe(rect.centerX() - 16, rect.centerY(), rect.centerX() + 16, rect.centerY(), 12))
                lateinit var saved: StickerDocument.EditState
                scenario.onActivity { activity ->
                    val view = requireNotNull(canvas(activity.window.decorView))
                    assertTrue(view.document.hasInclusion)
                    assertTrue(view.document.keepMask.any { (it.toInt() and 255) > 0 })
                    view.document.checkpoint(); view.document.brush(256f, 256f, 10f, false)
                    view.refresh(); view.onEdited()
                    saved = view.document.snapshot()
                }
                device.takeScreenshot(File(context.getExternalFilesDir(null), "studio-editor-mask.png"))
                // Exercise the actual bundled algorithm through the app's production action.
                scenario.onActivity { activity -> requireNotNull(autoButton(activity.window.decorView)).performClick() }
                awaitCanvas(scenario)
                scenario.onActivity { activity ->
                    val document = requireNotNull(canvas(activity.window.decorView)).document
                    assertNotNull(document.automaticMask)
                    assertEquals(0, Color.alpha(document.cutout().getPixel(256, 256)))
                    assertTrue(Color.alpha(document.cutout().getPixel(230, 380)) > 200)
                    saved = document.snapshot()
                }
                scenario.onActivity { activity ->
                    val view=requireNotNull(canvas(activity.window.decorView))
                    view.document.checkpoint();view.document.brush(230f,380f,7f,false);view.refresh();view.onEdited()
                    requireNotNull(autoButton(activity.window.decorView)).performClick()
                }
                awaitCanvas(scenario)
                scenario.onActivity { activity ->
                    val document=requireNotNull(canvas(activity.window.decorView)).document
                    assertEquals(0,Color.alpha(document.cutout().getPixel(230,380)))
                    assertEquals(0,Color.alpha(document.cutout().getPixel(256,256)))
                    saved=document.snapshot()
                }
                scenario.recreate(); awaitCanvas(scenario); assertDraft(scenario, saved)
                // A committed real OS Back opens the editor's keep-draft dialog.
                edge(false)
                assertTrue(device.findObject(UiSelector().textMatches("(?i)Keep draft & go back")).waitForExists(5000))
                device.findObject(UiSelector().textMatches("(?i)Cancel")).click(); assertDraft(scenario, saved)
                edge(false)
                assertTrue(device.findObject(UiSelector().textMatches("(?i)Keep draft & go back")).waitForExists(5000))
                device.findObject(UiSelector().textMatches("(?i)Keep draft & go back")).click()
                assertTrue(device.findObject(UiSelector().text("Create a sticker")).waitForExists(5000))
                edge(true); awaitCanvas(scenario); assertDraft(scenario, saved)
                assertEquals(initialCount + 1, repository.list().size)
            }
        } finally {
            repository.delete(item.id)
            context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("draft-") && it.name !in oldFolders }.forEach { it.deleteRecursively() }
        }
    }

    private fun edge(right: Boolean) {
        val width = device.displayWidth; val y = (device.displayHeight * .45f).toInt()
        val start = if (right) width - 2 else 1
        val end = (width * if (right) .55f else .45f).toInt()
        device.executeShellCommand("input swipe $start $y $end $y 300")
    }
    private fun assertDraft(scenario: ActivityScenario<MainActivity>, expected: StickerDocument.EditState) {
        scenario.onActivity { activity ->
            val document = requireNotNull(canvas(activity.window.decorView)).document
            assertArrayEquals(expected.keep, document.keepMask); assertArrayEquals(expected.erase, document.eraseMask); assertArrayEquals(expected.automatic, document.automaticMask)
        }
    }
    private fun awaitCanvas(scenario: ActivityScenario<MainActivity>) {
        val deadline = SystemClock.uptimeMillis() + 15000
        while (SystemClock.uptimeMillis() < deadline) {
            var ready = false
            scenario.onActivity { ready = it.hasWindowFocus() && canvas(it.window.decorView)?.let { view -> view.isEnabled && view.isLaidOut } == true }
            if (ready) { instrumentation.waitForIdleSync(); return }
            SystemClock.sleep(50)
        }
        fail("Sticker editor did not open")
    }
    private fun autoButton(view: View): View? {
        if (view.contentDescription == "Auto cutout") return view
        if (view is ViewGroup) for (index in 0 until view.childCount) autoButton(view.getChildAt(index))?.let { return it }
        return null
    }
    private fun canvas(view: View): StickerCanvas? {
        if (view is StickerCanvas) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) canvas(view.getChildAt(index))?.let { return it }
        return null
    }
}
