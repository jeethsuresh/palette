// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette

import android.graphics.Rect
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import cool.gravitas.palette.keyboardmedia.MediaSelectorView
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R as KeyboardR
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises actual IME window geometry, soft-key delivery and editor privacy boundaries. */
@RunWith(AndroidJUnit4::class)
class KeyboardPanelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val ime = "cool.gravitas.palette/helium314.keyboard.latin.LatinIME"
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun root(): View = KeyboardSwitcher.getInstance().wrapperView.rootView
    private fun panel(): MediaSelectorView = root().findViewById(KeyboardR.id.palette_media)
    private fun toggle(): View = root().findViewById(KeyboardR.id.palette_stickers_toggle)
    private fun keys(): View = KeyboardSwitcher.getInstance().wrapperView
    private fun await(message: String, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < deadline) {
            var ready = false
            main { ready = runCatching(predicate).getOrDefault(false) }
            if (ready) return
            SystemClock.sleep(50)
        }
        var details = ""
        main { details = runCatching { "panel=${panel().height}, layout=${panel().layoutParams.height}, shown=${panel().isShown}, open=${panel().searching}, query=${panel().editingQuery}, keys=${keys().height}/${keys().visibility}, toggle=${toggle().isShown}" }.getOrElse { it.toString() } }
        fail("$message: $details")
    }
    private fun tap(view: () -> View) {
        device.waitForIdle()
        var x = 0; var y = 0
        main {
            val target = view()
            assertTrue(target.getGlobalVisibleRect(Rect()))
            // IME global-visible bounds are window-relative; UiDevice uses screen coordinates.
            val location = IntArray(2); target.getLocationOnScreen(location)
            x = location[0] + target.width / 2; y = location[1] + target.height / 2
        }
        device.executeShellCommand("input tap $x $y")
    }
    private fun tapKey(code: Int) {
        device.waitForIdle()
        var x = 0; var y = 0
        main {
            val keyboardView = KeyboardSwitcher.getInstance().mainKeyboardView
            val keyboard = requireNotNull(keyboardView.keyboard)
            val key = requireNotNull(keyboard.getKey(code) ?: keyboard.getKey(Character.toUpperCase(code)))
            val location = IntArray(2); keyboardView.getLocationOnScreen(location)
            x = location[0] + key.x + key.width / 2
            y = location[1] + key.y + key.height / 2
        }
        device.executeShellCommand("input tap $x $y")
    }
    private fun child(description: String): View = find(root(), description) ?: error("Missing $description")
    private fun find(view: View, description: String): View? {
        if (view.contentDescription == description || view is android.widget.TextView && view.text.toString().equals(description, ignoreCase = true)) return view
        if (view is android.view.ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), description)?.let { return it }
        return null
    }

    @Test @SdkSuppress(minSdkVersion = 34)
    fun toolbarReplacesKeysSearchStaysLocalAndNewEditorsStartClosed() {
        device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("cmd overlay enable-exclusive --category --user 0 com.android.internal.systemui.navbar.gestural")
        val oldIme = device.executeShellCommand("settings get secure default_input_method").trim()
        val oldHardware = device.executeShellCommand("settings get secure show_ime_with_hard_keyboard").trim()
        try {
            device.executeShellCommand("ime enable $ime")
            device.executeShellCommand("ime set $ime")
            device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val setup = device.findObject(UiSelector().description("Palette Keyboard · set up & try"))
                assertTrue(setup.waitForExists(5000)); setup.click()
                val field = device.findObject(UiSelector().description("Try Palette Keyboard"))
                assertTrue(field.waitForExists(5000)); field.click()
                await("Normal keyboard did not open") { keys().isShown && keys().height > 0 && toggle().isShown }
                var height = 0; var top = 0
                main {
                    assertEquals(View.GONE, panel().visibility)
                    assertFalse(panel().searching)
                    height = keys().height
                    val strip = Rect(); assertTrue(toggle().getGlobalVisibleRect(strip))
                    top = IntArray(2).also { toggle().getLocationOnScreen(it) }[1]
                    val expand = Rect(); root().findViewById<View>(KeyboardR.id.suggestions_strip_toolbar_key).getGlobalVisibleRect(expand)
                    assertTrue("Sticker action must be left of the existing toolbar", strip.right <= expand.left)
                }
                tap { toggle() }
                await("Sticker grid did not replace keys (expected $height)") { panel().isShown && !panel().editingQuery && !keys().isShown && panel().height == height }
                main {
                    val strip = Rect(); assertTrue(toggle().getGlobalVisibleRect(strip))
                    assertEquals("Browsing must retain keyboard height", top, IntArray(2).also { toggle().getLocationOnScreen(it) }[1])
                    assertEquals("Back to typing", toggle().contentDescription)
                }
                device.takeScreenshot(java.io.File(context.getExternalFilesDir(null), "keyboard-panel.png"))
                tap { child("Search") }
                await("Search typing did not open") { panel().editingQuery && keys().isShown }
                // Real soft keys must search locally without entering text in the receiving field.
                for (letter in "cat") tapKey(letter.code)
                await("Search text was not captured locally") { child("Search stickers: cat").isShown }
                scenario.onActivity { activity -> assertEquals("", activity.findViewById<android.view.ViewGroup>(android.R.id.content).let { find(it,"Try Palette Keyboard") as android.widget.EditText }.text.toString()) }
                tapKey(10)
                await("Enter must return to sticker results") { !panel().editingQuery && !keys().isShown && panel().height == height }
                tap { toggle() }
                await("Normal keys were not restored") { !panel().searching && keys().isShown && keys().height == height }
                for (letter in "ok") tapKey(letter.code)
                scenario.onActivity { activity -> assertEquals("ok", (find(activity.window.decorView,"Try Palette Keyboard") as android.widget.EditText).text.toString().lowercase()) }
                // Dismissing the IME while browsing must reopen with normal keys.
                tap { toggle() }; await("Grid not reopened") { panel().searching && !keys().isShown }
                device.executeShellCommand("input swipe 1 ${device.displayHeight * 45 / 100} ${device.displayWidth * 45 / 100} ${device.displayHeight * 45 / 100} 300")
                await("Back must dismiss the IME") { !keys().isShown && !panel().isShown }
                field.click()
                await("IME reopen must start with keys") { toggle().isShown && keys().isShown && !panel().searching }
                device.executeShellCommand("input keyevent 4")
                await("Hardware Back must dismiss the IME") { !keys().isShown && !panel().isShown }
                field.click()
                await("Hardware Back reopen must start with keys") { toggle().isShown && keys().isShown && !panel().searching }
                // Restarting on a password editor clears the panel and removes its entry point.
                scenario.onActivity { activity ->
                    val editor = find(activity.window.decorView,"Try Palette Keyboard") as android.widget.EditText
                    editor.setText(""); editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    activity.getSystemService(InputMethodManager::class.java).restartInput(editor)
                }
                await("Password editor must hide stickers") { !toggle().isShown && !panel().searching && !panel().isShown && keys().isShown }
            }
        } finally {
            if (oldIme.isNotBlank() && oldIme != "null") device.executeShellCommand("ime set $oldIme")
            if (oldHardware == "null") device.executeShellCommand("settings delete secure show_ime_with_hard_keyboard")
            else device.executeShellCommand("settings put secure show_ime_with_hard_keyboard $oldHardware")
        }
    }
}
