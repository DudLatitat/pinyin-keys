package com.pinyinkeys.ime

import android.text.InputType
import com.pinyinkeys.ime.translate.Explained
import com.pinyinkeys.ime.translate.FallbackTranslationService
import com.pinyinkeys.ime.translate.JsonItemScanner
import com.pinyinkeys.ime.translate.LocalPinyin
import com.pinyinkeys.ime.translate.OpenAiCompatibleTranslationService
import com.pinyinkeys.ime.translate.Prompts
import com.pinyinkeys.ime.translate.ProviderPreset
import com.pinyinkeys.ime.translate.Sentence
import com.pinyinkeys.ime.translate.SentenceDetails
import com.pinyinkeys.ime.translate.Tone
import com.pinyinkeys.ime.translate.TranslationException
import com.pinyinkeys.ime.translate.TranslationService
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

/** Unit tests for the non-Claude OpenAI-compatible layer, streaming scanner, fallback, and safety helpers. */
class TranslationAndSafetyTest {

    @Test
    fun providerPresetsHaveNoAnthropicDefaultsAndValidHttpsUrls() {
        for (p in ProviderPreset.entries) {
            assertTrue("${p.id} must use https", Settings.isValidHttpsUrl(p.defaultBaseUrl))
            assertFalse("${p.id} must not reference anthropic", p.defaultBaseUrl.contains("anthropic", ignoreCase = true))
            assertFalse("${p.id} must not default to claude", p.defaultModel.startsWith("claude", ignoreCase = true))
        }
        assertEquals(ProviderPreset.DEEPSEEK_US, ProviderPreset.DEFAULT)
    }

    @Test
    fun httpsUrlValidationRejectsCleartextAndMalformed() {
        assertTrue(Settings.isValidHttpsUrl("https://api.openai.com/v1"))
        assertTrue(Settings.isValidHttpsUrl("https://openrouter.ai/api/v1"))
        assertFalse(Settings.isValidHttpsUrl("http://api.openai.com/v1"))
        assertFalse(Settings.isValidHttpsUrl("ftp://example.com"))
        assertFalse(Settings.isValidHttpsUrl("not a url"))
        assertFalse(Settings.isValidHttpsUrl(""))
    }

    @Test
    fun jsonItemScannerHandlesChunkedChineseEmojiAndEscapedQuotes() {
        val scanner = JsonItemScanner()
        val full = """{"sentences":[{"hanzi":"我想\"你\"了 😊","pinyin":"wǒ xiǎng nǐ le"},{"hanzi":"吃了吗？","pinyin":"chī le ma?"}]}"""
        val out = mutableListOf<String>()
        // Feed 3 chars at a time to simulate arbitrary SSE chunk boundaries.
        for (i in full.indices step 3) {
            out += scanner.append(full.substring(i, minOf(i + 3, full.length)))
        }
        assertEquals(2, out.size)
        assertTrue(out[0].contains("😊"))
        assertTrue(out[1].contains("吃了吗？"))
    }

    @Test
    fun openAiRequestBodyBuildsStrictSchemaAndReasoningNone() {
        val svc = OpenAiCompatibleTranslationService(
            apiKey = "test-key",
            baseUrl = ProviderPreset.DEEPSEEK_US.defaultBaseUrl,
            model = ProviderPreset.DEEPSEEK_US.defaultModel,
            supportsStrictJsonSchema = true,
            sendReasoningEffortNone = true,
        )
        val raw = svc.buildRequestBody(
            schemaName = "translate_lines",
            system = Prompts.TRANSLATE_SYSTEM,
            user = Prompts.numberedLines(listOf("I miss you.")),
            schema = Prompts.TRANSLATE_SCHEMA,
            maxTokens = 8000,
            stream = true,
        )
        val obj = Json.parseToJsonElement(raw).jsonObject
        assertEquals("deepseek/deepseek-chat", obj["model"]?.jsonPrimitive?.content)
        assertEquals("none", obj["reasoning_effort"]?.jsonPrimitive?.content)
        assertEquals("true", obj["stream"]?.jsonPrimitive?.content)
        assertEquals("0.2", obj["temperature"]?.jsonPrimitive?.content)
        assertEquals("latency", obj["provider"]?.jsonObject?.get("sort")?.jsonPrimitive?.content)
        assertEquals("json_schema", obj["response_format"]?.jsonObject?.get("type")?.jsonPrimitive?.content)
        assertEquals(2, obj["messages"]?.jsonArray?.size)
    }

    @Test
    fun hanziOnlyFastRequestOmitsSchemaAndNonOpenRouterOmitsProvider() {
        val orSvc = OpenAiCompatibleTranslationService(
            apiKey = "test-key",
            baseUrl = ProviderPreset.DEEPSEEK_US.defaultBaseUrl,
            model = ProviderPreset.DEEPSEEK_US.defaultModel,
        )
        val raw = orSvc.buildRequestBody(
            schemaName = "translate_lines",
            system = Prompts.TRANSLATE_HANZI_SINGLE_SYSTEM,
            user = "I miss you.",
            schema = null,
            maxTokens = 256,
            stream = true,
        )
        val obj = Json.parseToJsonElement(raw).jsonObject
        assertNull(obj["response_format"])
        assertEquals("latency", obj["provider"]?.jsonObject?.get("sort")?.jsonPrimitive?.content)

        val oaSvc = OpenAiCompatibleTranslationService(
            apiKey = "test-key",
            baseUrl = ProviderPreset.OPENAI.defaultBaseUrl,
            model = ProviderPreset.OPENAI.defaultModel,
        )
        val oaObj = Json.parseToJsonElement(
            oaSvc.buildRequestBody("translate_lines", Prompts.TRANSLATE_HANZI_SINGLE_SYSTEM, "Hi", null, 256, true),
        ).jsonObject
        assertNull(oaObj["provider"])
    }

    @Test
    fun parseHanziLinesStripsNumberingAndFences() {
        val multi = "```\n1. 我想你了。\n2) 你吃饭了吗？\n```"
        assertEquals(listOf("我想你了。", "你吃饭了吗？"), OpenAiCompatibleTranslationService.parseHanziLines(multi, 2))
        assertEquals(listOf("早安！"), OpenAiCompatibleTranslationService.parseHanziLines("\"早安！\"", 1))
    }

    @Test
    fun localPinyinHandlesToneMarksPolyphonesEmojiAndNumberedSyllables() {
        val py = LocalPinyin.toToneMarked("我想你了。🥰")
        assertTrue("Expected wǒ in '$py'", py.contains("wǒ"))
        assertTrue("Expected emoji preserved in '$py'", py.endsWith("🥰"))
        assertTrue("Expected period normalized in '$py'", py.contains("."))

        // Polyphone disambiguation: 银行 (yín háng) vs 步行 (bù xíng).
        val bank = LocalPinyin.toToneMarked("银行")
        val walk = LocalPinyin.toToneMarked("步行")
        assertTrue("Expected háng in '$bank'", bank.contains("háng"))
        assertTrue("Expected xíng in '$walk'", walk.contains("xíng"))

        // Numbered syllables for Practice mode.
        val syls = LocalPinyin.toNumberedSyllables("我想你了。")
        assertEquals(4, syls.size)
        assertEquals("wo3", syls[0])
        assertEquals("ni3", syls[2])
    }

    @Test
    fun translatorSmartNormalizationEmojiSidecarAndSingleWordOfflineHit() {
        assertEquals("i'm hungry", Translator.normalize("im hungry!!!"))
        assertEquals("are you free tomorrow", Translator.normalize("r u free tmrw?"))
        assertEquals("on my way", Translator.normalize("omw"))

        val expected = Sentence("I miss you.", "我想你了。", "wǒ xiǎng nǐ le.")
        var cloudCalled = false
        val dummyContext = android.content.ContextWrapper(null)
        val translator = Translator(
            context = dummyContext,
            serviceProvider = {
                cloudCalled = true
                throw TranslationException("Should not call cloud")
            },
            tone = Tone.Casual,
            cacheLookup = { _, _ -> null },
            cacheStore = { _, _, _ -> },
            phrasebookLookup = { line -> if (Translator.normalize(line) == "i miss you") expected else null },
            wordLookup = { w -> if (w.equals("coffee", ignoreCase = true)) "咖啡" to "kā fēi" else null },
        )

        val emojiResult = translator.translate("I miss you! 🥰")
        assertFalse(cloudCalled)
        assertEquals(1, emojiResult.size)
        assertTrue(emojiResult[0].hanzi.contains("我想你了"))
        assertTrue(emojiResult[0].hanzi.endsWith("🥰"))
        assertTrue(emojiResult[0].pinyin.endsWith("🥰"))

        val wordResult = translator.translate("coffee")
        assertFalse(cloudCalled)
        assertEquals("咖啡", wordResult[0].hanzi)
        assertEquals("kā fēi", wordResult[0].pinyin)
    }

    @Test
    fun openAiRequestBodyFallsBackToJsonObjectWhenStrictUnsupported() {
        val svc = OpenAiCompatibleTranslationService(
            apiKey = "test-key",
            baseUrl = ProviderPreset.QWEN.defaultBaseUrl,
            model = ProviderPreset.QWEN.defaultModel,
            supportsStrictJsonSchema = false,
            sendReasoningEffortNone = false,
        )
        val raw = svc.buildRequestBody(
            schemaName = "explain_why",
            system = Prompts.WHY_SYSTEM,
            user = "test",
            schema = Prompts.WHY_SCHEMA,
            maxTokens = 2000,
            stream = false,
        )
        val obj = Json.parseToJsonElement(raw).jsonObject
        assertNull(obj["reasoning_effort"])
        assertNull(obj["stream"])
        assertEquals("json_object", obj["response_format"]?.jsonObject?.get("type")?.jsonPrimitive?.content)
    }

    @Test
    fun openAiSseParserStreamsChunksAndStopsOnDone() {
        val svc = OpenAiCompatibleTranslationService(apiKey = "test-key")
        val sse = """
            data: {"choices":[{"delta":{"content":"{\"sentences\":[{\"hanzi\":\"你好\",\"pinyin\":"}}]}
            
            data: {"choices":[{"delta":{"content":"\"nǐ hǎo\"}]}"}}]}
            data: {"choices":[{"delta":{},"finish_reason":"stop"}]}
            data: [DONE]
        """.trimIndent()
        val deltas = mutableListOf<String>()
        val full = svc.parseSseStream(BufferedReader(StringReader(sse))) { deltas += it }
        assertEquals(2, deltas.size)
        assertEquals("""{"sentences":[{"hanzi":"你好","pinyin":"nǐ hǎo"}]}""", full)
    }

    @Test
    fun stripCodeFencesUnwrapsMarkdownJson() {
        val wrapped = "```json\n{\"why\":\"Add 吗 at the end.\"}\n```"
        assertEquals("""{"why":"Add 吗 at the end."}""", OpenAiCompatibleTranslationService.stripCodeFences(wrapped))
    }

    @Test
    fun fallbackServiceFailsOverOnTransientErrorButNotAuthError() {
        val ok = Sentence("Hi", "嗨", "hāi")
        val secondary = object : TranslationService {
            override fun translateLines(lines: List<String>, tone: Tone, onLine: (Int, Sentence) -> Unit): List<Sentence> {
                onLine(0, ok); return listOf(ok)
            }
            override fun explainChinese(message: String) = Explained(listOf(ok), ok)
            override fun details(sentence: Sentence) = SentenceDetails(listOf("hai1"), emptyList())
            override fun explain(sentence: Sentence, details: SentenceDetails) = "Fallback why"
        }
        val busyPrimary = object : TranslationService {
            override fun translateLines(lines: List<String>, tone: Tone, onLine: (Int, Sentence) -> Unit) =
                throw TranslationException("Translation service is busy (HTTP 503). Try again.")
            override fun explainChinese(message: String) = throw TranslationException("No connection. Try again.")
            override fun details(sentence: Sentence) = throw TranslationException("No connection. Try again.")
            override fun explain(sentence: Sentence, details: SentenceDetails) = throw TranslationException("No connection. Try again.")
        }
        val authPrimary = object : TranslationService {
            override fun translateLines(lines: List<String>, tone: Tone, onLine: (Int, Sentence) -> Unit) =
                throw TranslationException("API key rejected. Check it in Pinyin Keys settings.")
            override fun explainChinese(message: String) = throw TranslationException("API key rejected. Check it in Pinyin Keys settings.")
            override fun details(sentence: Sentence) = throw TranslationException("API key rejected. Check it in Pinyin Keys settings.")
            override fun explain(sentence: Sentence, details: SentenceDetails) = throw TranslationException("API key rejected. Check it in Pinyin Keys settings.")
        }

        // Transient failure fails over cleanly to secondary.
        val res = FallbackTranslationService(busyPrimary, secondary).translateLines(listOf("Hi"))
        assertEquals(listOf(ok), res)

        // Auth failure surfaces immediately rather than hiding a bad primary key.
        var threwAuth = false
        try {
            FallbackTranslationService(authPrimary, secondary).translateLines(listOf("Hi"))
        } catch (e: TranslationException) {
            threwAuth = e.userMessage.startsWith("API key rejected")
        }
        assertTrue(threwAuth)
    }

    @Test
    fun offlinePhrasebookTranslatesWithoutInvokingCloudService() {
        val expected = Sentence("I miss you.", "我想你了。", "wǒ xiǎng nǐ le.")
        var serviceRequested = false
        // Context is never touched when phrasebookLookup & cacheLookup are supplied.
        val dummyContext = android.content.ContextWrapper(null)

        val translator = Translator(
            context = dummyContext,
            serviceProvider = {
                serviceRequested = true
                throw TranslationException("Add your API key in the Pinyin Keys app.")
            },
            tone = Tone.Casual,
            cacheLookup = { _, _ -> null },
            cacheStore = { _, _, _ -> },
            phrasebookLookup = { line -> if (Translator.normalize(line) == "i miss you") expected else null },
        )
        val result = translator.translate("I miss you.")
        assertFalse("Cloud service must not be requested on an offline phrasebook hit", serviceRequested)
        assertEquals(listOf(expected), result)
    }

    @Test
    fun numberPadDatetimeKindEnablesSeparators() {
        val dt = NumberPadKind.forInputType(InputType.TYPE_CLASS_DATETIME)
        assertNotNull(dt)
        assertTrue(dt!!.datetime)
        assertFalse(dt.phone)
    }

    @Test
    fun stripUnrequestedEmojiBlocksHallucinatedEmojiButPreservesOriginal() {
        // Plain input -> any model-added emoji must be stripped.
        assertEquals("好想你啊", Translator.stripUnrequestedEmoji("好想你啊😊", "I miss you so much"))
        assertEquals("太好了！", Translator.stripUnrequestedEmoji("太好了！ 🎉✨", "Awesome!"))
        // Original interior emoji stays, newly invented emoji is stripped.
        assertEquals("我 ❤️ 披萨", Translator.stripUnrequestedEmoji("我 ❤️ 披萨🍕", "I ❤️ pizza"))
    }

    @Test
    fun translatorStripsHallucinatedEmojiEndToEndAndKeepsSourceEmoji() {
        val dummyContext = android.content.ContextWrapper(null)
        val hallucinatingSvc = object : TranslationService {
            override fun translateLines(lines: List<String>, tone: Tone, onLine: (Int, Sentence) -> Unit): List<Sentence> {
                val s = Sentence(lines[0], "好想你啊😊", "hǎo xiǎng nǐ a 😊")
                onLine(0, s)
                return listOf(s)
            }
            override fun explainChinese(message: String) = throw UnsupportedOperationException()
            override fun details(sentence: Sentence) = throw UnsupportedOperationException()
            override fun explain(sentence: Sentence, details: SentenceDetails) = throw UnsupportedOperationException()
        }
        val t = Translator(
            context = dummyContext,
            serviceProvider = { hallucinatingSvc },
            tone = Tone.Slang,
            cacheLookup = { _, _ -> null },
            cacheStore = { _, _, _ -> },
            phrasebookLookup = { null },
            wordLookup = { null },
        )
        // Plain input -> hallucinated 😊 removed.
        val plain = t.translate("I miss you so much")
        assertEquals("好想你啊", plain[0].hanzi)
        assertFalse(plain[0].pinyin.contains("😊"))

        // Input with 🥰 -> hallucinated 😊 removed, original 🥰 re-attached.
        val withEmoji = t.translate("I miss you so much 🥰")
        assertEquals("好想你啊 🥰", withEmoji[0].hanzi)
        assertTrue(withEmoji[0].pinyin.endsWith("🥰"))
        assertFalse(withEmoji[0].hanzi.contains("😊"))
    }

    @Test
    fun fastBreakdownPipeLinesAndBundledWhyParseCleanly() {
        val chunk = OpenAiCompatibleTranslationService.parseChunkLine("好想|really miss|Verb")
        assertNotNull(chunk)
        assertEquals("好想", chunk!!.hanzi)
        assertEquals("hǎo xiǎng", chunk.pinyin)
        assertEquals("really miss", chunk.meaning)
        assertEquals("Verb", chunk.role)

        // Header or punctuation lines are ignored.
        assertEquals(null, OpenAiCompatibleTranslationService.parseChunkLine("hanzi|meaning|role"))
        assertEquals(null, OpenAiCompatibleTranslationService.parseChunkLine("，|comma|Punctuation"))

        val why = OpenAiCompatibleTranslationService.extractWhyLine("WHY: Put 啊 at the end to soften the tone.")
        assertEquals("Put 啊 at the end to soften the tone.", why)
    }
}
