package com.pinyinkeys.ime.translate

/** Prompt text and output schema, shared by every provider so they all get the same instructions. */
object Prompts {
    val TRANSLATE_SYSTEM = """
        You translate casual English text messages into natural spoken Mandarin (Simplified Chinese)
        for a beginner learner who is texting close friends and family.

        Rules:
        - Use casual, everyday phrasing a native speaker would actually text. Avoid textbook or formal wording.
        - Keep the meaning and tone (warmth, jokes, teasing). Keep any emoji from the input as-is; NEVER add new emojis or emoticons.
        - The input is numbered lines, one sentence each. Return exactly one entry per line,
          in the same order (don't merge or split lines).
        - "hanzi": the Chinese sentence, with Chinese punctuation.
        - "pinyin": the whole sentence in pinyin with tone marks, words separated by spaces.
        - Output only the JSON object.
    """.trimIndent()

    /**
     * Ultra-fast Hanzi-only prompt for single-sentence streaming: skips pinyin & JSON schema
     * (~60% fewer output tokens, ~2x faster); Pinyin is computed locally in <2ms via LocalPinyin.
     */
    val TRANSLATE_HANZI_SINGLE_SYSTEM = """
        Translate the casual English text message into natural spoken Mandarin (Simplified Chinese)
        a native speaker would text close friends or family.
        Rules:
        - Keep warmth and humor; avoid textbook phrasing.
        - Keep any emoji from the input as-is; NEVER add new emojis or emoticons.
        - Output ONLY the Chinese sentence with Chinese punctuation—no pinyin, no quotes, no notes.
    """.trimIndent()

    /** Ultra-fast Hanzi-only prompt for multi-sentence numbered streaming. */
    val TRANSLATE_HANZI_MULTI_SYSTEM = """
        Translate each numbered English message line into natural spoken Mandarin (Simplified Chinese)
        a native speaker would text close friends or family.
        Rules:
        - Keep warmth and humor; avoid textbook phrasing.
        - Keep any emoji from the input as-is; NEVER add new emojis or emoticons.
        - Return exactly one numbered line per input line in the same order ("1. ...", "2. ...").
        - Output ONLY the numbered Chinese lines with Chinese punctuation—no pinyin, no English, no notes.
    """.trimIndent()

    /** Added to the translate instructions for the extra-casual / slang tone. */
    val SLANG_NOTE = """
        Tone override: the reader is texting a very close friend or partner. Use relaxed
        texting style and common internet slang where it fits naturally (哈哈, 嗯嗯, 咋了, 啥,
        咋整, 绝了, 笑死, 好滴, 酱紫, 木有, playful particles like 啦/嘛/呀/哒). Keep it natural
        and kind; don't force slang into every sentence, and never add emojis.
    """.trimIndent()

    /** Added to the translate instructions when the polite tone is chosen. */
    val POLITE_NOTE = """
        Tone override: the reader is writing to an elder, a stranger or someone they should be
        respectful to. Use polite, warm Mandarin (您 where natural, 请, 谢谢您), not slang.
    """.trimIndent()

    val EXPLAIN_SYSTEM = """
        A beginner Mandarin learner received this Chinese text message and wants to understand it.
        - "sentences": split the message into sentences, in order. For each: "hanzi" (the
          original Chinese exactly as written), "pinyin" (with tone marks, words separated by
          spaces) and "en" (a natural English translation, keeping the tone).
        - "reply": a short, natural, casual reply the learner could send, as "hanzi", "pinyin"
          and "en". Keep it simple (beginner level).
        - Output only the JSON object.
    """.trimIndent()

    const val EXPLAIN_SCHEMA = """
    {
      "type": "object",
      "additionalProperties": false,
      "required": ["sentences", "reply"],
      "properties": {
        "sentences": {
          "type": "array",
          "items": {
            "type": "object",
            "additionalProperties": false,
            "required": ["en", "hanzi", "pinyin"],
            "properties": {"en": {"type": "string"}, "hanzi": {"type": "string"}, "pinyin": {"type": "string"}}
          }
        },
        "reply": {
          "type": "object",
          "additionalProperties": false,
          "required": ["en", "hanzi", "pinyin"],
          "properties": {"en": {"type": "string"}, "hanzi": {"type": "string"}, "pinyin": {"type": "string"}}
        }
      }
    }
    """

    /**
     * Ultra-fast streaming Breakdown + embedded Why prompt: outputs compact `hanzi|meaning|role`
     * lines followed by a single `WHY: ...` line. Skips JSON, syllables, and pinyin (~70% fewer
     * output tokens); pinyin and Practice syllables are computed locally in <1ms via LocalPinyin,
     * and the "Why?" explanation is ready in 0ms when tapped.
     */
    val DETAILS_FAST_SYSTEM = """
        Break down this Mandarin (Simplified Chinese) sentence for an English-speaking beginner.
        Output one line per meaningful word or particle in order, covering every Chinese character (skip punctuation and emoji):
        hanzi|short English meaning (1-3 words)|Grammar role
        Use concise roles like Subject, Verb, Object, Time, Place, Adverb, Adjective, Measure word, Particle, Pronoun, Greeting, Phrase.
        Then output one final line starting with "WHY: " giving 1-2 short plain-English sentences on why the Chinese is built that way (word order vs English, dropped/added words, what particles do).
        No pinyin, no JSON, no numbering, no markdown, no extra text.
    """.trimIndent()

    /** Fast plain-text streaming prompt for standalone "Why?" requests (no JSON overhead). */
    val WHY_FAST_SYSTEM = """
        Explain this Mandarin sentence's structure to an English-speaking beginner in 1-2 short plain-English sentences:
        word order compared to English, words English has that Chinese drops (or the reverse), and what any particles do.
        Be concrete and friendly; plain text only—no JSON, no markdown, no quotes.
    """.trimIndent()

    val DETAILS_SYSTEM = """
        You break down one Mandarin (Simplified Chinese) sentence for a beginner learner.
        You get the English, the Chinese and its pinyin.
        - "syllables": one entry per Chinese character (skip punctuation and emoji), lowercase pinyin
          with a tone number 1-5 (5 = neutral tone), e.g. "wo3", "le5". Use "v" for ü, e.g. "nv3".
        - "chunks": the sentence split into meaningful words/particles, in order, covering every character
          (skip punctuation and emoji). Each has its hanzi, its pinyin with tone marks, and a short English
          grammar role such as Subject, Verb, Object, Time, Place, Adverb, Measure word, Question particle,
          New state, Possessive, Greeting, and "meaning": a short English meaning of that word as used
          here (1-3 words, e.g. "this", "to be", "test"; for particles, what they do, e.g. "question").
        - Output only the JSON object.
    """.trimIndent()

    const val DETAILS_SCHEMA = """
    {
      "type": "object",
      "additionalProperties": false,
      "required": ["syllables", "chunks"],
      "properties": {
        "syllables": {"type": "array", "items": {"type": "string"}},
        "chunks": {
          "type": "array",
          "items": {
            "type": "object",
            "additionalProperties": false,
            "required": ["hanzi", "pinyin", "role", "meaning"],
            "properties": {
              "hanzi": {"type": "string"},
              "pinyin": {"type": "string"},
              "role": {"type": "string"},
              "meaning": {"type": "string"}
            }
          }
        }
      }
    }
    """

    /** "1. First sentence\n2. Second sentence" */
    fun numberedLines(lines: List<String>): String =
        lines.mapIndexed { i, l -> "${i + 1}. $l" }.joinToString("\n")

    fun sentenceInput(s: Sentence): String = "English: ${s.en}\nChinese: ${s.hanzi}\nPinyin: ${s.pinyin}"

    /** JSON Schema for structured outputs. additionalProperties=false + required are needed for strict mode. */
    const val TRANSLATE_SCHEMA = """
    {
      "type": "object",
      "additionalProperties": false,
      "required": ["sentences"],
      "properties": {
        "sentences": {
          "type": "array",
          "items": {
            "type": "object",
            "additionalProperties": false,
            "required": ["hanzi", "pinyin"],
            "properties": {
              "hanzi": {"type": "string"},
              "pinyin": {"type": "string"}
            }
          }
        }
      }
    }
    """

    val WHY_SYSTEM = """
        You explain Mandarin sentence structure to a beginner learner whose first language is English.
        You get an English sentence, its casual Chinese translation, and the Chinese split into chunks
        with grammar roles.

        Reply with 1-2 short sentences, in plain English only, on why the Chinese is built that way:
        word order compared to English, words that English has but Chinese drops (or the reverse),
        and what any particles do. Be concrete and friendly; no jargon beyond simple grammar words.
        Example: "No 'did' and no word flip: add 吗 to the end of a statement to make a yes/no question."
        Output only the JSON object.
    """.trimIndent()

    const val WHY_SCHEMA = """
    {
      "type": "object",
      "additionalProperties": false,
      "required": ["why"],
      "properties": {"why": {"type": "string"}}
    }
    """

    /** The user message for an explanation request. */
    fun whyInput(s: Sentence, d: SentenceDetails): String =
        sentenceInput(s) + "\nChunks: " + d.chunks.joinToString(" | ") { "${it.hanzi} (${it.pinyin}) = ${it.role}" }
}
