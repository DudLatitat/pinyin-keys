package com.pinyinkeys.ime

import android.content.Context
import android.content.SharedPreferences
import com.pinyinkeys.ime.translate.Sentence
import com.pinyinkeys.ime.translate.SentenceDetails
import com.pinyinkeys.ime.translate.Tone
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/**
 * Saves each sentence's breakdown and "Why?" on the phone so each is paid for only once.
 * Encrypted like the settings (it's derived from message text), private to the app,
 * and excluded from backups. Keyed by a hash of the sentence, not the sentence itself.
 */
class SentenceCache(context: Context) {
    // Process-wide singleton EncryptedSharedPreferences (avoids re-opening Keystore on every call).
    private val prefs: SharedPreferences = shared(context)

    private val json = Json { ignoreUnknownKeys = true }

    fun getWhy(s: Sentence): String? = prefs.getString("why:" + key(s), null)
    fun putWhy(s: Sentence, why: String) = put("why:" + key(s), why)

    fun getDetails(s: Sentence): SentenceDetails? = prefs.getString("details:" + key(s), null)?.let {
        runCatching { json.decodeFromString(SentenceDetails.serializer(), it) }.getOrNull()
    }
    fun putDetails(s: Sentence, d: SentenceDetails) =
        put("details:" + key(s), json.encodeToString(SentenceDetails.serializer(), d))

    /** A sentence translated before (keyed by tone + normalized English). */
    fun getTranslation(english: String, tone: Tone = Tone.Casual): Sentence? =
        prefs.getString(trKey(english, tone), null)?.let {
            runCatching { json.decodeFromString(Sentence.serializer(), it) }.getOrNull()
                ?.copy(en = english)
        }

    fun putTranslation(english: String, s: Sentence, tone: Tone = Tone.Casual) =
        put(trKey(english, tone), json.encodeToString(Sentence.serializer(), s))

    private fun trKey(english: String, tone: Tone): String =
        "tr:${tone.name}:" + hash(Translator.normalize(english))

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun put(k: String, v: String) {
        // Track entry count in a lightweight counter instead of calling prefs.all (which decrypts every key).
        synchronized(Companion) {
            val isNew = !prefs.contains(k)
            val count = prefs.getInt(COUNT_KEY, 0)
            val editor = prefs.edit()
            if (isNew && count >= MAX_ENTRIES) {
                editor.clear()
                editor.putInt(COUNT_KEY, 1)
            } else if (isNew) {
                editor.putInt(COUNT_KEY, count + 1)
            }
            editor.putString(k, v).apply()
        }
    }

    private fun key(s: Sentence): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest((s.en + "\u0000" + s.hanzi).toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val FILE_NAME = "sentence_cache_encrypted"
        private const val COUNT_KEY = "_entry_count"
        private const val MAX_ENTRIES = 5000
        @Volatile private var cached: SharedPreferences? = null

        private fun shared(context: Context): SharedPreferences =
            cached ?: synchronized(this) {
                cached ?: Settings.openEncrypted(context, FILE_NAME).also { cached = it }
            }
    }
}
