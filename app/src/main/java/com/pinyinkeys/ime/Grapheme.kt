package com.pinyinkeys.ime

/**
 * Pure-Kotlin helper that measures the UTF-16 length of the final Unicode grapheme cluster
 * before the cursor, so pressing Backspace removes a complete emoji (surrogate pairs,
 * variation selectors, skin-tone modifiers, keycaps, flags, tag sequences, and ZWJ emoji)
 * in a single tap instead of leaving an unpaired surrogate ("?" / "").
 */
object Grapheme {
    private const val ZWJ = 0x200D
    private const val VS15 = 0xFE0E
    private const val VS16 = 0xFE0F
    private const val KEYCAP = 0x20E3

    /**
     * Returns how many UTF-16 [Char]s belong to the last user-perceived character in [text],
     * or 0 if [text] is empty.
     */
    fun lastClusterLength(text: CharSequence): Int {
        val len = text.length
        if (len == 0) return 0
        // CRLF counts as one newline.
        if (len >= 2 && text[len - 1] == '\n' && text[len - 2] == '\r') return 2

        var idx = len

        // Regional indicator flags (e.g. 🇺🇸 = 2 indicators = 4 UTF-16 units).
        // Count the trailing run of indicators so adjacent flags delete one flag (2 indicators) at a time.
        val lastCp = Character.codePointBefore(text, idx)
        if (isRegionalIndicator(lastCp)) {
            var runStart = idx
            var count = 0
            while (runStart > 0) {
                val cp = Character.codePointBefore(text, runStart)
                if (!isRegionalIndicator(cp)) break
                runStart -= Character.charCount(cp)
                count++
            }
            // Odd trailing indicator deletes 1; even run deletes the final pair (2 indicators).
            val toDelete = if (count % 2 == 1) 1 else 2
            var cursor = idx
            repeat(toDelete) {
                val cp = Character.codePointBefore(text, cursor)
                cursor -= Character.charCount(cp)
            }
            return len - cursor
        }

        // General emoji / combining-mark / ZWJ sequence, walking backwards by code point.
        while (idx > 0) {
            idx = consumeUnitBackwards(text, idx)
            // If immediately preceded by a Zero-Width Joiner (ZWJ), keep consuming the joined base!
            if (idx > 0 && Character.codePointBefore(text, idx) == ZWJ) {
                idx -= Character.charCount(ZWJ)
                if (idx == 0) break
                continue
            }
            break
        }
        return (len - idx).coerceAtLeast(1)
    }

    /**
     * Consumes one base code point along with any trailing variation selectors, combining
     * marks, keycap enclosing marks, skin-tone modifiers, or emoji tag sequences.
     */
    private fun consumeUnitBackwards(text: CharSequence, end: Int): Int {
        var idx = end
        // 1. Absorb trailing extenders / modifiers (variation selectors, combining marks,
        //    skin-tone modifiers, keycap U+20E3, tag characters U+E0020..U+E007F).
        while (idx > 0) {
            val cp = Character.codePointBefore(text, idx)
            if (isExtender(cp)) {
                idx -= Character.charCount(cp)
            } else {
                break
            }
        }
        // 2. Absorb the base code point itself (surrogate pair = 2 chars, BMP = 1 char).
        if (idx > 0) {
            val base = Character.codePointBefore(text, idx)
            idx -= Character.charCount(base)
        }
        return idx
    }

    private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF

    private fun isExtender(cp: Int): Boolean {
        if (cp == VS15 || cp == VS16 || cp == KEYCAP) return true
        if (cp in 0x1F3FB..0x1F3FF) return true // Fitzpatrick skin-tone modifiers
        if (cp in 0xE0020..0xE007F) return true // Emoji tag sequences (e.g. subdivision flags)
        return when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(),
            Character.COMBINING_SPACING_MARK.toInt(),
            Character.ENCLOSING_MARK.toInt(),
            -> true
            else -> false
        }
    }
}
