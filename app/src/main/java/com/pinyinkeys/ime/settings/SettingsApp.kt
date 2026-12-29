package com.pinyinkeys.ime.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings as SystemSettings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pinyinkeys.ime.OtpStore
import com.pinyinkeys.ime.Screenshots
import com.pinyinkeys.ime.Settings
import com.pinyinkeys.ime.THEMES
import com.pinyinkeys.ime.translate.MlKitTranslationService
import com.pinyinkeys.ime.translate.ProviderPreset
import com.pinyinkeys.ime.ui.Haptics
import com.pinyinkeys.ime.ui.InsetDivider
import com.pinyinkeys.ime.ui.LocalAppTokens
import com.pinyinkeys.ime.ui.PageHeader
import com.pinyinkeys.ime.ui.SectionLabel
import com.pinyinkeys.ime.ui.SurfaceCard

/** The pages of the settings app. MENU is the main list. */
enum class Page(val title: String) {
    MENU("Pinyin Keys"), SETUP("Setup"), TRANSLATION("Translation"), TYPING("Typing"),
    LOOK("Look"), CLIPBOARD("Clipboard"), PRACTICE("Practice"), LEARNED("What I've learned"),
}

/**
 * Whole settings app. Keeps a remembered `page` with smooth 180ms transitions,
 * strict 4dp spacing, centered 600dp reading width, and safe-area insets.
 */
@Composable
fun SettingsApp(activity: ComponentActivity, settings: Settings, enabled: Boolean, selected: Boolean) {
    var page by rememberSaveable { mutableStateOf(Page.MENU) }
    BackHandler(enabled = page != Page.MENU) { page = Page.MENU }

    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            PageHeader(
                title = page.title,
                onBack = if (page != Page.MENU) { { page = Page.MENU } } else null,
            )
            AnimatedContent(
                targetState = page,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                label = "settingsPage",
                modifier = Modifier.weight(1f),
            ) { current ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    when (current) {
                        Page.MENU -> MenuPage(activity, settings, enabled, selected) { page = it }
                        Page.SETUP -> SetupStepsCard(activity, enabled, selected)
                        Page.TRANSLATION -> TranslationPage(settings)
                        Page.TYPING -> TypingPage(settings)
                        Page.LOOK -> LookPage(settings)
                        Page.CLIPBOARD -> ClipboardPage(activity, settings)
                        Page.PRACTICE -> PracticePage(settings)
                        Page.LEARNED -> LearnedPage(settings)
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuPage(
    activity: ComponentActivity,
    settings: Settings,
    enabled: Boolean,
    selected: Boolean,
    open: (Page) -> Unit,
) {
    val tokens = LocalAppTokens.current
    if (!(enabled && selected)) {
        SetupStepsCard(activity, enabled, selected)
    }

    val providerName = settings.provider.displayName
    val keyMissing = settings.apiKey.isEmpty()
    val keySummary = when {
        keyMissing -> "$providerName · No API key"
        settings.apiKeyLooksValid -> "$providerName · Key saved"
        else -> "$providerName · Key saved (check format)"
    }
    val typing = listOfNotNull(
        if (settings.autocorrect) "Autocorrect" else "Autocorrect off",
        if (settings.glideTyping) "Glide" else null,
        keyHeightName(settings.keyScale) + " keys",
    ).joinToString(" · ")
    val look = settings.theme + if (settings.toneColors) " · Tone colours" else ""
    val learnedCount = settings.userWords.size + settings.learnedFixes.size + settings.preferredPicks.size
    val learnedSummary = if (learnedCount == 1) "1 word or fix" else "$learnedCount words and fixes"
    val clipSummary = listOfNotNull(
        if (settings.saveClipboardHistory) "History on" else "History off",
        if (settings.suggestScreenshots) "Screenshots on" else null,
        if (settings.autoCopyCodes && OtpStore.hasPermission(activity)) "Codes on" else null,
    ).joinToString(" · ")

    Column {
        SectionLabel("AI & Learning")
        SurfaceCard {
            MenuRow("Translation", keySummary, attention = keyMissing) { open(Page.TRANSLATION) }
            InsetDivider()
            MenuRow("Practice", if (settings.strictTones) "Tone numbers required" else "Tone numbers optional") {
                open(Page.PRACTICE)
            }
            InsetDivider()
            MenuRow("Saved sentences", "Bookmarked study list") {
                activity.startActivity(Intent(activity, com.pinyinkeys.ime.saved.SavedActivity::class.java))
            }
        }
    }

    Column {
        SectionLabel("Keyboard")
        SurfaceCard {
            MenuRow("Typing", typing) { open(Page.TYPING) }
            InsetDivider()
            MenuRow("Look", look) { open(Page.LOOK) }
            InsetDivider()
            MenuRow("Clipboard", clipSummary) { open(Page.CLIPBOARD) }
            InsetDivider()
            MenuRow("What I've learned", learnedSummary) { open(Page.LEARNED) }
            if (enabled && selected) {
                InsetDivider()
                MenuRow("Setup", "Active keyboard") { open(Page.SETUP) }
            }
        }
    }

    Text(
        "Text is sent to your translation API only when you tap Translate or Explain.",
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = tokens.textSecondary,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun MenuRow(
    title: String,
    summary: String,
    attention: Boolean = false,
    onClick: () -> Unit,
) {
    val tokens = LocalAppTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
            Text(
                summary,
                fontSize = 13.sp,
                color = if (attention) tokens.accent else tokens.textSecondary,
            )
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = tokens.textSecondary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun SetupStepsCard(activity: ComponentActivity, enabled: Boolean, selected: Boolean) {
    val tokens = LocalAppTokens.current
    Column {
        SectionLabel("Setup")
        SurfaceCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SetupStepRow(
                    step = "1. Turn on Pinyin Keys in Android settings",
                    done = enabled,
                    buttonText = "Open keyboard settings",
                ) {
                    activity.startActivity(Intent(SystemSettings.ACTION_INPUT_METHOD_SETTINGS))
                }
                InsetDivider(startIndentDp = 0)
                SetupStepRow(
                    step = "2. Select Pinyin Keys as your keyboard",
                    done = selected,
                    buttonText = "Pick keyboard",
                ) {
                    val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.showInputMethodPicker()
                }
            }
        }
    }
}

@Composable
private fun SetupStepRow(step: String, done: Boolean, buttonText: String, onClick: () -> Unit) {
    val tokens = LocalAppTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(step, fontSize = 15.sp, color = tokens.textPrimary, modifier = Modifier.weight(1f))
            if (done) {
                Icon(
                    Icons.Outlined.CheckCircle,
                    contentDescription = "Done",
                    tint = tokens.success,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (done) {
            OutlinedButton(
                onClick = onClick,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.heightIn(min = 44.dp),
            ) { Text(buttonText) }
        } else {
            Button(
                onClick = onClick,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.heightIn(min = 44.dp),
            ) { Text(buttonText) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TranslationPage(settings: Settings) {
    val tokens = LocalAppTokens.current
    val view = LocalView.current
    var selectedProvider by remember { mutableStateOf(settings.provider) }
    var key by remember { mutableStateOf("") }
    var hasKey by remember { mutableStateOf(settings.apiKey.isNotEmpty()) }
    var baseUrl by remember { mutableStateOf(settings.baseUrl) }
    var model by remember { mutableStateOf(settings.model) }
    var fallbackProvider by remember { mutableStateOf(settings.fallbackProvider) }
    var fallbackKey by remember { mutableStateOf("") }
    var hasFallbackKey by remember { mutableStateOf(settings.fallbackApiKey.isNotEmpty()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var urlError by remember { mutableStateOf<String?>(null) }
    var advanced by remember { mutableStateOf(false) }
    var offlineOn by remember { mutableStateOf(settings.offlineTranslate) }
    var preferOffline by remember { mutableStateOf(settings.preferOffline) }
    var offlineReady by remember { mutableStateOf(false) }
    var offlineBusy by remember { mutableStateOf(false) }
    var offlineMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        offlineReady = withContext(Dispatchers.IO) { MlKitTranslationService.isModelReady(forceRefresh = true) }
    }

    Column {
        SectionLabel("Provider")
        SurfaceCard {
            ProviderPreset.entries.forEachIndexed { idx, preset ->
                if (idx > 0) InsetDivider()
                val onPick = {
                    Haptics.selection(view)
                    selectedProvider = preset
                    baseUrl = preset.defaultBaseUrl
                    model = preset.defaultModel
                    statusMessage = null
                    urlError = null
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable(onClick = onPick)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selectedProvider == preset, onClick = onPick)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(preset.displayName, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
                        Text(preset.defaultModel, fontSize = 12.sp, color = tokens.textSecondary)
                    }
                }
            }
        }
    }

    Column {
        SectionLabel("API Key")
        SurfaceCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val prefixHint = selectedProvider.keyPrefixHint
                val statusText = when {
                    !hasKey -> "Not set · Offline phrasebook still works"
                    settings.apiKeyLooksValid || prefixHint == null -> "Key saved on device"
                    else -> "Key saved · Expected prefix $prefixHint"
                }
                Text(
                    statusText,
                    fontSize = 13.sp,
                    color = if (hasKey && (settings.apiKeyLooksValid || prefixHint == null)) tokens.success else tokens.textSecondary,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it; statusMessage = null },
                    label = { Text(if (hasKey) "Replace API key" else "API key") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    Column {
        SectionLabel("Offline Pack (On-Device)")
        SurfaceCard {
            SwitchRow(
                "Offline translation fallback",
                if (offlineReady) "Ready on device (~20–50ms, works with no signal or API key)."
                else "Downloads a ~35 MB on-device EN↔ZH pack (Google ML Kit).",
                offlineOn,
            ) { on ->
                offlineOn = on
                settings.offlineTranslate = on
                offlineMsg = null
                if (on && !offlineReady && !offlineBusy) {
                    offlineBusy = true
                    offlineMsg = "Downloading offline pack (~35 MB)…"
                    scope.launch {
                        val res = withContext(Dispatchers.IO) { MlKitTranslationService.downloadModel() }
                        offlineBusy = false
                        if (res.isSuccess) {
                            offlineReady = true
                            offlineMsg = "Offline pack ready."
                        } else {
                            offlineOn = false
                            settings.offlineTranslate = false
                            offlineMsg = "Download failed. Check internet connection."
                        }
                    }
                }
            }
            if (offlineOn && offlineReady) {
                InsetDivider()
                SwitchRow(
                    "Prefer offline first",
                    "Use instant on-device translation before calling the cloud API.",
                    preferOffline,
                ) { on ->
                    preferOffline = on
                    settings.preferOffline = on
                }
            }
            if (offlineReady && !offlineBusy) {
                InsetDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            Haptics.selection(view)
                            offlineBusy = true
                            scope.launch {
                                withContext(Dispatchers.IO) { MlKitTranslationService.deleteModel() }
                                offlineBusy = false
                                offlineReady = false
                                offlineOn = false
                                preferOffline = false
                                settings.offlineTranslate = false
                                settings.preferOffline = false
                                offlineMsg = "Offline pack removed."
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("Remove offline pack") }
                }
            }
            offlineMsg?.let { msg ->
                Text(
                    msg,
                    fontSize = 13.sp,
                    color = if (offlineReady) tokens.success else tokens.textSecondary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }
        }
    }

    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { Haptics.selection(view); advanced = !advanced }
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Advanced & fallback",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = tokens.accent,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (advanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = tokens.accent,
            )
        }
        if (advanced) {
            SurfaceCard(Modifier.padding(top = 8.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it; statusMessage = null; urlError = null },
                        label = { Text("Base URL (https://)") },
                        isError = urlError != null,
                        supportingText = urlError?.let { msg -> { Text(msg) } },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it; statusMessage = null },
                        label = { Text("Model") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    InsetDivider(startIndentDp = 0)
                    Text("Fallback provider", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
                    Text(
                        if (hasFallbackKey) "Active fallback: ${fallbackProvider.displayName}"
                        else "Used automatically if primary is busy or unreachable.",
                        fontSize = 12.sp,
                        color = tokens.textSecondary,
                    )
                    val fallbackOptions = listOf(ProviderPreset.OPENAI, ProviderPreset.GEMINI, ProviderPreset.DEEPSEEK_US)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        fallbackOptions.forEachIndexed { i, p ->
                            SegmentedButton(
                                selected = fallbackProvider == p,
                                onClick = { Haptics.selection(view); fallbackProvider = p; statusMessage = null },
                                shape = SegmentedButtonDefaults.itemShape(index = i, count = fallbackOptions.size),
                            ) {
                                Text(
                                    when (p) {
                                        ProviderPreset.OPENAI -> "OpenAI"
                                        ProviderPreset.GEMINI -> "Gemini"
                                        else -> "DeepSeek"
                                    },
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = fallbackKey,
                        onValueChange = { fallbackKey = it; statusMessage = null },
                        label = { Text(if (hasFallbackKey) "Replace fallback key" else "Fallback API key (optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (hasFallbackKey) {
                        OutlinedButton(
                            onClick = {
                                Haptics.selection(view)
                                settings.clearFallbackApiKey()
                                fallbackKey = ""
                                hasFallbackKey = false
                                statusMessage = "Fallback key cleared."
                            },
                            shape = RoundedCornerShape(10.dp),
                        ) { Text("Clear fallback key") }
                    }
                }
            }
        }
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = {
                val trimmedUrl = baseUrl.trim().ifEmpty { selectedProvider.defaultBaseUrl }
                if (!Settings.isValidHttpsUrl(trimmedUrl)) {
                    Haptics.warning(view)
                    urlError = "Must start with https://"
                    return@Button
                }
                Haptics.confirm(view)
                settings.provider = selectedProvider
                settings.baseUrl = trimmedUrl
                settings.model = model
                if (key.isNotBlank()) settings.apiKey = key
                settings.fallbackProvider = fallbackProvider
                if (fallbackKey.isNotBlank()) settings.fallbackApiKey = fallbackKey
                key = ""
                fallbackKey = ""
                hasKey = settings.apiKey.isNotEmpty()
                hasFallbackKey = settings.fallbackApiKey.isNotEmpty()
                baseUrl = settings.baseUrl
                model = settings.model
                statusMessage = "Saved."
            },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) { Text("Save") }
        if (hasKey) {
            OutlinedButton(
                onClick = {
                    Haptics.selection(view)
                    settings.clearApiKey()
                    key = ""
                    hasKey = false
                    statusMessage = "API key cleared."
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Clear key") }
        }
    }
    statusMessage?.let {
        Text(it, fontSize = 13.sp, color = tokens.success, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

/** A flat switch row with strict 4dp rhythm, 48dp+ touch target, and tactile haptic feedback. */
@Composable
fun SwitchRow(label: String, help: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val tokens = LocalAppTokens.current
    val view = LocalView.current
    val toggle = { next: Boolean ->
        Haptics.selection(view)
        onChange(next)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable { toggle(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
            if (help != null) {
                Text(help, fontSize = 13.sp, lineHeight = 18.sp, color = tokens.textSecondary)
            }
        }
        Switch(checked = checked, onCheckedChange = toggle)
    }
}

private val KEY_HEIGHTS = listOf(1f to "Normal", 1.12f to "Tall", 1.25f to "Extra tall")
private fun keyHeightName(scale: Float) =
    KEY_HEIGHTS.minByOrNull { kotlin.math.abs(it.first - scale) }?.second ?: "Normal"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TypingPage(settings: Settings) {
    val view = LocalView.current
    Column {
        SectionLabel("Input")
        SurfaceCard {
            var autoFix by remember { mutableStateOf(settings.autocorrect) }
            SwitchRow("Autocorrect", "Backspace right after a fix restores what you typed.", autoFix) {
                autoFix = it; settings.autocorrect = it
            }
            InsetDivider()
            var numRow by remember { mutableStateOf(settings.numberRow) }
            SwitchRow("Number row", "Show 1–0 above letters.", numRow) { numRow = it; settings.numberRow = it }
            InsetDivider()
            var glideT by remember { mutableStateOf(settings.glideTyping) }
            SwitchRow("Glide typing", "Slide across letters to type a word.", glideT) { glideT = it; settings.glideTyping = it }
        }
    }

    Column {
        SectionLabel("Feedback")
        SurfaceCard {
            var vib by remember { mutableStateOf(settings.vibrateKeys) }
            SwitchRow("Vibrate", null, vib) { vib = it; settings.vibrateKeys = it }
            InsetDivider()
            var snd by remember { mutableStateOf(settings.soundKeys) }
            SwitchRow("Sound", null, snd) { snd = it; settings.soundKeys = it }
        }
    }

    Column {
        SectionLabel("Key height")
        var scale by remember { mutableStateOf(settings.keyScale) }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            KEY_HEIGHTS.forEachIndexed { i, (v, name) ->
                SegmentedButton(
                    selected = scale == v,
                    onClick = { Haptics.selection(view); scale = v; settings.keyScale = v },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = KEY_HEIGHTS.size),
                ) { Text(name) }
            }
        }
    }
}

@Composable
private fun LookPage(settings: Settings) {
    val tokens = LocalAppTokens.current
    val view = LocalView.current
    Column {
        SectionLabel("Theme")
        var theme by remember { mutableStateOf(settings.theme) }
        val systemPreview = if (isSystemInDarkTheme()) THEMES["Dark"] else THEMES["Light"]
        val names = listOf("System") + THEMES.keys
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            names.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { name ->
                        ThemeTile(
                            name = name,
                            colors = THEMES[name] ?: systemPreview,
                            selected = theme == name,
                            modifier = Modifier.weight(1f),
                        ) {
                            Haptics.selection(view)
                            theme = name
                            settings.theme = name
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }

    Column {
        SectionLabel("Pinyin")
        SurfaceCard {
            var toneCol by remember { mutableStateOf(settings.toneColors) }
            SwitchRow("Colour pinyin by tone", "1 red · 2 orange · 3 green · 4 blue", toneCol) {
                toneCol = it; settings.toneColors = it
            }
        }
    }
}

@Composable
private fun ThemeTile(
    name: String,
    colors: com.pinyinkeys.ime.KbColors?,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val tokens = LocalAppTokens.current
    val outline = if (selected) tokens.accent else tokens.hairline
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(tokens.surface)
            .border(if (selected) 2.dp else 0.5.dp, outline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (colors != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.background)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(colors.key to "A", colors.key to "B", colors.functionKey to "⏎").forEach { (bg, label) ->
                    Box(
                        Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(6.dp)).background(bg),
                        contentAlignment = Alignment.Center,
                    ) { Text(label, color = colors.label, fontSize = 12.sp) }
                }
            }
        }
        Text(
            name,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) tokens.accent else tokens.textPrimary,
        )
    }
}

@Composable
private fun ClipboardPage(activity: ComponentActivity, settings: Settings) {
    val tokens = LocalAppTokens.current
    val view = LocalView.current
    var saveHistory by remember { mutableStateOf(settings.saveClipboardHistory) }
    var cleared by remember { mutableStateOf(false) }

    Column {
        SectionLabel("Privacy & Paste")
        SurfaceCard {
            SwitchRow(
                "Save clipboard history",
                "Store recent copies encrypted on this phone. Off keeps Paste temporary in memory.",
                saveHistory,
            ) { on ->
                saveHistory = on
                settings.saveClipboardHistory = on
                cleared = false
            }
            InsetDivider()
            var shots by remember {
                mutableStateOf(settings.suggestScreenshots && Screenshots.hasPermission(activity))
            }
            val askPhotos = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                settings.suggestScreenshots = granted
                shots = granted
            }
            SwitchRow(
                "Suggest new screenshots",
                if (Screenshots.hasLimitedAccessOnly(activity))
                    "Allow all photos in Android settings to detect new screenshots."
                else "Checks screenshots from the last two minutes.",
                shots,
            ) { on ->
                if (!on) { settings.suggestScreenshots = false; shots = false }
                else if (Screenshots.hasPermission(activity)) { settings.suggestScreenshots = true; shots = true }
                else askPhotos.launch(Screenshots.permission)
            }
            InsetDivider()
            var hasNotifAccess by remember { mutableStateOf(OtpStore.hasPermission(activity)) }
            var autoCodes by remember { mutableStateOf(settings.autoCopyCodes && hasNotifAccess) }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val obs = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        val granted = OtpStore.hasPermission(activity)
                        hasNotifAccess = granted
                        autoCodes = settings.autoCopyCodes && granted
                    }
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }
            SwitchRow(
                "Auto-copy codes from notifications",
                if (!hasNotifAccess && settings.autoCopyCodes)
                    "Enable Pinyin Keys in Android Notification Access to activate."
                else "Detects 2FA verification codes on-device and offers a one-tap paste chip.",
                autoCodes,
            ) { on ->
                if (!on) {
                    settings.autoCopyCodes = false
                    autoCodes = false
                    OtpStore.clear()
                } else {
                    settings.autoCopyCodes = true
                    if (OtpStore.hasPermission(activity)) {
                        hasNotifAccess = true
                        autoCodes = true
                    } else {
                        runCatching {
                            activity.startActivity(Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    }
                }
            }
        }
    }

    OutlinedButton(
        onClick = {
            Haptics.selection(view)
            settings.clearClipboardData(activity)
            cleared = true
        },
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.heightIn(min = 48.dp),
    ) { Text("Clear saved clipboard & pinned items") }
    if (cleared) Text("Cleared.", fontSize = 13.sp, color = tokens.success, modifier = Modifier.padding(horizontal = 4.dp))
}

@Composable
private fun PracticePage(settings: Settings) {
    Column {
        SectionLabel("Matching")
        SurfaceCard {
            var strict by remember { mutableStateOf(settings.strictTones) }
            SwitchRow("Require tone numbers", "Example: ni3 hao3", strict) {
                strict = it; settings.strictTones = it
            }
        }
    }
}
