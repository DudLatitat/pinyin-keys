package com.pinyinkeys.ime.translate

import android.util.Log
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Provider-agnostic OpenAI-compatible translation client (`POST {baseUrl}/chat/completions`).
 * Works with US-hosted DeepSeek (OpenRouter/DeepInfra/Together), OpenAI, Google Gemini
 * OpenAI-compatible endpoint, Qwen DashScope, DeepSeek Direct, or a private Cloudflare
 * Worker proxy — with zero extra HTTP libraries.
 *
 * Security & privacy:
 *  - Enforces HTTPS and disables HTTP redirects (`instanceFollowRedirects = false`) so
 *    Bearer credentials are never forwarded to another host.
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
    @Volatile private var activeConn: HttpURLConnection? = null

    override fun cancelActive() {
        runCatching { activeConn?.disconnect() }
    }

    override fun explainChinese(message: String): Explained =
        call("explain_chinese", Prompts.EXPLAIN_SYSTEM, message, Prompts.EXPLAIN_SCHEMA, 4000, Explained.serializer())

    override fun translateLines(
        lines: List<String>,
        tone: Tone,
        onLine: (Int, Sentence) -> Unit,
    ): List<Sentence> {
        val system = when (tone) {
            Tone.Casual -> Prompts.TRANSLATE_SYSTEM
            Tone.Slang -> Prompts.TRANSLATE_SYSTEM + "\n\n" + Prompts.SLANG_NOTE
            Tone.Polite -> Prompts.TRANSLATE_SYSTEM + "\n\n" + Prompts.POLITE_NOTE
        }
        val scanner = JsonItemScanner()
        var emitted = 0
        val out = call(
            schemaName = "translate_lines",
            system = system,
            user = Prompts.numberedLines(lines),
            schema = Prompts.TRANSLATE_SCHEMA,
            maxTokens = 8000,
            serializer = LineResults.serializer(),
            canRetry = { emitted == 0 },
            onDelta = { chunk ->
                for (item in scanner.append(chunk)) {
                    val line = runCatching { json.decodeFromString(LineResult.serializer(), item) }.getOrNull()
                    if (line != null && emitted < lines.size) {
                        onLine(emitted, Sentence(lines[emitted], line.hanzi, line.pinyin))
                        emitted++
                    }
                }
            },
        )
        if (out.sentences.size != lines.size) {
            throw TranslationException("Couldn't translate. Try again.")
        }
        return lines.zip(out.sentences) { en, r -> Sentence(en, r.hanzi, r.pinyin) }
    }

    override fun details(sentence: Sentence): SentenceDetails =
        call("sentence_details", Prompts.DETAILS_SYSTEM, Prompts.sentenceInput(sentence), Prompts.DETAILS_SCHEMA, 4000, SentenceDetails.serializer())

    override fun explain(sentence: Sentence, details: SentenceDetails): String =
        call("explain_why", Prompts.WHY_SYSTEM, Prompts.whyInput(sentence, details), Prompts.WHY_SCHEMA, 2000, WhyResult.serializer()).why

    private fun <T> call(
        schemaName: String,
        system: String,
        user: String,
        schema: String,
        maxTokens: Int,
        serializer: KSerializer<T>,
        canRetry: () -> Boolean = { true },
        onDelta: ((String) -> Unit)? = null,
    ): T {
        val body = buildRequestBody(schemaName, system, user, schema, maxTokens, stream = onDelta != null)
        var lastError: TranslationException? = null
        val maxAttempts = 2
        for (attempt in 1..maxAttempts) {
            try {
                return executeOnce(body, serializer, onDelta)
            } catch (e: RetryableException) {
                lastError = e.wrapped
                if (attempt < maxAttempts && canRetry()) {
                    Log.w(TAG, "Transient error (${e.reason}); retrying once")
                    try {
                        Thread.sleep(350)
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
        schema: String,
        maxTokens: Int,
        stream: Boolean,
    ): String {
        val schemaElement: JsonElement = json.parseToJsonElement(schema)
        val payload = buildJsonObject {
            put("model", model)
            put("max_tokens", maxTokens)
            if (stream) put("stream", true)
            if (sendReasoningEffortNone) put("reasoning_effort", "none")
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
        return payload.toString()
    }

    private fun <T> executeOnce(
        body: String,
        serializer: KSerializer<T>,
        onDelta: ((String) -> Unit)?,
    ): T {
        val text = if (onDelta != null) {
            requestStream(body, onDelta)
        } else {
            val raw = requestText(body)
            extractNonStreamedContent(raw)
        }
        val cleaned = stripCodeFences(text)
        return try {
            json.decodeFromString(serializer, cleaned)
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected reply format (len=${cleaned.length}, first=${firstCharClass(cleaned)})")
            throw TranslationException("Couldn't translate (E1). Try again.", e)
        }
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

    internal fun parseSseStream(reader: java.io.BufferedReader, onDelta: (String) -> Unit): String {
        val out = StringBuilder()
        var finishReason: String? = null
        while (true) {
            val line = reader.readLine() ?: break
            if (!line.startsWith("data:")) continue
            val data = line.removePrefix("data:").trim()
            if (data.isEmpty()) continue
            if (data == "[DONE]") break
            val ev = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
            // Provider-level error event inside SSE stream.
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

    private fun openConnection(): HttpURLConnection {
        val normalizedBase = baseUrl.trimEnd('/')
        val url = try {
            URL("$normalizedBase/chat/completions")
        } catch (e: Exception) {
            throw TranslationException("Invalid Base URL in settings.", e)
        }
        if (url.protocol != "https") {
            throw TranslationException("Base URL must start with https://")
        }
        return (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Accept", "application/json")
        }
    }

    private fun requestText(body: String): String {
        val conn = openConnection()
        activeConn = conn
        return try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                drainError(conn)
                throw mapHttpError(code)
            }
        } catch (e: TranslationException) {
            throw e
        } catch (e: RetryableException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Network error: ${e.javaClass.simpleName}")
            throw RetryableException(e.javaClass.simpleName, TranslationException("No connection. Try again.", e))
        } finally {
            if (activeConn === conn) activeConn = null
        }
    }

    private fun requestStream(body: String, onDelta: (String) -> Unit): String {
        val conn = openConnection()
        conn.setRequestProperty("Accept", "text/event-stream")
        activeConn = conn
        return try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                drainError(conn)
                throw mapHttpError(code)
            }
            val ct = conn.contentType.orEmpty().lowercase()
            if (ct.contains("text/event-stream")) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { parseSseStream(it, onDelta) }
            } else {
                // Some proxies ignore stream=true and return a normal JSON body; handle gracefully.
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val text = extractNonStreamedContent(raw)
                onDelta(text)
                text
            }
        } catch (e: TranslationException) {
            throw e
        } catch (e: RetryableException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Network error: ${e.javaClass.simpleName}")
            throw RetryableException(e.javaClass.simpleName, TranslationException("No connection. Try again.", e))
        } finally {
            if (activeConn === conn) activeConn = null
        }
    }

    private fun drainError(conn: HttpURLConnection) {
        runCatching { conn.errorStream?.use { it.readBytes() } }
    }

    private fun mapHttpError(code: Int): Throwable {
        Log.w(TAG, "API error HTTP $code")
        return when (code) {
            401, 403 -> TranslationException("API key rejected. Check it in Pinyin Keys settings.")
            429 -> RetryableException("HTTP 429", TranslationException("Too many requests right now. Try again in a moment."))
            in 300..399 -> TranslationException("Base URL redirected (HTTP $code). Use the direct HTTPS endpoint.")
            400, 404 -> TranslationException("Request rejected (HTTP $code). Check Base URL and Model in settings.")
            in 500..599 -> RetryableException("HTTP $code", TranslationException("Translation service is busy (HTTP $code). Try again."))
            else -> TranslationException("Translation failed (HTTP $code). Try again.")
        }
    }

    private class RetryableException(val reason: String, val wrapped: TranslationException) : Exception(wrapped)

    companion object {
        private const val TAG = "OpenAiTranslation"

        /** Removes leading/trailing ```json fences if a non-strict provider wraps its JSON output. */
        internal fun stripCodeFences(raw: String): String {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("```")) return trimmed
            val firstNewline = trimmed.indexOf('\n')
            if (firstNewline < 0) return trimmed
            val inner = trimmed.substring(firstNewline + 1)
            val endFence = inner.lastIndexOf("```")
            return (if (endFence >= 0) inner.substring(0, endFence) else inner).trim()
        }

        private fun firstCharClass(s: String): String = when (val c = s.firstOrNull()) {
            null -> "empty"
            '{' -> "brace"
            '[' -> "bracket"
            '<' -> "angle"
            else -> if (c.isLetter()) "letter" else "other"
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
    override fun explain(sentence: Sentence, details: SentenceDetails): String = withFallback { it.explain(sentence, details) }

    private inline fun <T> withFallback(block: (TranslationService) -> T): T = try {
        block(primary)
    } catch (e: TranslationException) {
        if (isAuthError(e)) throw e
        block(fallback)
    }

    private fun isAuthError(e: TranslationException): Boolean =
        e.userMessage.startsWith("API key rejected")
}
