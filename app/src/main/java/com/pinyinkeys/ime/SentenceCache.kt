package com.pinyinkeys.ime

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import android.util.LruCache
import com.pinyinkeys.ime.saved.AppDatabase
import com.pinyinkeys.ime.saved.CachedEntry
import com.pinyinkeys.ime.translate.Sentence
import com.pinyinkeys.ime.translate.SentenceDetails
import com.pinyinkeys.ime.translate.Tone
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Two-tier encrypted cache for translations, breakdowns, and "Why?" explanations:
 *  - L1: process-wide in-memory [LruCache] (512 entries, <0.05 ms hit, zero I/O).
 *  - L2: Room SQLite (`cached_entries`) with Android Keystore AES-256-GCM payload
 *    encryption and smooth LRU eviction at 20,000 entries (replaces EncryptedSharedPreferences
 *    so lookups are fast and the cache never suffers a full wipe).
 */
class SentenceCache(context: Context) {
    private val appCtx = context.applicationContext

    fun getWhy(s: Sentence): String? = getRaw("why:" + key(s))
    fun putWhy(s: Sentence, why: String) = putRaw("why:" + key(s), why)

    fun getDetails(s: Sentence): SentenceDetails? = getRaw("details:" + key(s))?.let {
        runCatching { json.decodeFromString(SentenceDetails.serializer(), it) }.getOrNull()
    }
    fun putDetails(s: Sentence, d: SentenceDetails) =
        putRaw("details:" + key(s), json.encodeToString(SentenceDetails.serializer(), d))

    /** A sentence translated before (keyed by tone + canonicalized English). */
    fun getTranslation(english: String, tone: Tone = Tone.Casual): Sentence? =
        getRaw(trKey(english, tone))?.let {
            runCatching { json.decodeFromString(Sentence.serializer(), it) }.getOrNull()
                ?.copy(en = english)
        }

    fun putTranslation(english: String, s: Sentence, tone: Tone = Tone.Casual) =
        putRaw(trKey(english, tone), json.encodeToString(Sentence.serializer(), s))

    private fun trKey(english: String, tone: Tone): String =
        "tr:${tone.name}:" + hash(Translator.normalize(english))

    private fun key(s: Sentence): String = hash(s.en + "\u0000" + s.hanzi)

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun getRaw(cacheKey: String): String? {
        l1.get(cacheKey)?.let { return it }
        val dao = AppDatabase.get(appCtx).cache()
        val entry = runCatching { dao.get(cacheKey) }.getOrNull() ?: return null
        val plain = decrypt(entry.payload) ?: return null
        l1.put(cacheKey, plain)
        runCatching { dao.touch(cacheKey, System.currentTimeMillis()) }
        return plain
    }

    private fun putRaw(cacheKey: String, value: String) {
        l1.put(cacheKey, value)
        val encrypted = encrypt(value) ?: return
        val dao = AppDatabase.get(appCtx).cache()
        runCatching {
            dao.upsert(CachedEntry(cacheKey, encrypted, System.currentTimeMillis()))
            if (writesSincePrune.incrementAndGet() >= PRUNE_INTERVAL) {
                writesSincePrune.set(0)
                val total = dao.count()
                if (total > MAX_ENTRIES) {
                    dao.evictOldest((total - MAX_ENTRIES) + EVICT_BATCH)
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "L2 cache write skipped (${e.javaClass.simpleName})")
        }
    }

    private fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ct.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ct, 0, combined, 1 + iv.size, ct.size)
        Base64.encodeToString(combined, Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(encoded: String): String? = runCatching {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        if (combined.size < 14) return null
        val ivLen = combined[0].toInt() and 0xFF
        if (ivLen < 12 || combined.size <= 1 + ivLen) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, combined, 1, ivLen))
        val pt = cipher.doFinal(combined, 1 + ivLen, combined.size - 1 - ivLen)
        String(pt, Charsets.UTF_8)
    }.onFailure { e ->
        // If Android Keystore ever invalidates the key after an OS restore, clear stale rows.
        Log.w(TAG, "Cache decrypt failed (${e.javaClass.simpleName}); resetting L2 cache")
        runCatching { AppDatabase.get(appCtx).cache().clearAll() }
        resetKey()
    }.getOrNull()

    companion object {
        private const val TAG = "SentenceCache"
        private const val KEY_ALIAS = "pinyin_keys_cache_v2"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val MAX_ENTRIES = 20_000
        private const val EVICT_BATCH = 2_000
        private const val PRUNE_INTERVAL = 50

        private val json = Json { ignoreUnknownKeys = true }
        private val l1 = LruCache<String, String>(512)
        private val writesSincePrune = AtomicInteger(0)
        @Volatile private var cachedKey: SecretKey? = null

        private fun secretKey(): SecretKey = cachedKey ?: synchronized(this) {
            cachedKey ?: loadOrCreateKey().also { cachedKey = it }
        }

        private fun resetKey() {
            synchronized(this) {
                cachedKey = null
                runCatching {
                    val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
                    ks.deleteEntry(KEY_ALIAS)
                }
            }
        }

        private fun loadOrCreateKey(): SecretKey {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            gen.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            return gen.generateKey()
        }
    }
}
