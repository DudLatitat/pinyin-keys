package com.pinyinkeys.ime.translate

import android.util.Log
import com.pinyinkeys.ime.Translator
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.IOException
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Provider-agnostic OpenAI-compatible translation client (`POST {baseUrl}/chat/completions`)
 * powered by a shared singleton OkHttp HTTP/2 connection pool.
 *
 * Speed optimizations:
 *  - Reuses persistent HTTP/2 + TLS 1.3 connections across translations (eliminates repeated
 *    150–400ms cellular handshakes without unsolicited background pings).
 *  - [translateLines] streams Hanzi-only output (no JSON schema / no LLM-generated pinyin),
 *    cutting output tokens by ~60% and computing tone-marked Pinyin locally in <2ms via [LocalPinyin].
 *  - Adds `provider: { sort: "latency" }` automatically for OpenRouter endpoints and
 *    `temperature: 0.2` for faster, more consistent decoding.
 *
 * Security & privacy:
 *  - Enforces HTTPS and disables HTTP/SSL redirects so Bearer credentials never leave the configured host.
 *  - Never logs message content, translations, prompts, or API keys.
 */
class OpenAiCompatibleTranslationService(
    private val apiKey: String,
    private val baseUrl: String = ProviderPreset.DEFAULT.defaultBaseUrl,
    private val model: String = ProviderPreset.DEFAULT.defaultModel,
    private val supportsStrictJsonSchema: Boolean = ProviderPreset.DEFAULT.supportsStrictJsonSchema,
    private val sendReasoningEffortNone: Boolean = ProviderPreset.DEFAULT.sendReasoningEffortNone,
) : TranslationService {

    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var activeCall: Call? = null

    override fun cancelActive() {
        runCatching { activeCall?.cancel() }
    }

    override fun warmUp() {
        // Lightweight HEAD request to pre-warm DNS + TLS 1.3 + HTTP/2 in sharedHttpClient
        // with zero message text and ~0 bytes of response body (owner's decision in CLAUDE.md).
        runCatching {
            val normalizedBase = baseUrl.trimEnd('/')
            val url = URL("$normalizedBase/models")
            if (url.protocol != "https") return
            val req = Request.Builder()
                .url(url.toString())
                .head()
                .header("Authorization", "Bearer $apiKey")
                .build()
            val fastClient = sharedHttpClient.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
            fastClient.newCall(req).execute().close()
        }
    }

    override fun explainChinese(message: String): Explained {
        val raw = callJson("explain_chinese", Prompts.EXPLAIN_SYSTEM, message, Prompts.EXPLAIN_SCHEMA, 4000, Explained.serializer())
        // Backfill pinyin locally if a provider ever omits it.
        val fixedSentences = raw.sentences.map { s ->
            if (s.pinyin.isBlank()) s.copy(pinyin = LocalPinyin.toToneMarked(s.hanzi)) else s
        }
        val fixedReply = if (raw.reply.pinyin.isBlank()) {
            raw.reply.copy(pinyin = LocalPinyin.toToneMarked(raw.reply.hanzi))
        } else raw.reply
        return Explained(fixedSentences, fixedReply)
    }

    override fun translateLines(
        lines: List<String>,
        tone: Tone,
        onLine: (Int, Sentence) -> Unit,
    ): List<Sentence> {
        if (lines.isEmpty()) return emptyList()
        val single = lines.size == 1
        val basePrompt = if (single) Prompts.TRANSLATE_HANZI_SINGLE_SYSTEM else Prompts.TRANSLATE_HANZI_MULTI_SYSTEM
        val system = when (tone) {
            Tone.Casual -> basePrompt
            Tone.Slang -> basePrompt + "\n\n" + Prompts.SLANG_NOTE
            Tone.Polite -> basePrompt + "\n\n" + Prompts.POLITE_NOTE
        }
        val user = if (single) lines[0] else Prompts.numberedLines(lines)
        val maxTokens = (lines.size * 120).coerceIn(256, 2048)
        val body = buildRequestBody(
            schemaName = "translate_lines",
            system = system,
            user = user,
            schema = null,
            maxTokens = maxTokens,
            stream = true,
        )

        var emittedAny = false
        val rawOutput = executeWithRetry(canRetry = { !emittedAny }) {
            if (single) {
                val acc = StringBuilder()
                var lastEmitLen = 0
                requestStream(body) { chunk ->
                    acc.append(chunk)
                    val cur = Translator.stripUnrequestedEmoji(cleanHanziLine(acc.toString()), lines[0])
                    // Stream live Hanzi + local Pinyin updates right onto the card!
                    if (cur.isNotEmpty() && cur.length - lastEmitLen >= 2) {
                        lastEmitLen = cur.length
                        emittedAny = true
                        onLine(0, Sentence(lines[0], cur, LocalPinyin.toToneMarked(cur)))
                    }
                }
            } else {
                val lineBuf = StringBuilder()
                var emittedCount = 0
                requestStream(body) { chunk ->
                    lineBuf.append(chunk)
                    while (true) {
                        val nl = lineBuf.indexOf('\n')
                        if (nl < 0) break
                        val rawLine = lineBuf.substring(0, nl)
                        lineBuf.delete(0, nl + 1)
                        if (emittedCount < lines.size) {
                            val hanzi = Translator.stripUnrequestedEmoji(cleanHanziLine(rawLine), lines[emittedCount])
                            if (hanzi.isNotEmpty()) {
                                emittedAny = true
                                val idx = emittedCount++
                                onLine(idx, Sentence(lines[idx], hanzi, LocalPinyin.toToneMarked(hanzi)))
                            }
                        }
                    }
                }
            }
        }

        val parsed = parseHanziLines(rawOutput, lines.size)
        if (parsed.size != lines.size) {
            throw TranslationException("Couldn't translate. Try again.")
        }
        return lines.mapIndexed { i, en ->
            val hanzi = Translator.stripUnrequestedEmoji(parsed[i], en)
            val sentence = Sentence(en, hanzi, LocalPinyin.toToneMarked(hanzi))
            onLine(i, sentence)
            sentence
        }
    }

    override fun details(sentence: Sentence): SentenceDetails = detailsStreaming(sentence) {}

    override fun detailsStreaming(
        sentence: Sentence,
        onPartial: (SentenceDetails) -> Unit,
    ): SentenceDetails {
        val syllables = LocalPinyin.toNumberedSyllables(sentence.hanzi)
        val user = "English: ${sentence.en}\nChinese: ${sentence.hanzi}"
        val body = buildRequestBody(
            schemaName = "sentence_details",
            system = Prompts.DETAILS_FAST_SYSTEM,
            user = user,
            schema = null,
            maxTokens = 450,
            stream = true,
        )
        val chunks = ArrayList<Chunk>()
        var whyText: String? = null
        var emittedAny = false

        fun consumeLine(rawLine: String) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("```")) return
            val why = extractWhyLine(line)
            if (why != null) {
                whyText = if (whyText.isNullOrEmpty()) why else "$whyText $why"
                return
            }
            val chunk = parseChunkLine(line) ?: return
            chunks += chunk
            emittedAny = true
            onPartial(SentenceDetails(syllables = syllables, chunks = chunks.toList(), why = whyText))
        }

        executeWithRetry(canRetry = { !emittedAny }) {
            val lineBuf = StringBuilder()
            requestStream(body) { piece ->
                lineBuf.append(piece)
                while (true) {
                    val nl = lineBuf.indexOf('\n')
                    if (nl < 0) break
                    val oneLine = lineBuf.substring(0, nl)
                    lineBuf.delete(0, nl + 1)
                    consumeLine(oneLine)
                }
            }
            if (lineBuf.isNotEmpty()) consumeLine(lineBuf.toString())
        }

        if (chunks.isEmpty()) {
            // Fallback for any custom provider that ignored the pipe format.
            return callJson(
                "sentence_details",
                Prompts.DETAILS_SYSTEM,
                Prompts.sentenceInput(sentence),
                Prompts.DETAILS_SCHEMA,
                2000,
                SentenceDetails.serializer(),
            )
        }
        val finalDetails = SentenceDetails(
            syllables = syllables,
            chunks = chunks.toList(),
            why = whyText?.trim()?.takeIf { it.isNotEmpty() },
        )
        onPartial(finalDetails)
        return finalDetails
    }

    override fun explain(sentence: Sentence, details: SentenceDetails): String =
        explainStreaming(sentence, details) {}

    override fun explainStreaming(
        sentence: Sentence,
        details: SentenceDetails,
        onPartial: (String) -> Unit,
    ): String {
        details.why?.trim()?.takeIf { it.isNotEmpty() }?.let { cachedWhy ->
            onPartial(cachedWhy)
            return cachedWhy
        }
        val body = buildRequestBody(
            schemaName = "explain_why",
            system = Prompts.WHY_FAST_SYSTEM,
            user = Prompts.whyInput(sentence, details),
            schema = null,
            maxTokens = 220,
            stream = true,
        )
        var emittedAny = false
        val raw = executeWithRetry(canRetry = { !emittedAny }) {
            val acc = StringBuilder()
            var lastEmitLen = 0
            requestStream(body) { piece ->
                acc.append(piece)
                val cur = stripCodeFences(acc.toString()).trim()
                if (cur.isNotEmpty() && cur.length - lastEmitLen >= 8) {
                    lastEmitLen = cur.length
                    emittedAny = true
                    onPartial(cur)
                }
            }
        }
        val finalWhy = cleanWhyOutput(raw)
        if (finalWhy.isEmpty()) throw TranslationException("Couldn't load explanation. Try again.")
        onPartial(finalWhy)
        return finalWhy
    }

    private fun <T> callJson(
        schemaName: String,
        system: String,
        user: String,
        schema: String,
        maxTokens: Int,
        serializer: KSerializer<T>,
    ): T {
        val body = buildRequestBody(schemaName, system, user, schema, maxTokens, stream = false)
        return executeWithRetry(canRetry = { true }) {
            val raw = requestText(body)
            val text = extractNonStreamedContent(raw)
            val cleaned = stripCodeFences(text)
            try {
                json.decodeFromString(serializer, cleaned)
            } catch (e: Exception) {
                Log.w(TAG, "Unexpected reply format (len=${cleaned.length}, first=${firstCharClass(cleaned)})")
                throw TranslationException("Couldn't translate (E1). Try again.", e)
            }
        }
    }

    private fun <T> executeWithRetry(canRetry: () -> Boolean, block: () -> T): T {
        var lastError: TranslationException? = null
        val maxAttempts = 2
        for (attempt in 1..maxAttempts) {
            try {
                return block()
            } catch (e: RetryableException) {
                lastError = e.wrapped
                if (attempt < maxAttempts && canRetry()) {
                    Log.w(TAG, "Transient error (${e.reason}); retrying once")
                    try {
                        Thread.sleep(300)
                    } catch (_: InterruptedException) {
                        throw e.wrapped
                    }
                    continue
                }
                throw e.wrapped
            }
        }
        throw lastError ?: TranslationException("Couldn't translate. Try again.")
    }

    internal fun buildRequestBody(
        schemaName: String,
        system: String,
        user: String,
        schema: String?,
        maxTokens: Int,
        stream: Boolean,
    ): String {
        val payload = buildJsonObject {
            put("model", model)
            put("max_tokens", maxTokens)
            put("temperature", 0.2)
            if (stream) put("stream", true)
            if (sendReasoningEffortNone) put("reasoning_effort", "none")
            // Steer OpenRouter to the lowest-TTFT host automatically.
            if (baseUrl.contains("openrouter.ai", ignoreCase = true)) {
                put("provider", buildJsonObject {
                    put("sort", "latency")
                })
            }
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", system)
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", user)
                })
            })
            if (schema != null) {
                val schemaElement: JsonElement = json.parseToJsonElement(schema)
                put("response_format", if (supportsStrictJsonSchema) {
                    buildJsonObject {
                        put("type", "json_schema")
                        put("json_schema", buildJsonObject {
                            put("name", schemaName)
                            put("strict", true)
                            put("schema", schemaElement)
                        })
                    }
                } else {
                    buildJsonObject { put("type", "json_object") }
                })
            }
        }
        return payload.toString()
    }

    internal fun extractNonStreamedContent(raw: String): String {
        val root = try {
            json.parseToJsonElement(raw).jsonObject
        } catch (e: Exception) {
            throw TranslationException("Couldn't translate (E1). Try again.", e)
        }
        val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw TranslationException("Couldn't translate (E2). Try again.")
        checkFinishReason(choice["finish_reason"]?.jsonPrimitive?.contentOrNull)
        val msg = choice["message"]?.jsonObject
            ?: throw TranslationException("Couldn't translate (E2). Try again.")
        if (msg["refusal"]?.jsonPrimitive?.contentOrNull?.isNotBlank() == true) {
            throw TranslationException("The translation service wouldn't translate that text.")
        }
        return msg["content"]?.jsonPrimitive?.contentOrNull
            ?: throw TranslationException("Couldn't translate (E2). Try again.")
    }

    internal fun parseSseStream(reader: BufferedReader, onDelta: (String) -> Unit): String {
        val out = StringBuilder()
        var finishReason: String? = null
        while (true) {
            val line = reader.readLine() ?: break
            if (!line.startsWith("data:")) continue
            val data = line.removePrefix("data:").trim()
            if (data.isEmpty()) continue
            if (data == "[DONE]") break
            val ev = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
            if (ev["error"] != null) {
                val errObj = ev["error"] as? JsonObject
                val code = errObj?.get("code")?.jsonPrimitive?.contentOrNull ?: ""
                val msg = if (code == "overloaded" || code == "rate_limit_exceeded") {
                    "Too many requests right now. Try again in a moment."
                } else {
                    "Translation service error. Try again."
                }
                throw RetryableException("sse_error", TranslationException(msg))
            }
            val choice = ev["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: continue
            choice["finish_reason"]?.jsonPrimitive?.contentOrNull?.let { if (it != "null") finishReason = it }
            val delta = choice["delta"]?.jsonObject ?: continue
            val piece = delta["content"]?.jsonPrimitive?.contentOrNull
            if (!piece.isNullOrEmpty()) {
                out.append(piece)
                onDelta(piece)
            }
        }
        checkFinishReason(finishReason)
        return out.toString()
    }

    private fun checkFinishReason(reason: String?) {
        when (reason) {
            "content_filter" -> throw TranslationException("The translation service wouldn't translate that text.")
            "length" -> throw TranslationException("That message is too long to translate at once.")
        }
    }

    private fun buildRequest(body: String, acceptSse: Boolean): Request {
        val normalizedBase = baseUrl.trimEnd('/')
        val url = try {
            URL("$normalizedBase/chat/completions")
        } catch (e: Exception) {
            throw TranslationException("Invalid Base URL in settings.", e)
        }
        if (url.protocol != "https") {
            throw TranslationException("Base URL must start with https://")
        }
        val b = Request.Builder()
            .url(url.toString())
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
        if (acceptSse) b.header("Accept", "text/event-stream")
        if (url.host.endsWith("openrouter.ai", ignoreCase = true)) {
            b.header("X-Title", "Pinyin Keys")
        }
        return b.build()
    }

    private fun requestText(body: String): String {
        val call = sharedHttpClient.newCall(buildRequest(body, acceptSse = false))
        activeCall = call
        return try {
            call.execute().use { resp ->
                if (resp.isRedirect) throw TranslationException("Base URL redirected; use the direct HTTPS endpoint.")
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw translateHttpError(resp.code, text)
                text
            }
        } catch (e: TranslationException) {
            throw e
        } catch (e: RetryableException) {
            throw e
        } catch (e: IOException) {
            throw RetryableException("io", TranslationException("No connection. Try again.", e))
        } finally {
            if (activeCall === call) activeCall = null
        }
    }

    private fun requestStream(body: String, onDelta: (String) -> Unit): String {
        val call = sharedHttpClient.newCall(buildRequest(body, acceptSse = true))
        activeCall = call
        return try {
            call.execute().use { resp ->
                if (resp.isRedirect) throw TranslationException("Base URL redirected; use the direct HTTPS endpoint.")
                if (!resp.isSuccessful) {
                    val errText = resp.body?.string().orEmpty()
                    throw translateHttpError(resp.code, errText)
                }
                val stream = resp.body?.byteStream()
                    ?: throw RetryableException("empty_body", TranslationException("No response. Try again."))
                stream.bufferedReader().use { reader ->
                    parseSseStream(reader, onDelta)
                }
            }
        } catch (e: TranslationException) {
            throw e
        } catch (e: RetryableException) {
            throw e
        } catch (e: IOException) {
            throw RetryableException("io", TranslationException("No connection. Try again.", e))
        } finally {
            if (activeCall === call) activeCall = null
        }
    }

    private fun translateHttpError(code: Int, errBody: String): Throwable {
        val errCode = runCatching {
            val obj = json.parseToJsonElement(errBody).jsonObject["error"]?.jsonObject
            obj?.get("code")?.jsonPrimitive?.contentOrNull
                ?: obj?.get("type")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        Log.w(TAG, "API returned HTTP $code (type=${errCode ?: "unknown"})")
        return when (code) {
            401, 403 -> TranslationException("API key rejected. Check it in Pinyin Keys settings.")
            402 -> TranslationException("Provider account has no credit left.")
            404 -> TranslationException("Model or URL not found. Check Translation settings.")
            429 -> RetryableException("429", TranslationException("Too many requests right now. Try again in a moment."))
            in 500..599 -> RetryableException("5xx", TranslationException("Translation service is busy (HTTP $code). Try again."))
            else -> TranslationException("Couldn't translate (HTTP $code). Try again.")
        }
    }

    private fun firstCharClass(s: String): String = when (s.trimStart().firstOrNull()) {
        null -> "empty"
        '{' -> "brace"
        '[' -> "bracket"
        '`' -> "fence"
        else -> "other"
    }

    private class RetryableException(val reason: String, val wrapped: TranslationException) : Exception(wrapped)

    companion object {
        private const val TAG = "OpenAiTranslate"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val LINE_PREFIX = Regex("^\\s*\\d+\\s*[.)、:：-]\\s*")

        /** Process-wide HTTP/2 connection pool shared across all requests (zero unsolicited pings). */
        internal val sharedHttpClient: OkHttpClient = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        internal fun cleanHanziLine(raw: String): String {
            var s = raw.trim()
            if (s.startsWith("```")) return ""
            s = s.replace(LINE_PREFIX, "").trim()
            if (s.length >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
                s = s.substring(1, s.length - 1).trim()
            }
            return s
        }

        internal fun parseHanziLines(raw: String, expectedCount: Int): List<String> {
            val cleaned = stripCodeFences(raw)
            if (expectedCount == 1) {
                val single = cleanHanziLine(cleaned.lines().filter { it.isNotBlank() }.joinToString(" "))
                return if (single.isNotEmpty()) listOf(single) else emptyList()
            }
            val lines = cleaned.lines().map(::cleanHanziLine).filter { it.isNotEmpty() }
            if (lines.size == expectedCount) return lines
            // If the model emitted an extra blank/header line, take lines that contain Han characters.
            val hanLines = lines.filter { l -> l.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN } }
            return if (hanLines.size == expectedCount) hanLines else lines.take(expectedCount)
        }

        internal fun stripCodeFences(text: String): String {
            val trimmed = text.trim()
            if (!trimmed.startsWith("```")) return trimmed
            val firstNl = trimmed.indexOf('\n')
            val body = if (firstNl >= 0) trimmed.substring(firstNl + 1) else trimmed.removePrefix("```")
            return body.trimEnd().removeSuffix("```").trim()
        }

        /** Parses a `hanzi|meaning|role` breakdown line and computes pinyin locally via [LocalPinyin]. */
        internal fun parseChunkLine(rawLine: String): Chunk? {
            val cleaned = rawLine.trim().replace(LINE_PREFIX, "").trim().trim('|').trim()
            val parts = cleaned.split('|').map { it.trim() }
            if (parts.size < 2) return null
            val hanzi = parts[0]
            if (hanzi.isEmpty() || hanzi.equals("hanzi", ignoreCase = true)) return null
            // Skip punctuation-only rows; keep anything containing Han characters.
            if (hanzi.none { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }) return null
            val meaning = parts[1].trim('"')
            val role = parts.getOrNull(2)?.trim('"')?.ifBlank { "Word" } ?: "Word"
            return Chunk(
                hanzi = hanzi,
                pinyin = LocalPinyin.toToneMarked(hanzi),
                role = role,
                meaning = meaning,
            )
        }

        internal fun extractWhyLine(rawLine: String): String? {
            val trimmed = rawLine.trim()
            if (trimmed.length < 4) return null
            val prefix = trimmed.substring(0, 4)
            if (!prefix.equals("WHY:", ignoreCase = true)) return null
            return trimmed.substring(4).trim().trim('"')
        }

        internal fun cleanWhyOutput(raw: String): String {
            var s = stripCodeFences(raw).trim()
            if (s.startsWith("WHY:", ignoreCase = true)) s = s.substring(4).trim()
            if (s.length >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
                s = s.substring(1, s.length - 1).trim()
            }
            return s
        }
    }
}

/**
 * Wraps a primary [TranslationService] and an optional fallback [TranslationService].
 * If the primary fails with a transient or formatting error (and has not emitted partial lines),
 * automatically retries once via the fallback provider.
 */
class FallbackTranslationService(
    private val primary: TranslationService,
    private val fallback: TranslationService,
) : TranslationService {

    override fun cancelActive() {
        primary.cancelActive()
        fallback.cancelActive()
    }

    override fun warmUp() {
        primary.warmUp()
    }

    override fun translateLines(
        lines: List<String>,
        tone: Tone,
        onLine: (Int, Sentence) -> Unit,
    ): List<Sentence> {
        var emitted = false
        return try {
            primary.translateLines(lines, tone) { idx, s ->
                emitted = true
                onLine(idx, s)
            }
        } catch (e: TranslationException) {
            if (emitted || isAuthError(e)) throw e
            fallback.translateLines(lines, tone, onLine)
        }
    }

    override fun explainChinese(message: String): Explained = withFallback { it.explainChinese(message) }
    override fun details(sentence: Sentence): SentenceDetails = withFallback { it.details(sentence) }

    override fun detailsStreaming(
        sentence: Sentence,
        onPartial: (SentenceDetails) -> Unit,
    ): SentenceDetails {
        var emitted = false
        return try {
            primary.detailsStreaming(sentence) { partial ->
                emitted = true
                onPartial(partial)
            }
        } catch (e: TranslationException) {
            if (emitted || isAuthError(e)) throw e
            fallback.detailsStreaming(sentence, onPartial)
        }
    }

    override fun explain(sentence: Sentence, details: SentenceDetails): String = withFallback { it.explain(sentence, details) }

    override fun explainStreaming(
        sentence: Sentence,
        details: SentenceDetails,
        onPartial: (String) -> Unit,
    ): String {
        var emitted = false
        return try {
            primary.explainStreaming(sentence, details) { partial ->
                emitted = true
                onPartial(partial)
            }
        } catch (e: TranslationException) {
            if (emitted || isAuthError(e)) throw e
            fallback.explainStreaming(sentence, details, onPartial)
        }
    }

    private inline fun <T> withFallback(block: (TranslationService) -> T): T = try {
        block(primary)
    } catch (e: TranslationException) {
        if (isAuthError(e)) throw e
        block(fallback)
    }

    private fun isAuthError(e: TranslationException): Boolean =
        e.userMessage.startsWith("API key rejected")
}
