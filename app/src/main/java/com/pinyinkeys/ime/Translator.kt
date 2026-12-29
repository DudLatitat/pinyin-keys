package com.pinyinkeys.ime

import android.content.Context
import com.pinyinkeys.ime.translate.Sentence
import com.pinyinkeys.ime.translate.Tone
import com.pinyinkeys.ime.translate.TranslationException
import com.pinyinkeys.ime.translate.TranslationService

/**
 * Turns the typed English into sentence cards as fast as possible:
 *  1. split it into sentences on the phone,
 *  2. answer each from the built-in phrasebook or the on-phone cache (instant, free,
 *     and works even when no API key is configured),
 *  3. send only the remaining sentences to the API, and cache what comes back.
 */
class Translator(
    private val context: Context,
    /** Lazily resolves the cloud service only when at least one sentence misses offline/cache. */
    private val serviceProvider: () -> TranslationService,
    /** Tone: only Casual uses the (casual) phrasebook; each tone is cached separately. */
    private val tone: Tone = Tone.Casual,
    /** Optional cache override (null = default encrypted SentenceCache; tests can inject a stub). */
    private val cacheLookup: ((String, Tone) -> Sentence?)? = null,
    private val cacheStore: ((String, Sentence, Tone) -> Unit)? = null,
    private val phrasebookLookup: ((String) -> Sentence?)? = null,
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
        lines.forEachIndexed { i, line ->
            val casual = tone == Tone.Casual
            val pb = if (casual) (phrasebookLookup?.invoke(line) ?: Phrasebook.get(context, line)) else null
            val known = pb ?: (cacheLookup?.invoke(line, tone) ?: cache?.getTranslation(line, tone))
            if (known != null) {
                out[i] = known
                onSentence(i, known)
            } else misses += i
        }
        if (misses.isNotEmpty()) {
            val svc = serviceProvider()
            onServiceAcquired(svc)
            val fresh = svc.translateLines(misses.map { lines[it] }, tone) { j, s -> onSentence(misses[j], s) }
            fresh.forEachIndexed { j, s ->
                out[misses[j]] = s
                val saved = s.copy(en = lines[misses[j]])
                if (cacheStore != null) cacheStore.invoke(lines[misses[j]], saved, tone)
                else cache?.putTranslation(lines[misses[j]], saved, tone)
            }
        }
        return out.map { it ?: throw TranslationException("Couldn't translate. Try again.") }
    }

    companion object {
        /** Splits after . ! ? (and line breaks), keeping the punctuation with its sentence. */
        fun splitSentences(text: String): List<String> =
            text.split(Regex("(?<=[.!?。！？])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }

        /** Lookup key: lowercase, single spaces, no trailing . ! ? */
        fun normalize(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim().trimEnd('.', '!', '?', ' ')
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
