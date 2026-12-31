package com.pinyinkeys.ime

import android.content.Intent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Emoji panel, clipboard history, Paste button and screenshots.
// Part of PinyinKeysService, split out to keep files short: these are "extension
// functions", written outside the class but called as if they were inside it
// (they use the service's state, which lives in PinyinKeysService.kt).

internal fun PinyinKeysService.typeEmoji(e: String) = typeEmojiBurst(e, 1)

/**
 * Inserts [count] copies of emoji [e] in a single InputConnection commit with zero
 * blocking getCursorCapsMode() IPC round trips, keeping heavy chat apps lag-free
 * even on 500-emoji bursts.
 */
internal fun PinyinKeysService.typeEmojiBurst(e: String, count: Int) {
    val n = count.coerceIn(1, MAX_EMOJI_BURST)
    val payload = if (n == 1) e else e.repeat(n)
    showPasteChip.value = false
    if (rawKeyField) { sendRaw(payload); return }
    if (practiceTyped(e)) return
    val ic = currentInputConnection ?: return
    val isChinese = chinese.value && !sensitiveField.value
    if (!isChinese) clearAssist()
    if (isChinese) {
        if (composing.value.isNotEmpty()) commitFirstCandidate()
        ic.commitText(payload, 1)
        refreshGuided()
    } else {
        glided = null
        autoSpaced = false
        lastAutocorrect = null
        suggestJob?.cancel()
        if (currentWord.isNotEmpty()) finishWord(ic, autocorrectOnly = false)
        prevNonWord = null
        suggestions.value = emptyList()
        ic.commitText(payload, 1)
    }
    if (recentEmoji.value.firstOrNull() == e) return
    val updated = (listOf(e) + (recentEmoji.value - e)).take(32)
    recentEmoji.value = updated
    lifecycleScope.launch(Dispatchers.IO) { Settings(this@typeEmojiBurst).recentEmoji = updated }
}

/**
 * Reads the current clipboard text. Only called when the user opens the clipboard
 * panel or taps Explain (explicit actions). Available in every field so passwords,
 * API keys, and OTP codes can always be pasted.
 */
internal fun PinyinKeysService.readClipboard(): String? {
    val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(this)?.toString()?.takeIf { it.isNotBlank() }
}

internal fun PinyinKeysService.pasteText(text: String) {
    if (composing.value.isNotEmpty()) commitFirstCandidate()
    clearAssist()
    markOwnEdit()
    if (rawKeyField) sendRaw(text) // terminals take key presses
    else currentInputConnection?.commitText(text, 1)
    showPasteChip.value = false
    currentWord = ""
    suggestions.value = emptyList()
    updateAutoCaps()
}

/** Pastes a history entry: text directly, an image through the app's image support. */
internal fun PinyinKeysService.pasteEntry(entry: String) {
    showPasteChip.value = false
    val file = Clips.imageFile(this, entry)
    if (file == null) { pasteText(entry); return }
    if (!file.exists()) { toast("That image is no longer available."); return }
    val info = currentInputEditorInfo ?: return
    val accepted = androidx.core.view.inputmethod.EditorInfoCompat.getContentMimeTypes(info)
    if (accepted.none { android.content.ClipDescription.compareMimeTypes("image/png", it) }) {
        toast("This app doesn't accept pasted images.")
        return
    }
    val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.clips", file)
    // Explicitly grant temporary read permission to the receiving app before commitContent,
    // so apps that open the URI asynchronously (WebViews, Compose ReceiveContent, etc.)
    // don't fail with SecurityException ("Couldn't load the selected attachment").
    val targetPkg = info.packageName
    if (!targetPkg.isNullOrBlank()) {
        runCatching { grantUriPermission(targetPkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }
    val content = androidx.core.view.inputmethod.InputContentInfoCompat(
        uri, android.content.ClipDescription("image", arrayOf("image/png")), null,
    )
    val ok = androidx.core.view.inputmethod.InputConnectionCompat.commitContent(
        currentInputConnection ?: return, info, content,
        androidx.core.view.inputmethod.InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null,
    )
    if (!ok) toast("This app couldn't attach that image.")
}

/** Is the current clip marked sensitive (passwords / OTPs)? Android 13+ sets this flag. */
internal fun PinyinKeysService.isSensitiveClip(desc: android.content.ClipDescription): Boolean =
    desc.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true

/**
 * A new copy happened: offer it briefly with the Paste chip (in memory only by default).
 * Sensitive clips (e.g. copied API keys or passwords) are still offered in memory with a
 * masked preview ("Copied secret") and NEVER persisted to disk history.
 */
internal fun PinyinKeysService.onClipChanged() {
    val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return
    val desc = cm.primaryClipDescription ?: return
    val sensitive = isSensitiveClip(desc)
    lastSeenClipTime = desc.timestamp
    val clip = cm.primaryClip ?: return
    if (clip.itemCount == 0) return
    val item = clip.getItemAt(0)
    // Immediately clear any older pending screenshot so a fresh text copy is never hijacked.
    pendingScreenshot.value = null
    lifecycleScope.launch {
        val saveHistory = !sensitive && withContext(Dispatchers.IO) { Settings(this@onClipChanged).saveClipboardHistory }
        val entry = withContext(Dispatchers.IO) {
            val uri = item.uri
            if (uri != null && (0 until desc.mimeTypeCount).any { desc.getMimeType(it).startsWith("image/") }) {
                saveImage(uri)
            } else {
                item.coerceToText(this@onClipChanged)?.toString()
                    ?.takeIf { it.isNotBlank() && it.length <= 5000 }
            }
        } ?: return@launch
        latestClip.value = entry
        latestClipSensitive.value = sensitive
        pendingScreenshot.value = null
        if (saveHistory) updateHistory(listOf(entry) + clipHistory.value)
        showPasteChip.value = true
    }
}

/** Copies a clipboard image into private storage, downsampled so large images don't blow up RAM. */
internal fun PinyinKeysService.saveImage(uri: android.net.Uri): String? = runCatching {
    val name = "clip_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(6)}.png"
    val out = java.io.File(Clips.dir(this), name)
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
        ?: return null
    try {
        out.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) }
    } finally {
        bitmap.recycle()
    }
    Clips.imageEntry(name)
}.getOrNull()

/** On keyboard open: catch a copy made while the keyboard wasn't running. */
internal fun PinyinKeysService.checkRecentCopy() {
    showPasteChip.value = false
    val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return
    val desc = cm.primaryClipDescription ?: return
    if (System.currentTimeMillis() - desc.timestamp >= 60_000) return
    when {
        // A copy made while the keyboard wasn't running: load and offer it.
        desc.timestamp != lastSeenClipTime -> onClipChanged()
        // Seen before but not pasted yet (e.g. switched apps): offer it again.
        desc.timestamp != pastedClipTime && latestClip.value != null -> {
            pendingScreenshot.value = null
            showPasteChip.value = true
        }
    }
}

internal fun PinyinKeysService.pasteFromChip() {
    showPasteChip.value = false
    val shot = pendingScreenshot.value
    pastedClipTime = lastSeenClipTime
    if (shot != null) {
        pendingScreenshot.value = null
        pastedScreenshot = shot
        // Copy the screenshot now (the user asked to paste it); persist in history only if opted in.
        lifecycleScope.launch {
            val saveHistory = withContext(Dispatchers.IO) { Settings(this@pasteFromChip).saveClipboardHistory }
            val entry = withContext(Dispatchers.IO) { saveImage(shot) }
            if (entry == null) { toast("Couldn't read that screenshot."); return@launch }
            if (saveHistory) updateHistory(listOf(entry) + clipHistory.value)
            pasteEntry(entry)
        }
        return
    }
    latestClip.value?.let(this::pasteEntry)
}

/** Pastes the active notification OTP code and clears it immediately from memory. */
internal fun PinyinKeysService.pasteOtpCode(code: String) {
    OtpStore.clear()
    // Mark current clipboard as already pasted if the listener also copied it.
    pastedClipTime = lastSeenClipTime
    showPasteChip.value = false
    pasteText(code)
}

/** If enabled, offer a screenshot taken in the last two minutes (each one only once). */
internal fun PinyinKeysService.checkRecentScreenshot() {
    lifecycleScope.launch {
        val uri = withContext(Dispatchers.IO) {
            if (!Settings(this@checkRecentScreenshot).suggestScreenshots) null
            else Screenshots.recent(this@checkRecentScreenshot)
        } ?: return@launch
        // Offered until pasted; never hijack a newer text/clipboard copy already on the bar!
        if (uri == pastedScreenshot) return@launch
        if (showPasteChip.value && pendingScreenshot.value == null) return@launch
        offeredScreenshot = uri
        pendingScreenshot.value = uri
        showPasteChip.value = true
    }
}

internal fun PinyinKeysService.updateHistory(list: List<String>) {
    val updated = list.distinct().take(Clips.MAX_HISTORY)
    val dropped = clipHistory.value - updated.toSet() - pinnedClips.value.toSet()
    clipHistory.value = updated
    lifecycleScope.launch(Dispatchers.IO) {
        // Delete image files that dropped out of the history and aren't pinned, off the UI thread.
        dropped.mapNotNull { Clips.imageFile(this@updateHistory, it) }.forEach { it.delete() }
        Settings(this@updateHistory).clipHistory = updated
    }
}

internal fun PinyinKeysService.updatePinned(list: List<String>) {
    val updated = list.distinct().take(50)
    pinnedClips.value = updated
    lifecycleScope.launch(Dispatchers.IO) { Settings(this@updatePinned).pinnedClips = updated }
}
