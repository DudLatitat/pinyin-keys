package com.pinyinkeys.ime.translate

import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.TimeUnit

/**
 * On-device EN <-> ZH translation powered by Google ML Kit Translate + [LocalPinyin].
 * Runs in ~20–50 ms completely offline once the ~35 MB Chinese language pack is downloaded
 * from Settings -> Translation. Zero network traffic during translation; clients are closed
 * automatically on low memory to keep IME RSS lean.
 */
class MlKitTranslationService : TranslationService {

    override fun translateLines(
        lines: List<String>,
        tone: Tone,
        onLine: (Int, Sentence) -> Unit,
    ): List<Sentence> {
        if (!isModelReady()) {
            throw TranslationException("Download the offline pack in Translation settings first.")
        }
        val client = getEnToZh()
        val out = ArrayList<Sentence>(lines.size)
        lines.forEachIndexed { i, en ->
            val hanzi = try {
                Tasks.await(client.translate(en), 15, TimeUnit.SECONDS).trim()
            } catch (e: Exception) {
                Log.w(TAG, "Offline EN->ZH failed (${e.javaClass.simpleName})")
                throw TranslationException("Offline translation failed. Try again.", e)
            }
            if (hanzi.isEmpty()) throw TranslationException("Offline translation returned empty result.")
            val sentence = Sentence(en, hanzi, LocalPinyin.toToneMarked(hanzi))
            onLine(i, sentence)
            out += sentence
        }
        return out
    }

    override fun explainChinese(message: String): Explained {
        if (!isModelReady()) {
            throw TranslationException("Download the offline pack in Translation settings first.")
        }
        val client = getZhToEn()
        val parts = message.split(Regex("(?<=[。！？!?])\\s*|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        val sentences = parts.map { hanzi ->
            val en = try {
                Tasks.await(client.translate(hanzi), 15, TimeUnit.SECONDS).trim()
            } catch (e: Exception) {
                Log.w(TAG, "Offline ZH->EN failed (${e.javaClass.simpleName})")
                throw TranslationException("Offline explain failed. Try again.", e)
            }
            Sentence(en, hanzi, LocalPinyin.toToneMarked(hanzi))
        }
        val reply = Sentence("Got it, thanks!", "好的，谢谢！", "hǎo de, xièxie!")
        return Explained(sentences, reply)
    }

    override fun details(sentence: Sentence): SentenceDetails {
        val syllables = LocalPinyin.toNumberedSyllables(sentence.hanzi)
        val chars = sentence.hanzi.filter { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
        val chunks = chars.mapIndexed { idx, ch ->
            val h = ch.toString()
            val py = LocalPinyin.toToneMarked(h)
            Chunk(hanzi = h, pinyin = py, role = "Char ${idx + 1}", meaning = "")
        }
        return SentenceDetails(syllables = syllables, chunks = chunks)
    }

    override fun explain(sentence: Sentence, details: SentenceDetails): String =
        "Offline mode: connect an API key in Translation settings for grammar explanations."

    companion object {
        private const val TAG = "MlKitTranslate"
        @Volatile private var enToZh: Translator? = null
        @Volatile private var zhToEn: Translator? = null
        @Volatile private var cachedDownloaded: Boolean? = null

        private fun zhModel() = TranslateRemoteModel.Builder(TranslateLanguage.CHINESE).build()

        private fun getEnToZh(): Translator = enToZh ?: synchronized(this) {
            enToZh ?: Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.ENGLISH)
                    .setTargetLanguage(TranslateLanguage.CHINESE)
                    .build(),
            ).also { enToZh = it }
        }

        private fun getZhToEn(): Translator = zhToEn ?: synchronized(this) {
            zhToEn ?: Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.CHINESE)
                    .setTargetLanguage(TranslateLanguage.ENGLISH)
                    .build(),
            ).also { zhToEn = it }
        }

        /** Fast check (runs on background thread) for whether the ~35 MB Chinese pack is on device. */
        fun isModelReady(forceRefresh: Boolean = false): Boolean {
            if (!forceRefresh) cachedDownloaded?.let { return it }
            return runCatching {
                Tasks.await(RemoteModelManager.getInstance().isModelDownloaded(zhModel()), 5, TimeUnit.SECONDS)
            }.getOrDefault(false).also { cachedDownloaded = it }
        }

        /** Downloads the ~35 MB Chinese translation pack on demand (call on Dispatchers.IO). */
        fun downloadModel(wifiOnly: Boolean = false): Result<Unit> = runCatching {
            val conds = DownloadConditions.Builder().apply {
                if (wifiOnly) requireWifi()
            }.build()
            // Download both directions cleanly via the EN->ZH client (downloads EN + ZH models).
            Tasks.await(getEnToZh().downloadModelIfNeeded(conds), 180, TimeUnit.SECONDS)
            cachedDownloaded = true
        }

        /** Deletes the on-device Chinese translation pack to reclaim storage (call on Dispatchers.IO). */
        fun deleteModel(): Result<Unit> = runCatching {
            releaseMemory()
            Tasks.await(RemoteModelManager.getInstance().deleteDownloadedModel(zhModel()), 15, TimeUnit.SECONDS)
            cachedDownloaded = false
        }

        /** Releases native ML Kit interpreter RAM when the keyboard goes to background / low memory. */
        fun releaseMemory() {
            synchronized(this) {
                runCatching { enToZh?.close() }
                runCatching { zhToEn?.close() }
                enToZh = null
                zhToEn = null
            }
        }
    }
}
