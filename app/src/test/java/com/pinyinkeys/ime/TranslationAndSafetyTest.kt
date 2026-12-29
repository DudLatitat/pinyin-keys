package com.pinyinkeys.ime

import android.text.InputType
import com.pinyinkeys.ime.translate.Explained
import com.pinyinkeys.ime.translate.FallbackTranslationService
import com.pinyinkeys.ime.translate.JsonItemScanner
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
        assertEquals("json_schema", obj["response_format"]?.jsonObject?.get("type")?.jsonPrimitive?.content)
        assertEquals(2, obj["messages"]?.jsonArray?.size)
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
}
