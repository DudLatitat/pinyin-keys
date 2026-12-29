package com.pinyinkeys.ime

import android.app.Notification
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.provider.Settings as SystemSettings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.mutableStateOf
import java.util.concurrent.Executors

/**
 * In-memory holder for the newest verification code extracted from a notification.
 * Never persisted to disk and never logged; expires automatically after 2 minutes.
 */
object OtpStore {
    data class Entry(val code: String, val receivedAtMs: Long)

    private const val TTL_MS = 120_000L
    private val mainHandler = Handler(Looper.getMainLooper())
    val current = mutableStateOf<Entry?>(null)

    fun publish(code: String) {
        val entry = Entry(code, System.currentTimeMillis())
        if (Looper.myLooper() == Looper.getMainLooper()) current.value = entry
        else mainHandler.post { current.value = entry }
    }

    /** Returns the active non-expired code, or null (clearing expired entries). */
    fun activeCode(nowMs: Long = System.currentTimeMillis()): String? {
        val e = current.value ?: return null
        if (nowMs - e.receivedAtMs > TTL_MS) {
            if (Looper.myLooper() == Looper.getMainLooper()) current.value = null
            else mainHandler.post { if (current.value === e) current.value = null }
            return null
        }
        return e.code
    }

    fun clear() {
        if (Looper.myLooper() == Looper.getMainLooper()) current.value = null
        else mainHandler.post { current.value = null }
    }

    /** True when the user has enabled Notification Access for Pinyin Keys in Android settings. */
    fun hasPermission(context: Context): Boolean {
        val enabled = SystemSettings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ) ?: return false
        return enabled.split(':').any { it.startsWith("${context.packageName}/") }
    }
}

/**
 * Optional, opt-in NotificationListenerService that extracts 2FA / verification codes
 * locally on-device, exposes a 2-minute one-tap Paste chip in Pinyin Keys, and copies the
 * code to the clipboard marked IS_SENSITIVE (Android 13+).
 */
class OtpNotificationListener : NotificationListenerService() {
    private val worker = Executors.newSingleThreadExecutor()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName == packageName) return
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
        val code = OtpExtractor.extract(title, text, bigText, subText) ?: return

        worker.execute {
            if (!runCatching { Settings(applicationContext).autoCopyCodes }.getOrDefault(false)) return@execute
            OtpStore.publish(code)
            copySensitiveCode(code)
        }
    }

    private fun copySensitiveCode(code: String) {
        runCatching {
            val cm = getSystemService(ClipboardManager::class.java) ?: return
            val clip = ClipData.newPlainText("Verification code", code)
            if (Build.VERSION.SDK_INT >= 33) {
                clip.description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            cm.setPrimaryClip(clip)
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
