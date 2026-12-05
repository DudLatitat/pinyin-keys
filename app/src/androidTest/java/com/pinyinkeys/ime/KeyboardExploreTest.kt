package com.pinyinkeys.ime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Point
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A wider walk through the keyboard on the emulator: Chinese typing, emoji, panels,
 * predictions, hints, shift, symbols, glide, special fields. Made-up words only.
 */
@RunWith(AndroidJUnit4::class)
class KeyboardExploreTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private var scenario: ActivityScenario<TestFieldActivity>? = null
    private var name = ""
    private var shot = 0

    private fun open(test: String, type: String? = null) {
        name = test
        device.executeShellCommand("ime enable com.pinyinkeys.ime/.PinyinKeysService")
        device.executeShellCommand("ime set com.pinyinkeys.ime/.PinyinKeysService")
        Settings(inst.targetContext).forgetAllLearning()
        val intent = Intent(inst.targetContext, TestFieldActivity::class.java)
        if (type != null) intent.putExtra("type", type)
        scenario = ActivityScenario.launch(intent)
        val marker = if (type == "number") "0" else "English"
        assertTrue("keyboard didn't open", device.wait(Until.hasObject(By.text(marker)), 15_000))
        Thread.sleep(4000)
    }

    @After fun close() { scenario?.close() }

    private fun text(): String { var t = ""; scenario!!.onActivity { t = it.field.text.toString() }; return t }

    private fun tap(label: String) {
        (device.findObject(By.text(label)) ?: error("nothing labelled \"$label\" on screen")).click()
        device.waitForIdle(200)
    }

    private fun tapDesc(desc: String) {
        // The tool buttons hide behind suggestions / Paste; "‹" brings them back.
        if (!device.hasObject(By.desc(desc))) device.findObject(By.text("‹"))?.click()
        (device.wait(Until.findObject(By.desc(desc)), 3000) ?: error("no button \"$desc\"")).click()
        Thread.sleep(400)
    }

    private fun type(s: String) {
        for (c in s) tap(if (c == ' ') "English" else c.toString())
        Thread.sleep(400)
    }

    private fun shot(what: String) {
        val dir = File(inst.targetContext.getExternalFilesDir(null), "screenshots").apply { mkdirs() }
        device.takeScreenshot(File(dir, "x_${name}_${shot++}_$what.png"), 0.6f, 60)
    }

    @Test fun chineseTyping() {
        open("chinese")
        tap("En")
        type("nihao")
        shot("candidates")
        val cand = device.wait(Until.findObject(By.text("你好")), 3000)
        assertTrue("no 你好 candidate", cand != null)
        cand.click(); Thread.sleep(300)
        shot("picked")
        assertEquals("你好", text())
    }

    @Test fun emojiPanel() {
        open("emoji")
        tapDesc("Emoji")
        shot("panel")
        tap("😀")
        assertTrue("got \"${text()}\"", text().contains("😀"))
    }

    @Test fun emojiSearch() {
        open("emoji_search")
        tapDesc("Emoji")
        tapDesc("Search emoji")
        type("pizza")
        shot("results")
        val pizza = device.wait(Until.findObject(By.text("🍕")), 3000)
        assertTrue("no pizza emoji in search", pizza != null)
        pizza.click(); Thread.sleep(300)
        assertTrue("got \"${text()}\"", text().contains("🍕"))
    }

    @Test fun nextWordPrediction() {
        open("predict")
        type("how are ")
        shot("predictions")
        assertTrue("no \"you\" after \"how are\"", device.wait(Until.hasObject(By.text("you")), 2000))
    }

    @Test fun chineseAndEmojiHints() {
        open("hints")
        type("eat")
        shot("eat")
        assertTrue("no 吃 hint for eat", device.wait(Until.hasObject(By.textContains("吃")), 2000))
        repeat(3) { tap("⌫") }
        type("pizza")
        shot("pizza")
        val e = device.wait(Until.findObject(By.textContains("🍕")), 2000)
        assertTrue("no 🍕 hint for pizza", e != null)
        e.click(); Thread.sleep(400)
        shot("after_emoji")
        assertTrue("got \"${text()}\"", text().startsWith("pizza") && text().contains("🍕"))
    }

    @Test fun symbolsPage() {
        open("symbols")
        tap("!#1")
        shot("symbols")
        tap("?")
        assertEquals("?", text())
        tap("ABC")
        assertTrue("letters didn't come back", device.hasObject(By.text("q")))
    }

    @Test fun shiftKey() {
        open("shift")
        tap("⇧")
        type("ab")
        assertEquals("Ab", text())
    }

    @Test fun autoCapitals() {
        open("caps", type = "caps")
        type("hi. how")
        shot("caps")
        assertEquals("Hi. How", text())
    }

    @Test fun doubleSpacePeriod() {
        open("double_space")
        type("hi  ")
        assertEquals("hi. ", text())
    }

    @Test fun backspace() {
        open("backspace")
        type("hello")
        tap("⌫"); tap("⌫")
        assertEquals("hel", text())
    }

    @Test fun editPanelCut() {
        open("edit")
        type("good night")
        tapDesc("Edit")
        shot("panel")
        tap("Select all"); tap("Cut")
        Thread.sleep(300)
        assertEquals("", text())
    }

    @Test fun clipboardPanel() {
        open("clipboard")
        inst.runOnMainSync {
            inst.targetContext.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("t", "talk later"))
        }
        Thread.sleep(800)
        tapDesc("Clipboard")
        shot("panel")
        val item = device.wait(Until.findObject(By.textContains("talk later")), 3000)
        assertTrue("copied text not in clipboard panel", item != null)
    }

    @Test fun glideTyping() {
        open("glide")
        fun centre(k: String): Point = device.findObject(By.text(k)).visibleCenter
        val pts = listOf("t", "h", "e").map(::centre)
        // Path through the key centres with points in between, like a finger.
        val path = pts.zipWithNext { a, b -> (0 until 6).map { i -> Point(a.x + (b.x - a.x) * i / 6, a.y + (b.y - a.y) * i / 6) } }
            .flatten() + pts.last()
        device.swipe(path.toTypedArray(), 4)
        Thread.sleep(1500)
        shot("glided")
        assertEquals("the", text().trim().lowercase())
    }

    @Test fun oneHanded() {
        open("one_handed")
        tapDesc("Edit")
        tap("One-handed")
        Thread.sleep(500)
        shot("one_handed")
        type("ok")
        assertEquals("ok", text())
        tapDesc("Full width")
    }

    @Test fun numberField() {
        open("number", type = "number")
        shot("pad")
        tap("1"); tap("2"); tap("3")
        assertEquals("123", text())
    }

    @Test fun passwordField() {
        open("password", type = "password")
        shot("password")
        assertNull("emoji button shown in a password field", device.findObject(By.desc("Emoji")))
        type("abc")
        assertEquals("abc", text())
    }
}
