package com.pinyinkeys.ime.translate

/**
 * Provider-agnostic interface for turning English into [TranslationResult] and explaining
 * Chinese sentences. [OpenAiCompatibleTranslationService] (optionally wrapped in
 * [FallbackTranslationService]) handles DeepSeek, OpenAI, Gemini, Qwen, or custom relays.
 */
interface TranslationService {
    /** Aborts any in-flight network socket immediately when a request is cancelled. */
    fun cancelActive() {}
    /**
     * Translates each of [lines] (one English sentence each). Blocking network call: run
     * it off the main thread. Throws [TranslationException]. [onLine] is called (on the
     * calling thread) with each line's index as soon as that line's translation arrives.
     */
    fun translateLines(
        lines: List<String>,
        tone: Tone = Tone.Casual,
        onLine: (Int, Sentence) -> Unit = { _, _ -> },
    ): List<Sentence>

    /**
     * For a received Chinese [message]: each sentence with pinyin and English, plus a short
     * casual reply. Blocking. Throws [TranslationException].
     */
    fun explainChinese(message: String): Explained

    /**
     * Opens the connection to the API ahead of time, so the first Translate is faster.
     * Sends no message text. Optional; failures are ignored.
     */
    fun warmUp() {}

    /** Structure chips and per-character syllables for one sentence. Blocking. */
    fun details(sentence: Sentence): SentenceDetails

    /**
     * Streaming variant of [details]: invokes [onPartial] as word chips arrive so the Breakdown
     * card populates live. Defaults to the blocking [details] call for offline/test services.
     */
    fun detailsStreaming(sentence: Sentence, onPartial: (SentenceDetails) -> Unit): SentenceDetails =
        details(sentence)

    /** 1–2 plain-English sentences on why [sentence] is structured that way. Blocking. */
    fun explain(sentence: Sentence, details: SentenceDetails): String

    /**
     * Streaming variant of [explain]: invokes [onPartial] as text arrives so the "Why?" answer
     * renders live instead of waiting for the full response.
     */
    fun explainStreaming(
        sentence: Sentence,
        details: SentenceDetails,
        onPartial: (String) -> Unit,
    ): String = explain(sentence, details)
}
