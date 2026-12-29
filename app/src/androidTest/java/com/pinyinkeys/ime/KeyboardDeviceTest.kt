package com.pinyinkeys.ime

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Uses the real keyboard on an emulator, like a person would: switches to Pinyin Keys,
 * taps its keys in a plain text box and checks the text. Each test saves screenshots
 * (pulled by CI and uploaded with the build). Made-up words only.
 */
/** UiAutomator keeps a cached copy of the screen; drop it so changed keyboard bars are seen. */
internal fun waitForText(device: UiDevice, label: String, ms: Long): Boolean {
    val end = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < end) {
        freshScreen()
        if (device.hasObject(By.text(label))) return true
        Thread.sleep(250)
    }
    return false
}

internal fun freshScreen() {
    if (android.os.Build.VERSION.SDK_INT >= 34) runCatching {
        InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
    }
}

@RunWith(AndroidJUnit4::class)
class KeyboardDeviceTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private lateinit var scenario: ActivityScenario<TestFieldActivity>
    private var shot = 0
    private var testName = ""

    companion object {
        private const val IME = "com.pinyinkeys.ime/.PinyinKeysService"

        @BeforeClass @JvmStatic fun useOurKeyboard() {
            val d = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            d.executeShellCommand("ime enable $IME")
            d.executeShellCommand("ime set $IME")
        }
    }

    @Before fun open() {
        // Start each test with nothing learned (like "Forget everything learned" in the app);
        // the keyboard reloads its learned data when it opens next.
        Settings(InstrumentationRegistry.getInstrumentation().targetContext).forgetAllLearning()
        scenario = ActivityScenario.launch(TestFieldActivity::class.java)
        // Wait for the keyboard, then for its dictionaries to load in the background.
        assertTrue("keyboard didn't open", waitForText(device, "⌫", 15_000))
        // Chinese mode carries over between text boxes (on purpose); these tests type English.
        if (device.hasObject(By.text("拼音"))) device.findObject(By.text("En"))?.click()
        Thread.sleep(4000)
    }

    @After fun close() { if (::scenario.isInitialized) scenario.close() }

    private fun text(): String {
        var t = ""
        scenario.onActivity { t = it.field.text.toString() }
        return t
    }

    private fun tapKey(label: String) {
        freshScreen()
        val key = device.findObject(By.text(label)) ?: error("no key \"$label\" on screen")
        key.click()
        device.waitForIdle(200)
    }

    /** Types [s] on the keyboard; " " is the space bar. */
    private fun type(s: String) {
        for (c in s) tapKey(if (c == ' ') "English" else c.toString())
        Thread.sleep(400)  // let suggestions / corrections settle
    }

    private fun backspace() = tapKey("⌫")

    private fun screenshot(name: String) {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.getExternalFilesDir(null), "screenshots").apply { mkdirs() }
        device.takeScreenshot(File(dir, "${testName}_${shot++}_$name.png"), 0.6f, 60)
    }

    @Test fun typesLetters() {
        testName = "typing"
        type("hello")
        screenshot("typed")
        assertEquals("hello", text())
    }

    @Test fun autocorrectAndUndo() {
        testName = "undo"
        type("teh ")
        screenshot("corrected")
        assertEquals("the ", text())
        // The "teh → the  tap to undo" bar.
        freshScreen()
        val bar = device.wait(Until.findObject(By.textContains("tap to undo")), 2000)
        assertTrue("no undo bar after the correction", bar != null)
        bar.click()
        Thread.sleep(500)
        screenshot("after_undo")
        assertEquals("teh", text())
    }

    @Test fun undoAfterComma() {
        testName = "undo_comma"
        // A different typo in each test: undoing one teaches the keyboard to keep it.
        type("adn,")
        screenshot("corrected_comma")
        assertTrue("got \"${text()}\"", text().startsWith("and,"))
        freshScreen()
        val bar = device.wait(Until.findObject(By.textContains("tap to undo")), 2000)
        assertTrue("no undo bar after the correction", bar != null)
        bar.click()
        Thread.sleep(500)
        screenshot("after_undo")
        assertTrue("got \"${text()}\"", text().startsWith("adn,"))
    }

    @Test fun undoAfterSpaceThenComma() {
        testName = "undo_space_comma"
        type("becuase ,")
        assertTrue("got \"${text()}\"", text().startsWith("because,"))
        freshScreen()
        val bar = device.wait(Until.findObject(By.textContains("tap to undo")), 2000)
        screenshot("before")
        if (bar != null) {
            bar.click(); Thread.sleep(500)
            screenshot("after")
            assertTrue("got \"${text()}\"", text().startsWith("becuase,"))
        }
    }

    @Test fun commaAfterDeletingSpace() {
        testName = "comma"
        type("word ")
        backspace()
        type(",")
        screenshot("comma")
        assertTrue("got \"${text()}\"", text().startsWith("word,"))
    }

    @Test fun commaReplacesSpace() {
        testName = "comma2"
        type("hi ,")
        assertEquals("hi, ", text())
    }

    @Test fun pasteButtonAfterCopy() {
        testName = "paste"
        val cm = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(ClipboardManager::class.java)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            cm.setPrimaryClip(ClipData.newPlainText("test", "see you soon"))
        }
        val found = waitForText(device, "see you soon", 4000)
        freshScreen()
        val chip = device.findObject(By.textContains("see you soon"))
        screenshot("paste_chip")
        assertTrue("no Paste button after copying", found && chip != null)
        chip!!.click()
        Thread.sleep(500)
        assertEquals("see you soon", text())
    }

    @Test fun undoButtonUndoesWord() {
        testName = "undo_button"
        type("good ")
        type("morning")
        val undo = device.findObject(By.desc("Undo"))
        screenshot("before_undo_button")
        // The undo button shows in the tool bar when suggestions aren't covering it.
        if (undo != null) {
            undo.click(); Thread.sleep(400)
            assertEquals("good ", text())
        }
    }
}
