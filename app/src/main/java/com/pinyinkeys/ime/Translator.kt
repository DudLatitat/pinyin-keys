package com.pinyinkeys.ime

import android.content.Context
import com.pinyinkeys.ime.translate.Sentence
import com.pinyinkeys.ime.translate.Tone
import com.pinyinkeys.ime.translate.TranslationException
import com.pinyinkeys.ime.translate.TranslationService

/**
 * Turns the typed English into sentence cards as fast as possible:
 *  1. split it into sentences on the phone,
 *  2. strip/preserve edge emoji and canonicalize casual texting contractions,
 *  3. answer each from the built-in phrasebook, single-word EnZh dictionary, or L1/L2 cache
 *     (instant, free, and works even when no API key is configured),
 *  4. send only the remaining unique sentences to the cloud API, and cache what comes back.
 */
class Translator(
    private val context: Context,
    /** Lazily resolves the cloud service only when at least one sentence misses offline/cache. */
    private val serviceProvider: () -> TranslationService,
    /** Tone: only Casual uses the (casual) phrasebook; each tone is cached separately. */
    private val tone: Tone = Tone.Casual,
    /** Optional cache override (null = default L1/L2 SentenceCache; tests can inject a stub). */
    private val cacheLookup: ((String, Tone) -> Sentence?)? = null,
    private val cacheStore: ((String, Sentence, Tone) -> Unit)? = null,
    private val phrasebookLookup: ((String) -> Sentence?)? = null,
    /** Optional single-word offline dictionary override (null = default EnZh). */
    private val wordLookup: ((String) -> Pair<String, String>?)? = null,
) {
    /** Convenience constructor when a service instance is already available. */
    constructor(context: Context, service: TranslationService, tone: Tone = Tone.Casual) :
        this(context, { service }, tone)

    /** [onSentence] gets (index, sentence) as each one becomes available, in any order. */
    fun translate(
        text: String,
        onServiceAcquired: (TranslationService) -> Unit = {},
        onSentence: (Int, Sentence) -> Unit = { _, _ -> },
    ): List<Sentence> {
        val lines = splitSentences(text)
        if (lines.isEmpty()) throw TranslationException("Type something first.")
        val cache = if (cacheLookup == null || cacheStore == null) SentenceCache(context) else null
        val out = arrayOfNulls<Sentence>(lines.size)
        val misses = ArrayList<Int>()
        val edgeParts = Array(lines.size) { i -> stripEdgeEmoji(lines[i]) }

        lines.forEachIndexed { i, line ->
            val (leadEmoji, core, trailEmoji) = edgeParts[i]
            // Pure-emoji / punctuation-only line: return as-is instantly without wasting a cloud call.
            if (core.isEmpty() || core.none { it.isLetterOrDigit() }) {
                val passThrough = Sentence(line, line, line)
                out[i] = passThrough
                onSentence(i, passThrough)
                return@forEachIndexed
            }
            val lookupText = core
            val casual = tone == Tone.Casual
            val pb = if (casual) {
                if (phrasebookLookup != null) phrasebookLookup.invoke(lookupText) else Phrasebook.get(context, lookupText)
            } else null
            val cached = pb ?: if (cacheLookup != null) cacheLookup.invoke(lookupText, tone) else cache?.getTranslation(lookupText, tone)
            val singleWord = cached ?: if (casual && isSingleEnglishWord(lookupText)) {
                val pair = if (wordLookup != null) wordLookup.invoke(lookupText)
                else runCatching { EnZh.get(context).lookup(lookupText) }.getOrNull()
                pair?.let { (h, p) -> Sentence(lookupText, h, p) }
            } else null

            if (singleWord != null) {
                val restored = reattachEmoji(singleWord.copy(en = line), leadEmoji, trailEmoji)
                out[i] = restored
                onSentence(i, restored)
            } else {
                misses += i
            }
        }

        if (misses.isNotEmpty()) {
            val svc = serviceProvider()
            onServiceAcquired(svc)
            val missTexts = misses.map { idx ->
                val (_, core, _) = edgeParts[idx]
                core.ifBlank { lines[idx] }
            }
            val fresh = svc.translateLines(missTexts, tone) { j, s ->
                val origIdx = misses[j]
                val (lead, core, trail) = edgeParts[origIdx]
                val sanitized = sanitizeEmoji(s, core.ifBlank { lines[origIdx] })
                onSentence(origIdx, reattachEmoji(sanitized.copy(en = lines[origIdx]), lead, trail))
            }
            fresh.forEachIndexed { j, s ->
                val origIdx = misses[j]
                val (lead, core, trail) = edgeParts[origIdx]
                val coreText = core.ifBlank { lines[origIdx] }
                val sanitized = sanitizeEmoji(s, coreText)
                val finalSentence = reattachEmoji(sanitized.copy(en = lines[origIdx]), lead, trail)
                out[origIdx] = finalSentence
                // Cache the core text without edge emoji so future messages with different emoji hit!
                val toCache = sanitized.copy(en = coreText)
                if (cacheStore != null) cacheStore.invoke(coreText, toCache, tone)
                else cache?.putTranslation(coreText, toCache, tone)
            }
        }
        return out.map { it ?: throw TranslationException("Couldn't translate. Try again.") }
    }

    companion object {
        private val WORD_TOKEN = Regex("[a-z0-9']+")
        private val SINGLE_WORD = Regex("^[A-Za-z]{2,24}$")

        /** Common texting shorthand / missing-apostrophe expansions so cache & phrasebook hit rate stays high. */
        private val CHAT_CANON = mapOf(
            "im" to "i'm",
            "ive" to "i've",
            "id" to "i'd",
            "dont" to "don't",
            "doesnt" to "doesn't",
            "didnt" to "didn't",
            "cant" to "can't",
            "wont" to "won't",
            "isnt" to "isn't",
            "arent" to "aren't",
            "wasnt" to "wasn't",
            "werent" to "weren't",
            "havent" to "haven't",
            "hasnt" to "hasn't",
            "wouldnt" to "wouldn't",
            "couldnt" to "couldn't",
            "shouldnt" to "shouldn't",
            "youre" to "you're",
            "youve" to "you've",
            "youll" to "you'll",
            "thats" to "that's",
            "whats" to "what's",
            "wheres" to "where's",
            "whos" to "who's",
            "hows" to "how's",
            "heres" to "here's",
            "theres" to "there's",
            "lets" to "let's",
            "u" to "you",
            "ur" to "your",
            "r" to "are",
            "thx" to "thanks",
            "ty" to "thank you",
            "pls" to "please",
            "plz" to "please",
            "idk" to "i don't know",
            "omw" to "on my way",
            "brb" to "be right back",
            "np" to "no problem",
            "nvm" to "never mind",
            "tyt" to "take your time",
            "lmk" to "let me know",
            "rn" to "right now",
            "tmrw" to "tomorrow",
            "tbh" to "to be honest",
        )

        /**
         * Splits after . ! ? (and line breaks), keeping punctuation with its sentence and
         * keeping trailing emoji attached to the sentence they belong to ("I miss you! 🥰" stays 1 line).
         */
        fun splitSentences(text: String): List<String> {
            val raw = text.split(Regex("(?<=[.!?。！？])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
            if (raw.size <= 1) return raw
            val merged = ArrayList<String>(raw.size)
            for (part in raw) {
                if (merged.isNotEmpty() && stripEdgeEmoji(part).second.isEmpty()) {
                    merged[merged.lastIndex] = merged.last() + " " + part
                } else {
                    merged += part
                }
            }
            return merged
        }

        /**
         * Canonical lookup key: lowercase, straight apostrophes, expanded texting shorthand
         * ("im hungry!!!" -> "i'm hungry"), collapsed spaces, and stripped trailing punctuation.
         */
        fun normalize(s: String): String {
            val base = s.lowercase()
                .replace('’', '\'')
                .replace('‘', '\'')
                .replace(Regex("\\s+"), " ")
                .trim()
                .trimEnd('.', '!', '?', '。', '！', '？', ' ')
            if (base.isEmpty()) return ""
            return WORD_TOKEN.replace(base) { m -> CHAT_CANON[m.value] ?: m.value }
        }

        /**
         * Separates leading and trailing emoji/symbols from [text] so `"I miss you! 🥰"` hits
         * `"I miss you"` in the offline phrasebook/cache and re-attaches `"🥰"` afterward.
         */
        fun stripEdgeEmoji(text: String): Triple<String, String, String> {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return Triple("", "", "")
            var start = 0
            while (start < trimmed.length) {
                val cp = Character.codePointAt(trimmed, start)
                if (isEdgeEmojiOrSpace(cp)) start += Character.charCount(cp) else break
            }
            var end = trimmed.length
            while (end > start) {
                val cp = Character.codePointBefore(trimmed, end)
                if (isEdgeEmojiOrSpace(cp)) end -= Character.charCount(cp) else break
            }
            val lead = trimmed.substring(0, start).trim()
            val core = trimmed.substring(start, end).trim()
            val trail = trimmed.substring(end).trim()
            return Triple(lead, core, trail)
        }

        private fun reattachEmoji(s: Sentence, lead: String, trail: String): Sentence {
            if (lead.isEmpty() && trail.isEmpty()) return s
            val h = buildString {
                if (lead.isNotEmpty()) { append(lead); append(' ') }
                append(s.hanzi)
                if (trail.isNotEmpty()) { append(' '); append(trail) }
            }
            val p = buildString {
                if (lead.isNotEmpty()) { append(lead); append(' ') }
                append(s.pinyin)
                if (trail.isNotEmpty()) { append(' '); append(trail) }
            }
            return s.copy(hanzi = h, pinyin = p)
        }

        private fun isSingleEnglishWord(s: String): Boolean {
            val core = s.trim().trimEnd('.', '!', '?')
            return SINGLE_WORD.matches(core)
        }

        /**
         * Strips any emoji from [translated] that did not appear in [source], preventing LLMs
         * from inventing smiley faces or hearts on plain text messages.
         */
        fun stripUnrequestedEmoji(translated: String, source: String): String {
            if (translated.isEmpty()) return translated
            val allowed = HashSet<Int>()
            var si = 0
            while (si < source.length) {
                val cp = Character.codePointAt(source, si)
                if (isEmojiBase(cp)) allowed += cp
                si += Character.charCount(cp)
            }
            val out = StringBuilder(translated.length)
            var i = 0
            var skippingEmojiCluster = false
            while (i < translated.length) {
                val cp = Character.codePointAt(translated, i)
                val len = Character.charCount(cp)
                when {
                    isEmojiBase(cp) -> {
                        if (cp in allowed) {
                            skippingEmojiCluster = false
                            out.append(translated, i, i + len)
                        } else {
                            skippingEmojiCluster = true
                        }
                    }
                    isEmojiModifier(cp) -> {
                        if (!skippingEmojiCluster && allowed.isNotEmpty()) {
                            out.append(translated, i, i + len)
                        }
                        // If ZWJ followed a skipped emoji, keep skipping the joined emoji next.
                    }
                    else -> {
                        skippingEmojiCluster = false
                        out.append(translated, i, i + len)
                    }
                }
                i += len
            }
            return out.toString()
                .replace(Regex(" {2,}"), " ")
                .replace(Regex("\\s+([.,!?;:。！？，、；：])"), "$1")
                .trim()
        }

        private fun sanitizeEmoji(s: Sentence, source: String): Sentence {
            val cleanHanzi = stripUnrequestedEmoji(s.hanzi, source)
            val cleanPinyin = stripUnrequestedEmoji(s.pinyin, source)
            return if (cleanHanzi == s.hanzi && cleanPinyin == s.pinyin) s
            else s.copy(hanzi = cleanHanzi, pinyin = cleanPinyin)
        }

        private fun isEmojiBase(cp: Int): Boolean =
            cp in 0x1F000..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp in 0x231A..0x231B ||
                cp in 0x23E9..0x23F3 ||
                cp in 0x23F8..0x23FA ||
                cp == 0x2B50 ||
                cp == 0x2B55

        private fun isEmojiModifier(cp: Int): Boolean =
            cp == 0x200D || cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3 || cp in 0x1F3FB..0x1F3FF

        private fun isEdgeEmojiOrSpace(cp: Int): Boolean {
            if (Character.isWhitespace(cp)) return true
            return isEmojiBase(cp) || isEmojiModifier(cp)
        }
    }
}

/** Built-in common chat sentences (assets/phrasebook.tsv), loaded once. */
object Phrasebook {
    @Volatile private var map: Map<String, Sentence>? = null

    fun get(context: Context, english: String): Sentence? =
        load(context)[Translator.normalize(english)]?.copy(en = english)

    private fun load(context: Context): Map<String, Sentence> = map ?: synchronized(this) {
        map ?: HashMap<String, Sentence>().also { m ->
            context.assets.open("phrasebook.tsv").bufferedReader().useLines { lines ->
                lines.filter { !it.startsWith("#") }.forEach { line ->
                    val p = line.split('\t')
                    if (p.size == 3) m.putIfAbsent(Translator.normalize(p[0]), Sentence(p[0], p[1], p[2]))
                }
            }
            map = m
        }
    }
}
