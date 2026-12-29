package com.pinyinkeys.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphemeTest {

    @Test fun singleAsciiAndHanzi() {
        assertEquals(0, Grapheme.lastClusterLength(""))
        assertEquals(1, Grapheme.lastClusterLength("a"))
        assertEquals(1, Grapheme.lastClusterLength("hello"))
        assertEquals(1, Grapheme.lastClusterLength("你好"))
        assertEquals(2, Grapheme.lastClusterLength("hi\r\n"))
    }

    @Test fun surrogatePairAndVariationSelectorEmoji() {
        assertEquals("😭".length, Grapheme.lastClusterLength("hi 😭"))
        assertEquals("😃".length, Grapheme.lastClusterLength("😃"))
        // Alien with VS16 (3 UTF-16 code units: high + low + \uFE0F).
        val alien = "\uD83D\uDC7D\uFE0F"
        assertEquals(3, alien.length)
        assertEquals(3, Grapheme.lastClusterLength("test $alien"))
        // Red heart with VS16 (2 UTF-16 code units).
        assertEquals("❤️".length, Grapheme.lastClusterLength("❤️"))
    }

    @Test fun skinToneKeycapFlagsAndZwj() {
        val thumbsDark = "👍🏽"
        assertEquals(thumbsDark.length, Grapheme.lastClusterLength("ok $thumbsDark"))

        val keycap = "1️⃣"
        assertEquals(keycap.length, Grapheme.lastClusterLength("num $keycap"))

        // Back-to-back flags: deleting once removes ONLY the final flag (4 UTF-16 units).
        val flags = "🇨🇳🇺🇸"
        assertEquals("🇺🇸".length, Grapheme.lastClusterLength(flags))
        val remaining = flags.dropLast(Grapheme.lastClusterLength(flags))
        assertEquals("🇨🇳", remaining)
        assertEquals("🇨🇳".length, Grapheme.lastClusterLength(remaining))

        // ZWJ sequences: family, heart on fire, exhaling face, rainbow flag, polar bear.
        for (zwj in listOf("👨‍👩‍👧‍👦", "❤️‍🔥", "😮‍💨", "🏳️‍🌈", "🐻‍❄️")) {
            assertEquals("Failed for $zwj", zwj.length, Grapheme.lastClusterLength("x$zwj"))
        }
    }

    @Test fun combiningMarks() {
        val eAcute = "e\u0301"
        assertEquals(2, Grapheme.lastClusterLength("caf$eAcute"))
    }

    @Test fun repeatedBackspaceNeverLeavesBrokenSurrogate() {
        val emojis = listOf("😭", "😃", "\uD83D\uDC7D\uFE0F", "😡", "😂", "👨‍👩‍👧‍👦", "🇨🇳", "🇺🇸", "👍🏽")
        var text = emojis.joinToString("")
        for (expectedRemoved in emojis.reversed()) {
            val del = Grapheme.lastClusterLength(text)
            assertEquals(expectedRemoved, text.takeLast(del))
            text = text.dropLast(del)
            // Verify no lone/unpaired surrogates remain anywhere in the text.
            for (i in text.indices) {
                val c = text[i]
                if (Character.isHighSurrogate(c)) {
                    assertTrue("Unpaired high surrogate left", i + 1 < text.length && Character.isLowSurrogate(text[i + 1]))
                } else if (Character.isLowSurrogate(c)) {
                    assertTrue("Unpaired low surrogate left", i > 0 && Character.isHighSurrogate(text[i - 1]))
                }
            }
        }
        assertEquals("", text)
    }

    @Test fun emoticonsCatalogIsPopulatedAndUniquePerCategory() {
        assertTrue(Emoji.emoticons.size >= 5)
        for (cat in Emoji.emoticons) {
            assertTrue("Empty category ${cat.name}", cat.items.isNotEmpty())
            assertEquals("Duplicate emoticon in ${cat.name}", cat.items.size, cat.items.distinct().size)
            for (item in cat.items) {
                assertFalse("Blank emoticon in ${cat.name}", item.isBlank())
            }
        }
    }
}
