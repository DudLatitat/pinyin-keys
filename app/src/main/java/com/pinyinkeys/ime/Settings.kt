package com.pinyinkeys.ime

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.pinyinkeys.ime.translate.FallbackTranslationService
import com.pinyinkeys.ime.translate.MlKitTranslationService
import com.pinyinkeys.ime.translate.OpenAiCompatibleTranslationService
import com.pinyinkeys.ime.translate.ProviderPreset
import com.pinyinkeys.ime.translate.TranslationService
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.URL
import java.security.GeneralSecurityException

/**
 * App settings, stored encrypted on the phone. The encryption key lives in the
 * Android Keystore (hardware-backed on most phones), so the file is unreadable
 * even if copied off the device. Excluded from backups by the manifest.
 */
class Settings(context: Context) {
    // Opening encrypted prefs talks to the Keystore and is slow, so it's done once per
    // process and shared by every Settings(...) object (they're cheap wrappers).
    private val prefs: SharedPreferences = shared(context)

    companion object {
        private const val TAG = "Settings"
        private const val FILE_NAME = "settings_encrypted"
        @Volatile private var cached: SharedPreferences? = null

        /**
         * Opens an EncryptedSharedPreferences file with corruption recovery: if an Android
         * Keystore entry becomes unreadable after an OS upgrade or restore, deletes the
         * corrupted file and recreates it instead of crash-looping the keyboard.
         */
        internal fun openEncrypted(context: Context, name: String): SharedPreferences {
            val appCtx = context.applicationContext
            fun create(): SharedPreferences = EncryptedSharedPreferences.create(
                name,
                MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
                appCtx,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
            return try {
                create()
            } catch (e: GeneralSecurityException) {
                Log.w(TAG, "Encrypted prefs unreadable ($name: ${e.javaClass.simpleName}); resetting")
                appCtx.deleteSharedPreferences(name)
                create()
            } catch (e: IOException) {
                Log.w(TAG, "Encrypted prefs I/O failure ($name: ${e.javaClass.simpleName}); resetting")
                appCtx.deleteSharedPreferences(name)
                create()
            }
        }

        private fun shared(context: Context): SharedPreferences =
            cached ?: synchronized(this) {
                cached ?: openEncrypted(context, FILE_NAME).also { cached = it }
            }

        fun isValidHttpsUrl(url: String): Boolean = runCatching {
            val u = URL(url.trim())
            u.protocol == "https" && u.host.isNotBlank()
        }.getOrDefault(false)
    }

    /** Active provider preset (DeepSeek-Flash US default, OpenAI, Gemini, Qwen, DeepSeek Direct, Custom). */
    var provider: ProviderPreset
        get() = ProviderPreset.byId(prefs.getString("provider_id", null))
        set(v) {
            prefs.edit()
                .putString("provider_id", v.id)
                .putString("base_url", v.defaultBaseUrl)
                .putString("model", v.defaultModel)
                .apply()
        }

    /**
     * Pasted keys sometimes carry invisible characters (line breaks, non-breaking or
     * zero-width spaces). Those aren't allowed in an HTTP header, so keep only the
     * visible ASCII characters an API key can contain. Applied on save and on read.
     */
    var apiKey: String
        get() = clean(prefs.getString("api_key", "") ?: "")
        set(v) = prefs.edit().putString("api_key", clean(v)).apply()

    fun clearApiKey() {
        prefs.edit().remove("api_key").apply()
    }

    var baseUrl: String
        get() {
            val saved = clean(prefs.getString("base_url", null) ?: "")
            // Automatically migrate away from legacy Anthropic defaults on upgrade.
            if (saved.isEmpty() || saved.contains("api.anthropic.com", ignoreCase = true)) {
                return provider.defaultBaseUrl
            }
            return saved
        }
        set(v) = prefs.edit().putString("base_url", clean(v).ifEmpty { provider.defaultBaseUrl }).apply()

    var model: String
        get() {
            val saved = clean(prefs.getString("model", null) ?: "")
            // Automatically migrate away from legacy Claude defaults on upgrade.
            if (saved.isEmpty() || saved.startsWith("claude-", ignoreCase = true)) {
                return provider.defaultModel
            }
            return saved
        }
        set(v) = prefs.edit().putString("model", clean(v).ifEmpty { provider.defaultModel }).apply()

    /** True if the saved key matches the active provider's expected prefix (when known). */
    val apiKeyLooksValid: Boolean
        get() {
            val k = apiKey
            if (k.isEmpty()) return false
            val hint = provider.keyPrefixHint ?: return k.length >= 8
            return k.startsWith(hint)
        }

    /** Optional secondary fallback provider (e.g. OpenAI GPT-4.1 Nano) used on 429/5xx/network failure. */
    var fallbackProvider: ProviderPreset
        get() = ProviderPreset.byId(prefs.getString("fallback_provider_id", ProviderPreset.OPENAI.id))
        set(v) = prefs.edit().putString("fallback_provider_id", v.id).apply()

    var fallbackApiKey: String
        get() = clean(prefs.getString("fallback_api_key", "") ?: "")
        set(v) = prefs.edit().putString("fallback_api_key", clean(v)).apply()

    fun clearFallbackApiKey() {
        prefs.edit().remove("fallback_api_key").apply()
    }

    /** Practice mode: require the tone number (e.g. "ni3"). Off by default. */
    var strictTones: Boolean
        get() = prefs.getBoolean("strict_tones", false)
        set(v) = prefs.edit().putBoolean("strict_tones", v).apply()

    /** Persist copied items into encrypted clipboard history. Off by default for privacy. */
    var saveClipboardHistory: Boolean
        get() = prefs.getBoolean("save_clipboard_history", false)
        set(v) = prefs.edit().putBoolean("save_clipboard_history", v).apply()

    /** Offer to paste a screenshot taken in the last two minutes (needs photo permission). */
    var suggestScreenshots: Boolean
        get() = prefs.getBoolean("suggest_screenshots", false)
        set(v) = prefs.edit().putBoolean("suggest_screenshots", v).apply()

    /** Extract 2FA/OTP codes from notifications on-device and offer one-tap paste (opt-in). */
    var autoCopyCodes: Boolean
        get() = prefs.getBoolean("auto_copy_codes", false)
        set(v) = prefs.edit().putBoolean("auto_copy_codes", v).apply()

    /** Use Google ML Kit on-device EN<->ZH translation offline / as fallback when downloaded. */
    var offlineTranslate: Boolean
        get() = prefs.getBoolean("offline_translate", false)
        set(v) = prefs.edit().putBoolean("offline_translate", v).apply()

    /** When offlineTranslate is on, prefer 30ms local ML Kit before calling the cloud API. */
    var preferOffline: Boolean
        get() = prefs.getBoolean("prefer_offline", false)
        set(v) = prefs.edit().putBoolean("prefer_offline", v).apply()

    /** Fix obvious typos when space is pressed. On by default. */
    var autocorrect: Boolean
        get() = prefs.getBoolean("autocorrect", true)
        set(v) = prefs.edit().putBoolean("autocorrect", v).apply()

    /** Learned word pairs for next-word suggestions ("prev<TAB>next<TAB>count" lines). */
    var nextWordData: String
        get() = prefs.getString("next_words", "") ?: ""
        set(v) = prefs.edit().putString("next_words", v).apply()

    /** Translation tone: casual (default), slang or polite. */
    var tone: com.pinyinkeys.ime.translate.Tone
        get() = prefs.getString("tone", null)?.let { n -> com.pinyinkeys.ime.translate.Tone.entries.firstOrNull { it.name == n } }
            ?: if (prefs.getBoolean("polite", false)) com.pinyinkeys.ime.translate.Tone.Polite else com.pinyinkeys.ime.translate.Tone.Casual
        set(v) = prefs.edit().putString("tone", v.name).apply()

    /** Keyboard theme name (see THEMES), or "System" to follow the phone's dark mode. */
    var theme: String
        get() = when (val saved = prefs.getString("theme", "System") ?: "System") {
            "Jade" -> "Green Shadow"
            else -> saved
        }
        set(v) = prefs.edit().putString("theme", v).apply()

    /** Key height: 1.0 normal, 1.12 tall, 1.25 extra tall. */
    var keyScale: Float
        get() = prefs.getFloat("key_scale", 1f)
        set(v) = prefs.edit().putFloat("key_scale", v).apply()

    /** Vibrate briefly on each key press. On by default. */
    var vibrateKeys: Boolean
        get() = prefs.getBoolean("vibrate_keys", true)
        set(v) = prefs.edit().putBoolean("vibrate_keys", v).apply()

    /** Play the phone's key click on each key press. Off by default. */
    var soundKeys: Boolean
        get() = prefs.getBoolean("sound_keys", false)
        set(v) = prefs.edit().putBoolean("sound_keys", v).apply()

    /** Colour pinyin by tone (1 red, 2 orange, 3 green, 4 blue). On by default. */
    var toneColors: Boolean
        get() = prefs.getBoolean("tone_colors", true)
        set(v) = prefs.edit().putBoolean("tone_colors", v).apply()

    /** Glide typing: slide across letters to type a word. On by default. */
    var glideTyping: Boolean
        get() = prefs.getBoolean("glide_typing", true)
        set(v) = prefs.edit().putBoolean("glide_typing", v).apply()

    /** One-handed keyboard: -1 left, 1 right, 0 off. */
    var oneHanded: Int
        get() = prefs.getInt("one_handed", 0)
        set(v) = prefs.edit().putInt("one_handed", v).apply()

    /** Show the 1-0 number row above the letters. */
    var numberRow: Boolean
        get() = prefs.getBoolean("number_row", true)
        set(v) = prefs.edit().putBoolean("number_row", v).apply()

    /** Recently used emoji, newest first. */
    var recentEmoji: List<String>
        get() = readList("recent_emoji")
        set(v) = writeList("recent_emoji", v)

    /** Clipboard snippets the user pinned. Stored encrypted, only on this phone. */
    var pinnedClips: List<String>
        get() = readList("pinned_clips")
        set(v) = writeList("pinned_clips", v)

    /** Words the user wants kept as typed (never autocorrected). */
    var userWords: List<String>
        get() = readList("user_words")
        set(v) = writeList("user_words", v)

    /** Personal touch bias per letter: "a<TAB>dx<TAB>dy" lines. */
    var touchBias: List<String>
        get() = readList("touch_bias")
        set(v) = writeList("touch_bias", v)

    /** Bumped when the app's "learned" screen edits learned data, so the keyboard reloads it. */
    var learnVersion: Int
        get() = prefs.getInt("learn_version", 0)
        set(v) = prefs.edit().putInt("learn_version", v).apply()

    /** Forget everything the keyboard learned about your typing. */
    fun forgetAllLearning() {
        prefs.edit().remove("learned_fixes").remove("user_words").remove("next_words").remove("touch_bias").remove("preferred_picks").remove("cap_counts")
            .putInt("learn_version", learnVersion + 1).apply()
    }

    /** Clears saved clipboard history and pinned items. */
    fun clearClipboardData(context: Context) {
        prefs.edit().remove("clip_history").remove("pinned_clips").apply()
        runCatching { Clips.dir(context).listFiles()?.forEach { it.delete() } }
    }

    /** Words you write with a capital mid-sentence ("word<TAB>count"; + = capitalised). */
    var capCounts: List<String>
        get() = readList("cap_counts")
        set(v) = writeList("cap_counts", v)

    /** Words you picked instead of what you typed ("typed<TAB>picked"). */
    var preferredPicks: List<String>
        get() = readList("preferred_picks")
        set(v) = writeList("preferred_picks", v)

    /** Typos you've fixed by picking a suggestion ("typo<TAB>fix"). */
    var learnedFixes: List<String>
        get() = readList("learned_fixes")
        set(v) = writeList("learned_fixes", v)

    /** Text saved to clipboard history (newest first). Encrypted, on the phone only. */
    var clipHistory: List<String>
        get() = readList("clip_history")
        set(v) = writeList("clip_history", v)

    private fun readList(key: String): List<String> = runCatching {
        Json.decodeFromString(
            ListSerializer(String.serializer()),
            prefs.getString(key, null) ?: return emptyList(),
        )
    }.getOrDefault(emptyList())

    private fun writeList(key: String, v: List<String>) = prefs.edit().putString(
        key,
        Json.encodeToString(
            ListSerializer(String.serializer()), v,
        ),
    ).apply()

    /**
     * Resolves the active [TranslationService]: cloud primary + optional fallback cloud +
     * optional ML Kit on-device offline engine (or offline-first when [preferOffline] is set).
     * Returns null when neither an API key nor a downloaded offline pack is active.
     */
    fun translationService(): TranslationService? {
        val offlineReady = offlineTranslate && MlKitTranslationService.isModelReady()
        val offlineSvc: TranslationService? = if (offlineReady) MlKitTranslationService() else null

        val primaryKey = apiKey
        val cloudPrimary: TranslationService? = if (primaryKey.isNotEmpty()) {
            val p = provider
            OpenAiCompatibleTranslationService(
                apiKey = primaryKey,
                baseUrl = baseUrl,
                model = model,
                supportsStrictJsonSchema = p.supportsStrictJsonSchema,
                sendReasoningEffortNone = p.sendReasoningEffortNone,
            )
        } else null

        val fbKey = fallbackApiKey
        val cloudFallback: TranslationService? = if (fbKey.isNotEmpty()) {
            val fb = fallbackProvider
            OpenAiCompatibleTranslationService(
                apiKey = fbKey,
                baseUrl = fb.defaultBaseUrl,
                model = fb.defaultModel,
                supportsStrictJsonSchema = fb.supportsStrictJsonSchema,
                sendReasoningEffortNone = fb.sendReasoningEffortNone,
            )
        } else null

        val cloudChain: TranslationService? = when {
            cloudPrimary != null && cloudFallback != null -> FallbackTranslationService(cloudPrimary, cloudFallback)
            cloudPrimary != null -> cloudPrimary
            else -> null
        }

        return when {
            offlineSvc != null && preferOffline ->
                if (cloudChain != null) FallbackTranslationService(offlineSvc, cloudChain) else offlineSvc
            cloudChain != null && offlineSvc != null -> FallbackTranslationService(cloudChain, offlineSvc)
            cloudChain != null -> cloudChain
            else -> offlineSvc
        }
    }

    private fun clean(v: String) = v.filter { it in '!'..'~' }
}
