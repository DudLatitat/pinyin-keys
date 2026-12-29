package com.pinyinkeys.ime.translate

import com.github.houbb.pinyin.constant.enums.PinyinStyleEnum
import com.github.houbb.pinyin.util.PinyinHelper

/**
 * Fast, offline Hanzi -> Pinyin converter powered by houbb/pinyin (phrase-level polyphone
 * disambiguation, ~1–2 ms per sentence after one-time warm-up).
 *
 * Lets the cloud LLM output Hanzi only (cutting output tokens by ~60% and halving decode
 * latency) while still producing crisp tone-marked Pinyin and numbered Practice syllables.
 */
object LocalPinyin {

    /**
     * Converts Chinese [text] into readable tone-marked Pinyin ("我想你了。" -> "wǒ xiǎng nǐ le."),
     * normalizing Chinese punctuation and keeping emoji/ASCII intact without ugly spacing.
     */
    fun toToneMarked(text: String): String {
        if (text.isBlank()) return ""
        // Walk contiguous Han runs through PinyinHelper so phrase-level polyphones
        // (银行 yín háng vs 步行 bù xíng, 重庆 chóng qìng vs 重要 zhòng yào) stay intact,
        // while emoji, surrogate pairs, numbers, and punctuation pass through untouched.
        val out = StringBuilder(text.length * 4)
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            if (isHan(cp)) {
                val start = i
                while (i < text.length) {
                    val next = Character.codePointAt(text, i)
                    if (!isHan(next)) break
                    i += Character.charCount(next)
                }
                val run = text.substring(start, i)
                val py = PinyinHelper.toPinyin(run, PinyinStyleEnum.DEFAULT, " ").trim()
                if (out.isNotEmpty() && !out.last().isWhitespace() && out.last() !in "([{\"“‘") {
                    out.append(' ')
                }
                out.append(py)
            } else {
                val chLen = Character.charCount(cp)
                val chunk = text.substring(i, i + chLen)
                when (chunk) {
                    "。" -> out.append('.')
                    "，", "、" -> out.append(", ")
                    "？" -> out.append('?')
                    "！" -> out.append('!')
                    "：" -> out.append(": ")
                    "；" -> out.append("; ")
                    "（" -> {
                        if (out.isNotEmpty() && !out.last().isWhitespace()) out.append(' ')
                        out.append('(')
                    }
                    "）" -> out.append(')')
                    "“", "”" -> out.append('"')
                    "‘", "’" -> out.append('\'')
                    else -> {
                        // Add a space before an emoji or ASCII word if immediately following pinyin.
                        val isPunct = chunk.length == 1 && chunk[0] in ".,!?;:)]}\"' "
                        if (!isPunct && out.isNotEmpty() && !out.last().isWhitespace() && out.last() !in "([{\"'" && isHanOrPinyinEnd(out.last())) {
                            // Keep digits/ASCII together if previous char was also ASCII/digit.
                            val prevAscii = out.last().code in 33..126 && out.last() !in ".,!?;:"
                            val curAscii = chunk.length == 1 && chunk[0].code in 33..126
                            if (!(prevAscii && curAscii)) out.append(' ')
                        }
                        out.append(chunk)
                    }
                }
                i += chLen
            }
        }
        return out.toString()
            .replace(Regex("\\s+([.,!?;:)])"), "$1")
            .replace(Regex(" {2,}"), " ")
            .trim()
    }

    /**
     * Returns one lowercase numbered-tone syllable per Chinese character in [text]
     * (e.g. "我想你了。" -> ["wo3", "xiang3", "ni3", "le5"]), using "v" for ü.
     */
    fun toNumberedSyllables(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val result = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            if (isHan(cp)) {
                val start = i
                while (i < text.length) {
                    val next = Character.codePointAt(text, i)
                    if (!isHan(next)) break
                    i += Character.charCount(next)
                }
                val run = text.substring(start, i)
                val raw = PinyinHelper.toPinyin(run, PinyinStyleEnum.NUM_LAST, " ").trim()
                for (tok in raw.split(Regex("\\s+"))) {
                    if (tok.isEmpty()) continue
                    val normalized = tok.lowercase().replace("ü", "v").replace("u:", "v")
                    val withTone = if (normalized.last().isDigit()) normalized else "${normalized}5"
                    result += withTone
                }
            } else {
                i += Character.charCount(cp)
            }
        }
        return result
    }

    /** Pre-loads houbb/pinyin's dictionary tables off the main thread. */
    fun warmUp() {
        runCatching { PinyinHelper.toPinyin("你好", PinyinStyleEnum.DEFAULT, " ") }
    }

    private fun isHan(cp: Int): Boolean =
        Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN

    private fun isHanOrPinyinEnd(c: Char): Boolean = c.isLetterOrDigit() || c in "āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ"
}
