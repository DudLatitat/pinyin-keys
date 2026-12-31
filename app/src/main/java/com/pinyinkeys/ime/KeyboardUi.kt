package com.pinyinkeys.ime

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.KeyboardReturn
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ContentPasteGo
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.KeyboardCapslock
import androidx.compose.material.icons.outlined.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.outlined.KeyboardDoubleArrowRight
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import com.pinyinkeys.ime.translate.Sentence
import com.pinyinkeys.ime.translate.SentenceDetails
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val NUMBER_ROW = "1234567890"
private val LETTER_ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
private val SYMBOL_PAGES = listOf(
    listOf("+×÷=/_<>[]", "!@#\$%^&*()", "-'\":;,?"),
    listOf("`~\\|{}€£¥•", "°©®™✓¶§·…¡", "«»¿‰¤¢♪"),
)

/**
 * Semantic keyboard palette: matte layered neutrals, sculpted key surfaces, and a
 * single restrained signature accent for active states and primary CTAs.
 */
data class KbColors(
    val background: Color,
    val toolbar: Color,
    val key: Color,
    val functionKey: Color,
    val pressed: Color,
    val label: Color,
    val accent: Color,
    /** Dark theme? (decides the colors used for text on cards). */
    val dark: Boolean = true,
) {
    /** Crisp 0.5dp hairline divider & card stroke. */
    val hairline: Color get() = label.copy(alpha = if (dark) 0.10f else 0.12f)
    /** Subtle keycap rim highlight for tactile depth. */
    val keyRim: Color get() = label.copy(alpha = if (dark) 0.07f else 0.08f)
    /** 1dp bottom shadow lip beneath each sculpted keycap. */
    val keyLip: Color get() = if (dark) Color.Black.copy(alpha = 0.44f) else Color(0xFF0F172A).copy(alpha = 0.17f)
    /** Distinct card surface for Assist / Practice / Clipboard cards. */
    val card: Color get() = if (dark) toolbar else Color(0xFFFFFFFF)
    /** Soft translucent accent tint for active chips, shift-on, and selected tiles. */
    val accentMuted: Color get() = accent.copy(alpha = if (dark) 0.18f else 0.14f)
}

private val DarkKb = KbColors(
    background = Color(0xFF0F1115), toolbar = Color(0xFF161920), key = Color(0xFF2B2F38),
    functionKey = Color(0xFF1E222A), pressed = Color(0xFF3E4452), label = Color(0xFFF2F4F8),
    accent = Color(0xFF7FA6FF),
)
private val LightKb = KbColors(
    background = Color(0xFFE9ECEF), toolbar = Color(0xFFF4F6F8), key = Color(0xFFFFFFFF),
    functionKey = Color(0xFFD2D8E1), pressed = Color(0xFFBAC2CE), label = Color(0xFF111318),
    accent = Color(0xFF2F6BFF), dark = false,
)

/** Keyboard themes, chosen in the Pinyin Keys app ("System" follows the phone's dark mode). */
val THEMES: Map<String, KbColors> = linkedMapOf(
    "Dark" to DarkKb,
    "Light" to LightKb,
    "Black" to KbColors(
        background = Color(0xFF000000), toolbar = Color(0xFF0B0D10), key = Color(0xFF1B1E23),
        functionKey = Color(0xFF111317), pressed = Color(0xFF30353E), label = Color(0xFFECEFF4),
        accent = Color(0xFF8AB4FF),
    ),
    // Matte smoky dark forest green (low-saturation frosted charcoal-olive finish).
    "Green Shadow" to KbColors(
        background = Color(0xFF151B17), toolbar = Color(0xFF1B231E), key = Color(0xFF303E35),
        functionKey = Color(0xFF222C26), pressed = Color(0xFF45574B), label = Color(0xFFEDF2EE),
        accent = Color(0xFF86A891),
    ),
    "Midnight" to KbColors(
        background = Color(0xFF0D1320), toolbar = Color(0xFF121A2A), key = Color(0xFF222E46),
        functionKey = Color(0xFF172136), pressed = Color(0xFF324363), label = Color(0xFFE8EEF9),
        accent = Color(0xFF7AA8F8),
    ),
    "Sakura" to KbColors(
        background = Color(0xFFF7EDF0), toolbar = Color(0xFFFCF6F8), key = Color(0xFFFFFFFF),
        functionKey = Color(0xFFEAD2DA), pressed = Color(0xFFDDBAC6), label = Color(0xFF3F222C),
        accent = Color(0xFFC4456E), dark = false,
    ),
)

internal val LocalKb = staticCompositionLocalOf { DarkKb }

/** What holding a key offers (first = the small hint shown on the key). */
private val ALTERNATES: Map<Char, List<String>> = mapOf(
    'q' to listOf("1"), 'w' to listOf("2"), 'e' to listOf("3", "é", "è", "ê", "ë", "ē"),
    'r' to listOf("4"), 't' to listOf("5"), 'y' to listOf("6", "ý", "ÿ"),
    'u' to listOf("7", "ü", "ú", "ù", "û", "ū"), 'i' to listOf("8", "í", "ì", "î", "ï", "ī"),
    'o' to listOf("9", "ó", "ò", "ô", "ö", "õ", "ō"), 'p' to listOf("0"),
    'a' to listOf("á", "à", "â", "ä", "ã", "ā"), 's' to listOf("ß"), 'c' to listOf("ç"),
    'n' to listOf("ñ"),
)
private val PERIOD_ALTERNATES = listOf(".", ",", "?", "!", "'", "\"", ":", ";", "-", "…")

/** Maps EditorInfo action labels to crisp Material vector icons for the accent Enter key. */
internal fun enterIconFor(label: String?): ImageVector = when (label) {
    "Search" -> Icons.Outlined.Search
    "Send" -> Icons.AutoMirrored.Outlined.Send
    "Done" -> Icons.Outlined.Done
    "Next", "Go" -> Icons.AutoMirrored.Outlined.ArrowForward
    "Back" -> Icons.AutoMirrored.Outlined.ArrowBack
    else -> Icons.AutoMirrored.Outlined.KeyboardReturn
}

/** Shift key: off, one capital letter, or caps lock (tap cycles through them). */
enum class Shift { Off, On, Lock }

/**
 * The QWERTY keyboard. Pure UI: every key just calls one of the callbacks,
 * and the service turns that into edits on the text field.
 *
 * When `sensitive` is true (password / incognito fields) the Assist panel is hidden
 * entirely and the keyboard is plain.
 */
@Composable
fun KeyboardUi(
    sensitive: Boolean,
    /** Clipboard button and Paste bar (off in password fields; on in terminals). */
    clipboardAllowed: Boolean = !sensitive,
    mode: Mode,
    onMode: (Mode) -> Unit,
    practice: PracticeState,
    onStartPractice: () -> Unit,
    onHint: () -> Unit,
    assist: AssistState,
    onTranslate: () -> Unit,
    onInsertChinese: () -> Unit,
    onDismissAssist: () -> Unit = {},
    detailsStates: Map<Sentence, Load<SentenceDetails>>,
    onExpand: (Sentence) -> Unit,
    whyStates: Map<Sentence, Load<String>>,
    onWhy: (Sentence) -> Unit,
    savedStates: Map<Sentence, Load<Unit>>,
    onSave: (Sentence) -> Unit,
    onText: (String) -> Unit,
    onBackspace: () -> Unit,
    onEnter: () -> Unit,
    onSwitchKeyboard: () -> Unit,
    shift: Shift,
    onShift: () -> Unit,
    chinese: Boolean,
    onToggleChinese: () -> Unit,
    composing: String,
    candidates: List<Candidate>,
    onCandidate: (Candidate) -> Unit,
    recentEmoji: List<String>,
    onEmoji: (String) -> Unit,
    onEmojiBurst: (String, Int) -> Unit = { e, n -> repeat(n) { onEmoji(e) } },
    readClipboard: () -> String?,
    pinnedClips: List<String>,
    clipHistory: List<String>,
    onPaste: (String) -> Unit,
    onPin: (String) -> Unit,
    onUnpin: (String) -> Unit,
    onDeleteClip: (String) -> Unit,
    onClearClipHistory: () -> Unit,
    showPasteChip: Boolean,
    onPasteChip: () -> Unit,
    pastePreview: String?,
    otpCode: String? = null,
    onPasteOtp: (String) -> Unit = {},
    suggestions: List<String>,
    wordHint: WordHint? = null,
    onHintEmoji: (String) -> Unit = {},
    onHintChinese: (String) -> Unit = {},
    onSuggestion: (String) -> Unit,
    onForgetSuggestion: (String) -> Unit,
    toolsForced: Boolean,
    onShowTools: () -> Unit,
    correction: Pair<String, String>?,
    onUndoCorrection: () -> Unit,
    onSpeak: (String) -> Unit,
    guidedDone: Int,
    onEdit: (EditAction) -> Unit,
    onOpenSettings: () -> Unit,
    numberPad: NumberPadKind?,
    enterLabel: String?,
    onCursorMove: (Int) -> Unit,
    onReplaceLast: (String) -> Unit,
    onUndoSpace: () -> Unit,
    showNumberRow: Boolean,
    keyScale: Float,
    tone: com.pinyinkeys.ime.translate.Tone,
    toneColors: Boolean = true,
    feedback: KeyFeedback = KeyFeedback(),
    onTogglePolite: () -> Unit,
    onExplain: () -> Unit,
    theme: String,
    glide: GlideState? = null,
    canUndo: Boolean = false,
    onUndo: () -> Unit = {},
    onRedo: () -> Unit = {},
    onSpaceHold: (() -> Unit)? = null,
    oneHanded: Int = 0,
    onOneHanded: (Int) -> Unit = {},
    /** Changes for every new text box, so the keys go back to the letters there. */
    fieldId: Int = 0,
) {
    // Which panel shows instead of the letter keys (tools drawer, emoji, clipboard, editing).
    var panelShown by remember { mutableStateOf(Panel.Keys) }
    // Emoji search: the query typed with the keys (null = not searching).
    var emojiQuery by remember { mutableStateOf<String?>(null) }
    if (panelShown != Panel.Emoji && emojiQuery != null) emojiQuery = null
    val togglePanel: (Panel) -> Unit = { p -> panelShown = if (panelShown == p) Panel.Keys else p }
    var emojiTab by remember { mutableStateOf(1) }
    var emoticonMode by remember { mutableStateOf(false) }
    var emoticonTab by remember { mutableStateOf(0) }

    // 0 = letters, 1 and 2 = symbol pages.
    var page by remember { mutableStateOf(0) }
    // A new text box always starts on the letters, with no panel open (like other keyboards).
    LaunchedEffect(fieldId) { page = 0; panelShown = Panel.Keys; emojiQuery = null; emoticonMode = false }
    val kb = THEMES[theme] ?: if (isSystemInDarkTheme()) DarkKb else LightKb
    // Card text colors follow the theme; pinyin uses the theme's accent color.
    val colors = if (kb.dark) darkColorScheme(
        primary = kb.accent,
        surface = kb.card,
        onSurface = kb.label,
        onSurfaceVariant = kb.label.copy(alpha = 0.65f),
    ) else lightColorScheme(
        primary = kb.accent,
        surface = kb.card,
        onSurface = kb.label,
        onSurfaceVariant = kb.label.copy(alpha = 0.65f),
    )

    MaterialTheme(colorScheme = colors) {
      CompositionLocalProvider(LocalKb provides kb, LocalSpeak provides onSpeak, LocalToneColors provides toneColors, LocalFeedback provides feedback) {
        Surface(color = kb.background, contentColor = kb.label) {
            // Unified 48dp top ribbon across every state (zero layout shift).
            val toolbar: @Composable () -> Unit = {
                val close = { panelShown = Panel.Keys }
                when {
                    composing.isNotEmpty() -> CandidateBar(composing, candidates, onCandidate)
                    panelShown == Panel.Tools -> ToolsHeader(close)
                    panelShown == Panel.Emoji && emojiQuery != null ->
                        EmojiSearchBar(emojiQuery ?: "", onEmoji, onClose = { emojiQuery = null })
                    panelShown == Panel.Emoji ->
                        EmojiHeader(
                            selected = emojiTab,
                            onSelect = { emojiTab = it },
                            onClose = close,
                            onBackspace = onBackspace,
                            onSearch = { emojiQuery = "" },
                            emoticonMode = emoticonMode,
                            onToggleEmoticons = {
                                emoticonMode = !emoticonMode
                                if (emoticonMode) emojiQuery = null
                            },
                            emoticonTab = emoticonTab,
                            onSelectEmoticonTab = { emoticonTab = it },
                        )
                    panelShown == Panel.Clipboard && clipboardAllowed ->
                        ClipboardHeader(close, onClearClipHistory)
                    panelShown == Panel.Edit -> EditHeader(close)
                    !toolsForced && !sensitive && correction != null ->
                        CorrectionBar(correction, onUndoCorrection)
                    !toolsForced && otpCode != null && assist is AssistState.Idle ->
                        OtpBar(otpCode, onShowTools) { onPasteOtp(otpCode) }
                    !toolsForced && clipboardAllowed && showPasteChip && pastePreview != null &&
                        assist is AssistState.Idle ->
                        PasteBar(pastePreview, onShowTools, onPasteChip)
                    !toolsForced && !sensitive && assist is AssistState.Idle &&
                        (mode == Mode.Assist || practice is PracticeState.Idle) && suggestions.isNotEmpty() ->
                        SuggestionBar(suggestions, onShowTools, onSuggestion, onForgetSuggestion, wordHint, onHintEmoji, onHintChinese)
                    else -> Toolbar(
                        sensitive = sensitive || numberPad != null,
                        mode = mode,
                        assist = assist,
                        onTranslate = onTranslate,
                        onInsertChinese = onInsertChinese,
                        onDismissAssist = onDismissAssist,
                        practice = practice,
                        onStartPractice = onStartPractice,
                        onHint = onHint,
                        panel = panelShown,
                        onPanel = togglePanel,
                        onOpenSettings = onOpenSettings,
                        tone = tone,
                        showPasteChip = showPasteChip && clipboardAllowed,
                        onPasteChip = onPasteChip,
                        canUndo = canUndo && !sensitive,
                        onUndo = onUndo,
                        clipboardAllowed = clipboardAllowed,
                    )
                }
            }
            val panel: @Composable () -> Unit = {
                if (!sensitive) when (mode) {
                    Mode.Assist -> AssistPanel(assist, detailsStates, onExpand, whyStates, onWhy, savedStates, onSave, guidedDone)
                    Mode.Practice -> PracticePanel(practice)
                }
            }
            val letterKeys: @Composable () -> Unit = {
                Keys(
                    page = page,
                    onPage = { page = it },
                    shift = shift,
                    onShift = onShift,
                    chinese = chinese,
                    onToggleChinese = onToggleChinese,
                    onText = onText,
                    onBackspace = onBackspace,
                    onEnter = onEnter,
                    enterLabel = enterLabel,
                    onSwitchKeyboard = onSwitchKeyboard,
                    onCursorMove = onCursorMove,
                    onReplaceLast = onReplaceLast,
                    onUndoSpace = onUndoSpace,
                    showNumberRow = showNumberRow,
                    sensitive = sensitive,
                    glide = if (chinese || sensitive) null else glide,
                    onSpaceHold = onSpaceHold,
                    onCommaHold = onOpenSettings,
                )
            }
            val keys: @Composable () -> Unit = {
                val close = { panelShown = Panel.Keys }
                when (panelShown) {
                    Panel.Keys -> if (numberPad != null)
                        NumberPad(numberPad, enterLabel, onText, onBackspace, onEnter)
                    else OneHanded(oneHanded, onOneHanded, letterKeys)
                    Panel.Tools -> ToolsGrid(
                        sensitive = sensitive || numberPad != null,
                        clipboardAllowed = clipboardAllowed,
                        mode = mode,
                        tone = tone,
                        canUndo = canUndo && !sensitive,
                        oneHanded = oneHanded,
                        onToggleMode = {
                            onMode(if (mode == Mode.Assist) Mode.Practice else Mode.Assist)
                        },
                        onCycleTone = onTogglePolite,
                        onExplain = { close(); onExplain() },
                        onOpenClipboard = { panelShown = Panel.Clipboard },
                        onOpenEdit = { panelShown = Panel.Edit },
                        onToggleOneHanded = { onOneHanded(if (oneHanded == 0) 1 else 0); close() },
                        onUndo = { onUndo(); close() },
                        onOpenSettings = { close(); onOpenSettings() },
                    )
                    // Searching emoji: the letter keys type into the search box, not the app.
                    Panel.Emoji -> if (emojiQuery != null) Keys(
                        0, {}, Shift.Off, {}, false, {}, { t -> emojiQuery = (emojiQuery ?: "") + t.lowercase() },
                        { emojiQuery = (emojiQuery ?: "").dropLast(1) }, { emojiQuery = null }, null, onSwitchKeyboard,
                        {}, {}, {}, showNumberRow = false,
                    ) else if (emoticonMode) EmoticonGrid(emoticonTab, onText)
                    else EmojiGrid(emojiTab, recentEmoji, onEmoji, onEmojiBurst)
                    // No clipboard or editing panel in password fields.
                    Panel.Clipboard -> if (!clipboardAllowed) letterKeys()
                        else {
                            val latest = remember(panelShown, clipHistory) { readClipboard() ?: clipHistory.firstOrNull() }
                            val items = buildList {
                                if (latest != null) add(ClipItem(latest, latest in pinnedClips, current = true))
                                pinnedClips.filter { it != latest }.forEach { add(ClipItem(it, pinned = true, current = false)) }
                                clipHistory.filter { it != latest && it !in pinnedClips }.forEach { add(ClipItem(it, pinned = false, current = false)) }
                            }
                            ClipboardGrid(
                                items,
                                onPaste = { onPaste(it); close() },
                                onTogglePin = { if (it.pinned) onUnpin(it.text) else onPin(it.text) },
                                onDelete = { onDeleteClip(it.text) },
                            )
                        }
                    Panel.Edit -> EditPanel(onEdit, onBackspace, close, onUndo, onRedo,
                        onOneHanded = { onOneHanded(if (oneHanded == 0) 1 else 0); close() })
                }
            }
            // navigationBarsPadding keeps the bottom row clear of Android 15+'s gesture bar,
            // dismiss chevron and IME switcher globe so those never steal taps from !#1 or Enter.
            BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding()) {
                val wide = maxWidth >= 600.dp
                val contentWidth = if (wide) maxWidth * 0.88f else minOf(maxWidth, 720.dp)
                val base = if (wide) WideKeys else NormalKeys
                val heights = KeyHeights(base.key * keyScale, base.number * keyScale, showNumberRow)
                CompositionLocalProvider(LocalKeyHeights provides heights) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        toolbar()
                        Column(
                            Modifier.width(contentWidth).padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            panel()
                            keys()
                        }
                    }
                }
            }
        }
      }
    }
}

/**
 * Calm, uncluttered top ribbon following the Universal Design Guidelines:
 * - Left: frameless Tools drawer toggle (GridView) housing secondary controls (Mode, Tone, Explain, Edit, One-Handed, Settings).
 * - Center: one clear contextual primary action pill ("Translate", "Insert", "Practice", or "Hint") with plain literal copy.
 * - Right: strictly high-frequency frameless utility icons (Undo when available, Emoji, Clipboard).
 */
@Composable
private fun Toolbar(
    sensitive: Boolean,
    mode: Mode,
    assist: AssistState,
    onTranslate: () -> Unit,
    onInsertChinese: () -> Unit,
    onDismissAssist: () -> Unit,
    practice: PracticeState,
    onStartPractice: () -> Unit,
    onHint: () -> Unit,
    panel: Panel,
    onPanel: (Panel) -> Unit,
    onOpenSettings: () -> Unit,
    tone: com.pinyinkeys.ime.translate.Tone,
    showPasteChip: Boolean,
    onPasteChip: () -> Unit,
    canUndo: Boolean = false,
    onUndo: () -> Unit = {},
    clipboardAllowed: Boolean = !sensitive,
) {
    val kb = LocalKb.current
    val loading = assist is AssistState.Loading || practice is PracticeState.Loading ||
        (assist is AssistState.Result && !assist.complete)
    val showInsert = mode == Mode.Assist && assist is AssistState.Result && assist.complete
    val showHint = mode == Mode.Practice && practice is PracticeState.Active && !practice.done

    RibbonChrome {
        // Left anchor: Tools drawer (progressive disclosure for Mode, Tone, Explain, Edit, One-Handed, Settings).
        RibbonIconButton(
            icon = Icons.Outlined.GridView,
            description = "Tools",
            active = panel == Panel.Tools,
            onClick = { onPanel(Panel.Tools) },
        )
        RibbonDivider()

        // Primary contextual CTA (plain literal copy, zero cryptic single-character glyphs).
        if (!sensitive) {
            when {
                loading -> RibbonActionPill(
                    label = if (mode == Mode.Practice) "Loading…" else "Translating…",
                    loading = true,
                    onClick = {},
                )
                showInsert -> {
                    RibbonActionPill(
                        label = "Insert",
                        icon = Icons.Outlined.Check,
                        accent = true,
                        onClick = onInsertChinese,
                    )
                    Spacer(Modifier.width(4.dp))
                    RibbonIconButton(
                        icon = Icons.Outlined.Refresh,
                        description = "Translate",
                        onClick = onTranslate,
                    )
                    RibbonIconButton(
                        icon = Icons.Outlined.Close,
                        description = "Dismiss translation",
                        onClick = onDismissAssist,
                    )
                }
                showHint -> {
                    RibbonActionPill(
                        label = "Hint",
                        icon = Icons.Outlined.Lightbulb,
                        accent = true,
                        onClick = onHint,
                    )
                    Spacer(Modifier.width(4.dp))
                    RibbonIconButton(
                        icon = Icons.Outlined.Refresh,
                        description = "Restart practice",
                        onClick = onStartPractice,
                    )
                }
                mode == Mode.Practice -> RibbonActionPill(
                    label = "Practice",
                    icon = Icons.Outlined.School,
                    onClick = onStartPractice,
                )
                else -> RibbonActionPill(
                    label = "Translate",
                    secondary = if (tone != com.pinyinkeys.ime.translate.Tone.Casual) tone.label else null,
                    icon = Icons.Outlined.Translate,
                    onClick = onTranslate,
                )
            }
        }

        Spacer(Modifier.weight(1f))

        // Right cluster: high-frequency frameless quick utilities.
        if (showPasteChip) {
            RibbonIconButton(
                icon = Icons.Outlined.ContentPasteGo,
                description = "Paste",
                tintOverride = kb.accent,
                onClick = onPasteChip,
            )
        }
        if (canUndo) {
            RibbonIconButton(
                icon = Icons.AutoMirrored.Outlined.Undo,
                description = "Undo",
                onClick = onUndo,
            )
        }
        if (!sensitive) {
            RibbonIconButton(
                icon = Icons.Outlined.EmojiEmotions,
                description = "Emoji",
                active = panel == Panel.Emoji,
                onClick = { onPanel(Panel.Emoji) },
            )
        }
        if (clipboardAllowed) {
            RibbonIconButton(
                icon = Icons.Outlined.ContentPaste,
                description = "Clipboard",
                active = panel == Panel.Clipboard,
                onClick = { onPanel(Panel.Clipboard) },
            )
        }
        if (sensitive) {
            RibbonIconButton(
                icon = Icons.Outlined.Edit,
                description = "Edit",
                active = panel == Panel.Edit,
                onClick = { onPanel(Panel.Edit) },
            )
            RibbonIconButton(
                icon = Icons.Outlined.Settings,
                description = "Settings",
                onClick = onOpenSettings,
            )
        }
    }
}

/** High-contrast foreground colour on top of the theme's accent (meets WCAG AA on all themes). */
internal fun onAccentColor(accent: Color): Color =
    if (accent.luminance() > 0.30f) Color(0xFF0B1426) else Color.White

/** Clean pill button for the ribbon's primary contextual action ("Translate", "Insert", "Hint"). */
@Composable
private fun RibbonActionPill(
    label: String,
    secondary: String? = null,
    icon: ImageVector? = null,
    accent: Boolean = false,
    loading: Boolean = false,
    onClick: () -> Unit,
) {
    val kb = LocalKb.current
    val view = LocalView.current
    val feedback = LocalFeedback.current
    val shape = RoundedCornerShape(999.dp)
    val bg = if (accent) kb.accent else kb.key
    val fg = if (accent) onAccentColor(kb.accent) else kb.label
    val border = if (accent) null else BorderStroke(0.5.dp, kb.hairline)
    Row(
        Modifier
            .height(34.dp)
            .clip(shape)
            .background(bg)
            .then(if (border != null) Modifier.border(border, shape) else Modifier)
            .clickable(enabled = !loading) {
                keyTap(view, feedback)
                onClick()
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = kb.accent)
        } else if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (accent) fg else kb.accent,
            )
        }
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
            maxLines = 1,
        )
        if (secondary != null) {
            Text(
                "· $secondary",
                fontSize = 12.sp,
                color = fg.copy(alpha = 0.6f),
                maxLines = 1,
            )
        }
    }
}

/** Suggestions for the pinyin being typed. Tap one to put it in the message. */
@Composable
private fun CandidateBar(composing: String, candidates: List<Candidate>, onPick: (Candidate) -> Unit) {
    val kb = LocalKb.current
    RibbonChrome {
        Box(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(kb.accentMuted)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(composing, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = kb.accent)
        }
        Spacer(Modifier.width(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(candidates) { i, c ->
                val shape = RoundedCornerShape(8.dp)
                Box(
                    Modifier
                        .height(38.dp)
                        .clip(shape)
                        .background(if (i == 0) kb.key else Color.Transparent)
                        .then(if (i == 0) Modifier.border(0.5.dp, kb.hairline, shape) else Modifier)
                        .clickable { onPick(c) }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(c.word, fontSize = 19.sp, color = kb.label) }
            }
        }
    }
}

/** State for the long-press alternates overlay, hoisted above the key grid so it never clips. */
internal class AlternatesOverlayState {
    var items by mutableStateOf<List<String>?>(null)
    var selected by mutableStateOf(-1)
    /** Top-left of the popup in Keys-local px (clamped inside the keyboard width). */
    var leftPx by mutableStateOf(0f)
    var topPx by mutableStateOf(0f)
    var containerWidthPx by mutableStateOf(0f)
    var containerOriginX by mutableStateOf(0f)
    var containerOriginY by mutableStateOf(0f)

    fun show(alternates: List<String>, keyOriginX: Float, keyOriginY: Float, keyWidthPx: Float, itemPx: Float, popupHeightPx: Float, marginPx: Float): Float {
        val totalW = alternates.size * itemPx
        val desiredLeft = (keyOriginX - containerOriginX) + (keyWidthPx - totalW) / 2f
        val maxLeft = (containerWidthPx - totalW - marginPx).coerceAtLeast(marginPx)
        val clampedLeft = desiredLeft.coerceIn(marginPx, maxLeft)
        items = alternates
        selected = 0
        leftPx = clampedLeft
        topPx = (keyOriginY - containerOriginY) - popupHeightPx - marginPx
        return clampedLeft
    }

    fun hide() {
        items = null
        selected = -1
    }
}

private val LocalAlternatesOverlay = staticCompositionLocalOf<AlternatesOverlayState?> { null }

/** Number row, letter (or symbol) rows and the bottom row. */
@Composable
private fun Keys(
    page: Int,
    onPage: (Int) -> Unit,
    shift: Shift,
    onShift: () -> Unit,
    chinese: Boolean,
    onToggleChinese: () -> Unit,
    onText: (String) -> Unit,
    onBackspace: () -> Unit,
    onEnter: () -> Unit,
    enterLabel: String? = null,
    onSwitchKeyboard: () -> Unit,
    onCursorMove: (Int) -> Unit,
    onReplaceLast: (String) -> Unit,
    onUndoSpace: () -> Unit,
    showNumberRow: Boolean,
    sensitive: Boolean = false,
    glide: GlideState? = null,
    onSpaceHold: (() -> Unit)? = null,
    onCommaHold: (() -> Unit)? = null,
) {
    val kb = LocalKb.current
    // Briefly show a big "中" or "EN" over the keys after switching language.
    var flash by remember { mutableStateOf<String?>(null) }
    var firstRun by remember { mutableStateOf(true) }
    LaunchedEffect(chinese) {
        if (firstRun) { firstRun = false; return@LaunchedEffect }
        flash = if (chinese) "中" else "EN"
        delay(650)
        flash = null
    }
    // Where the keys are in the window, to draw the glide trail and clamped popups in the right place.
    val keysOrigin = remember { floatArrayOf(0f, 0f) }
    val altOverlay = remember { AlternatesOverlayState() }
    Box(Modifier.onGloballyPositioned { c ->
        c.positionInWindow().let {
            keysOrigin[0] = it.x; keysOrigin[1] = it.y
            altOverlay.containerOriginX = it.x
            altOverlay.containerOriginY = it.y
        }
        altOverlay.containerWidthPx = c.size.width.toFloat()
    }) {
        // Letters glide only on the letters page.
        CompositionLocalProvider(
            LocalGlide provides if (page == 0) glide else null,
            LocalAlternatesOverlay provides altOverlay,
        ) {
            Column {
                if (showNumberRow) KeyRow {
                    NUMBER_ROW.forEach { c ->
                        Key(
                            label = c.toString(),
                            preview = true,
                            height = LocalKeyHeights.current.number,
                            fontSize = 18,
                            labelColor = kb.label.copy(alpha = 0.88f),
                        ) { onText(c.toString()) }
                    }
                }
                if (page == 0) {
                    LETTER_ROWS.forEachIndexed { i, row ->
                        KeyRow {
                            if (i == 1) Spacer1(0.5f)
                            if (i == 2) Key(
                                label = if (shift == Shift.Lock) "⇪" else "⇧",
                                weight = 1.5f,
                                function = true,
                                accentFill = shift == Shift.Lock,
                                tintedFill = shift == Shift.On,
                                icon = if (shift == Shift.Lock) Icons.Outlined.KeyboardCapslock else Icons.Outlined.ArrowUpward,
                                labelColor = when (shift) {
                                    Shift.Lock -> onAccentColor(kb.accent)
                                    Shift.On -> kb.accent
                                    Shift.Off -> kb.label.copy(alpha = 0.88f)
                                },
                                onClick = onShift,
                            )
                            row.forEach { c ->
                                val label = if (shift != Shift.Off) c.uppercase() else c.toString()
                                val alts = ALTERNATES[c]?.map { if (shift != Shift.Off) it.uppercase() else it }
                                val numHint = if (!showNumberRow && i == 0) ALTERNATES[c]?.firstOrNull() else null
                                Key(
                                    label = label,
                                    preview = true,
                                    alternates = alts,
                                    onAlternate = onReplaceLast,
                                    glideChar = c,
                                    subHint = numHint,
                                ) { onText(label) }
                            }
                            if (i == 1) Spacer1(0.5f)
                            if (i == 2) Key(
                                label = "⌫",
                                weight = 1.5f,
                                function = true,
                                repeat = true,
                                icon = Icons.AutoMirrored.Outlined.Backspace,
                                labelColor = kb.label.copy(alpha = 0.88f),
                                onClick = onBackspace,
                            )
                        }
                    }
                } else {
                    val rows = SYMBOL_PAGES[page - 1]
                    rows.forEachIndexed { i, row ->
                        KeyRow {
                            if (i == 2) Key(if (page == 1) "1/2" else "2/2", 1.5f, function = true, fontSize = 14) {
                                onPage(if (page == 1) 2 else 1)
                            }
                            row.forEach { c -> Key(c.toString(), preview = true) { onText(c.toString()) } }
                            if (i == 2) Key(
                                label = "⌫",
                                weight = 1.5f,
                                function = true,
                                repeat = true,
                                icon = Icons.AutoMirrored.Outlined.Backspace,
                                labelColor = kb.label.copy(alpha = 0.88f),
                                onClick = onBackspace,
                            )
                        }
                    }
                }
                KeyRow {
                    Key(if (page == 0) "!#1" else "ABC", 1.4f, function = true, fontSize = 14) { onPage(if (page == 0) 1 else 0) }
                    if (!sensitive) LanguageKey(chinese, onToggleChinese)
                    // Hold comma for Pinyin Keys settings.
                    Key(if (chinese) "，" else ",", 1f, function = true, onLongPress = onCommaHold) { onText(",") }
                    // Slide along the space bar to move the cursor; hold for keyboard switcher.
                    Key(
                        label = if (chinese) "拼音" else "English",
                        weight = if (sensitive) 5.4f else 4.4f,
                        onCursor = onCursorMove,
                        onDragStart = onUndoSpace,
                        fontSize = 13,
                        onLongPress = onSpaceHold,
                        labelColor = kb.label.copy(alpha = 0.52f),
                    ) { onText(" "); if (page != 0) onPage(0) }
                    Key(if (chinese) "。" else ".", 1f, function = true, alternates = PERIOD_ALTERNATES, onAlternate = onReplaceLast) { onText(".") }
                    Key(
                        label = enterLabel ?: "⏎",
                        weight = 1.4f,
                        function = true,
                        accentFill = true,
                        icon = enterIconFor(enterLabel),
                        onClick = onEnter,
                    )
                }
            }
        }
        // Long-press alternates popup rendered at the full Keys grid level so it is never clipped.
        val overlayItems = altOverlay.items
        if (overlayItems != null && altOverlay.selected >= 0) {
            val accentFg = onAccentColor(kb.accent)
            Surface(
                modifier = Modifier
                    .zIndex(10f)
                    .offset { IntOffset(altOverlay.leftPx.roundToInt(), altOverlay.topPx.roundToInt()) },
                shape = RoundedCornerShape(10.dp),
                color = kb.pressed,
                shadowElevation = 6.dp,
                border = BorderStroke(0.5.dp, kb.hairline),
            ) {
                Row {
                    overlayItems.forEachIndexed { i, a ->
                        Box(
                            Modifier
                                .size(width = 36.dp, height = 46.dp)
                                .background(if (i == altOverlay.selected) kb.accent else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                a,
                                fontSize = 20.sp,
                                fontWeight = if (i == altOverlay.selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (i == altOverlay.selected) accentFg else kb.label,
                            )
                        }
                    }
                }
            }
        }
        // The glide trail, drawn over the keys while your finger moves.
        if (glide != null && glide.active) {
            val trail = kb.accent.copy(alpha = 0.72f)
            Canvas(Modifier.matchParentSize()) {
                val pts = glide.points
                for (i in 1 until pts.size) {
                    drawLine(
                        trail,
                        Offset(pts[i - 1].x - keysOrigin[0], pts[i - 1].y - keysOrigin[1]),
                        Offset(pts[i].x - keysOrigin[0], pts[i].y - keysOrigin[1]),
                        strokeWidth = 5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = flash != null,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(tween(120)) + scaleIn(tween(160), initialScale = 0.78f),
            exit = fadeOut(tween(220)),
        ) {
            Surface(
                modifier = Modifier.size(88.dp),
                shape = RoundedCornerShape(20.dp),
                color = kb.accent.copy(alpha = 0.94f),
                shadowElevation = 8.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(flash ?: "", fontSize = 36.sp, color = onAccentColor(kb.accent), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) {
    // No spacing here: each key's cell already includes its share of the gap.
    Row(Modifier.fillMaxWidth(), content = content)
}

/** Visual gaps between keys (part of each key's touch area). */
internal val KEY_GAP_H = 5.dp
internal val KEY_GAP_V = 8.dp

/** Cleanly stacked "中 / En" language key matching sculpted keycap depth. */
@Composable
private fun RowScope.LanguageKey(chinese: Boolean, onClick: () -> Unit) {
    val kb = LocalKb.current
    val view = LocalView.current
    val feedback = LocalFeedback.current
    val on = if (chinese) onAccentColor(kb.accent) else kb.label
    val off = on.copy(alpha = 0.42f)
    Box(
        Modifier
            .weight(1f)
            .height(LocalKeyHeights.current.key + KEY_GAP_V)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                keyTap(view, feedback)
                onClick()
            }
            .padding(horizontal = KEY_GAP_H / 2, vertical = KEY_GAP_V / 2),
    ) {
        // 1dp bottom shadow lip for sculpted hardware feel.
        Box(Modifier.matchParentSize().clip(KEY_SHAPE).background(kb.keyLip))
        Box(
            Modifier
                .matchParentSize()
                .padding(bottom = 1.dp)
                .clip(KEY_SHAPE)
                .background(if (chinese) kb.accent else kb.functionKey)
                .then(if (!chinese) Modifier.border(0.5.dp, kb.keyRim, KEY_SHAPE) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(
                    if (chinese) "中" else "En",
                    fontSize = 13.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = on,
                )
                Text(
                    if (chinese) "En" else "中",
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = off,
                )
            }
        }
    }
}

/** Key heights; a bit taller on the wide inner screen of a foldable. */
data class KeyHeights(val key: Dp, val number: Dp, val showNumberRow: Boolean = true)
internal val NormalKeys = KeyHeights(key = 42.dp, number = 36.dp)
private val WideKeys = KeyHeights(key = 48.dp, number = 40.dp)
internal val LocalKeyHeights = staticCompositionLocalOf { NormalKeys }
/** Key corner radius locked to the 4dp grid (8dp). */
private val KEY_SHAPE = RoundedCornerShape(8.dp)

/**
 * One sculpted key. Supports crisp vector icons ([icon]), signature accent fill ([accentFill]),
 * subtle active tint ([tintedFill]), top-right secondary hints ([subHint]), key-press previews,
 * long-press alternates, spacebar cursor slide, and glide typing.
 */
@Composable
internal fun RowScope.Key(
    label: String,
    weight: Float = 1f,
    preview: Boolean = false,
    repeat: Boolean = false,
    function: Boolean = false,
    accentFill: Boolean = false,
    tintedFill: Boolean = false,
    icon: ImageVector? = null,
    subHint: String? = null,
    labelColor: Color? = null,
    height: Dp = LocalKeyHeights.current.key,
    fontSize: Int? = null,
    /** Hold the key to choose one of these (e.g. 3, é, è), sliding sideways to pick. */
    alternates: List<String>? = null,
    onAlternate: (String) -> Unit = {},
    /** Space bar: slide sideways to move the cursor by this many characters. */
    onCursor: ((Int) -> Unit)? = null,
    /** Space bar: called when a slide starts, to take back the space typed on press. */
    onDragStart: () -> Unit = {},
    /** Letter keys: this key's letter, for glide typing (see Glide.kt). */
    glideChar: Char? = null,
    /** Hold the key (without sliding) for this, e.g. space -> keyboard switcher. */
    onLongPress: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val kb = LocalKb.current
    var pressed by remember { mutableStateOf(false) }
    val view = LocalView.current
    val latestOnClick by rememberUpdatedState(onClick)
    val latestFeedback by rememberUpdatedState(LocalFeedback.current)
    if (repeat) {
        LaunchedEffect(pressed) {
            if (!pressed) return@LaunchedEffect
            delay(300)
            var interval = 50L
            while (true) {
                latestOnClick()
                delay(interval)
                if (interval > 20) interval -= 3
            }
        }
    }
    val pressScale by animateFloatAsState(
        if (pressed) 0.94f else 1f,
        spring(dampingRatio = 0.6f, stiffness = 1000f),
        label = "keyPress",
    )
    var popupSel by remember { mutableStateOf(-1) }
    val latestAlt by rememberUpdatedState(onAlternate)
    val latestCursor by rememberUpdatedState(onCursor)
    val latestDragStart by rememberUpdatedState(onDragStart)
    val latestAlternates by rememberUpdatedState(alternates)
    val latestLongPress by rememberUpdatedState(onLongPress)
    val glide = if (glideChar != null) LocalGlide.current else null
    val latestGlide by rememberUpdatedState(glide)
    val altOverlay = LocalAlternatesOverlay.current
    val latestOverlay by rememberUpdatedState(altOverlay)
    val origin = remember { floatArrayOf(0f, 0f) }
    val hasSlide = onCursor != null
    val touch = Modifier.pointerInput(hasSlide) {
        awaitEachGesture {
            try {
                val down = awaitFirstDown(requireUnconsumed = false)
                val alternates = latestAlternates
                if (size.width > 0 && size.height > 0) {
                    TouchTracker.dx = down.position.x / size.width - 0.5f
                    TouchTracker.dy = down.position.y / size.height - 0.5f
                }
                pressed = true
                keyTap(view, latestFeedback)
                latestOnClick()
                val glideNow = latestGlide
                if (alternates == null && onCursor == null && onLongPress == null && glideNow == null) {
                    waitForUpOrCancellation()
                    pressed = false
                    return@awaitEachGesture
                }
                val start = down.position.x
                val startTime = down.uptimeMillis
                val stepPx = 12.dp.toPx()
                val optionPx = 36.dp.toPx()
                val popupHeightPx = 46.dp.toPx()
                val popupMarginPx = 6.dp.toPx()
                val slideThresholdPx = 10.dp.toPx()
                var dragging = false
                var moved = 0
                var lifted = false
                var lastX = start
                var lastY = down.position.y
                var gliding = false
                var longPressed = false
                var popupLeftPx = 0f
                var popupMoved = false
                fun root(p: Offset) = Offset(p.x + origin[0], p.y + origin[1])
                while (true) {
                    val event = withTimeoutOrNull(40) { awaitPointerEvent() }
                    val change = event?.changes?.firstOrNull { it.id == down.id }
                    if (change != null && !change.pressed) { lifted = true; break }
                    if (event != null && event.changes.none { it.pressed }) { lifted = true; break }
                    if (change != null) {
                        lastX = change.position.x
                        lastY = change.position.y
                    }
                    val dx = lastX - start
                    val dy = lastY - down.position.y
                    val movedDist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                    if (glideNow != null && change != null) {
                        val startGlide = !gliding && (
                            (popupSel < 0 && movedDist > size.width * 0.5f) ||
                            (popupSel >= 0 && (dy > size.height * 0.65f || (alternates?.size == 1 && movedDist > size.width * 0.8f)))
                        )
                        if (startGlide) {
                            if (popupSel >= 0) {
                                latestOverlay?.hide()
                                popupSel = -1
                            }
                            gliding = true
                            glideNow.start(root(down.position))
                        }
                        if (gliding) { glideNow.add(root(change.position)); change.consume(); continue }
                    }
                    val heldFor = (change?.uptimeMillis ?: android.os.SystemClock.uptimeMillis()) - startTime
                    if (latestLongPress != null && !longPressed && !dragging && movedDist < 12.dp.toPx() && heldFor > 450) {
                        longPressed = true
                        if (latestFeedback.vibrate) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        latestLongPress?.invoke()
                    }
                    if (latestCursor != null && !longPressed) {
                        if (!dragging && kotlin.math.abs(dx) > 16.dp.toPx()) { dragging = true; latestDragStart() }
                        if (dragging) {
                            val steps = (dx / stepPx).toInt()
                            if (steps != moved) { latestCursor?.invoke(steps - moved); moved = steps }
                        }
                    }
                    if (alternates != null && !gliding) {
                        val held = (change?.uptimeMillis ?: android.os.SystemClock.uptimeMillis()) - startTime
                        if (popupSel < 0 && held > 350 && movedDist < 12.dp.toPx()) {
                            popupSel = 0
                            popupMoved = false
                            val ov = latestOverlay
                            if (ov != null) {
                                popupLeftPx = ov.show(
                                    alternates, origin[0], origin[1], size.width.toFloat(),
                                    optionPx, popupHeightPx, popupMarginPx,
                                )
                            }
                            if (latestFeedback.vibrate) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                        if (popupSel >= 0) {
                            if (!popupMoved && kotlin.math.abs(dx) > slideThresholdPx) popupMoved = true
                            if (popupMoved) {
                                val ov = latestOverlay
                                popupSel = if (ov != null) {
                                    val fingerLocalX = (origin[0] - ov.containerOriginX) + lastX
                                    ((fingerLocalX - popupLeftPx) / optionPx).toInt().coerceIn(0, alternates.lastIndex)
                                } else {
                                    (dx / optionPx).roundToInt().coerceIn(0, alternates.lastIndex)
                                }
                                ov?.selected = popupSel
                            }
                        }
                    }
                    change?.consume()
                }
                if (gliding) glideNow?.end()
                else if (lifted && popupSel >= 0 && alternates != null) latestAlt(alternates[popupSel])
            } finally {
                if (popupSel >= 0) latestOverlay?.hide()
                popupSel = -1
                pressed = false
            }
        }
    }

    val capFill = when {
        pressed && accentFill -> kb.accent.copy(alpha = 0.78f)
        pressed -> kb.pressed
        accentFill -> kb.accent
        tintedFill -> kb.accentMuted
        function -> kb.functionKey
        else -> kb.key
    }
    val fgColor = labelColor ?: if (accentFill) onAccentColor(kb.accent) else kb.label

    // Preserve text semantics on icon keys (e.g. "⌫") so UI automation & accessibility see them.
    val semanticsMod = if (icon != null) {
        Modifier.semantics {
            text = AnnotatedString(label)
            contentDescription = label
        }
    } else Modifier

    Box(
        Modifier
            .weight(weight)
            .height(height + KEY_GAP_V)
            .zIndex(if (pressed) 1f else 0f)
            .onGloballyPositioned { c ->
                val pos = c.positionInWindow()
                origin[0] = pos.x; origin[1] = pos.y
                if (glideChar != null) glide?.keyRects?.set(glideChar, Rect(pos, c.size.toSize()))
            }
            .then(semanticsMod)
            .then(touch),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .padding(horizontal = KEY_GAP_H / 2, vertical = KEY_GAP_V / 2)
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale },
        ) {
            // Subtle 1dp bottom shadow lip for sculpted hardware depth.
            Box(Modifier.matchParentSize().clip(KEY_SHAPE).background(kb.keyLip))
            // Keycap surface (depresses 1dp downward on press).
            Box(
                Modifier
                    .matchParentSize()
                    .padding(top = if (pressed) 1.dp else 0.dp, bottom = if (pressed) 0.dp else 1.dp)
                    .clip(KEY_SHAPE)
                    .background(capFill)
                    .then(
                        if (!accentFill) Modifier.border(
                            0.5.dp,
                            if (tintedFill) kb.accent.copy(alpha = 0.45f) else kb.keyRim,
                            KEY_SHAPE,
                        ) else Modifier,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (subHint != null) {
                    Text(
                        subHint,
                        fontSize = 9.sp,
                        lineHeight = 9.sp,
                        color = kb.label.copy(alpha = 0.38f),
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 4.dp),
                    )
                }
                if (icon != null) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = fgColor)
                } else {
                    val size = fontSize ?: if (label.length > 1) 15 else 21
                    Text(
                        label,
                        fontSize = size.sp,
                        fontWeight = if (function && label.length > 1) FontWeight.Medium else FontWeight.Normal,
                        color = fgColor,
                    )
                }
            }
        }
        if (preview && pressed && popupSel < 0 && glide?.active != true) {
            val previewShape = RoundedCornerShape(10.dp)
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-50).dp)
                    .size(width = 46.dp, height = 48.dp)
                    .clip(previewShape)
                    .background(kb.pressed)
                    .border(0.5.dp, kb.hairline, previewShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 25.sp, fontWeight = FontWeight.Medium, color = kb.label)
            }
        }
    }
}

@Composable
private fun RowScope.Spacer1(weight: Float) {
    Box(Modifier.weight(weight))
}

/** Assist sentence cards & inline error state above the keys. */
@Composable
private fun AssistPanel(
    state: AssistState,
    detailsStates: Map<Sentence, Load<SentenceDetails>>,
    onExpand: (Sentence) -> Unit,
    whyStates: Map<Sentence, Load<String>>,
    onWhy: (Sentence) -> Unit,
    savedStates: Map<Sentence, Load<Unit>>,
    onSave: (Sentence) -> Unit,
    guidedDone: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state is AssistState.Loading) SentenceCardSkeleton()
        if (state is AssistState.Error) {
            val kb = LocalKb.current
            val errShape = RoundedCornerShape(10.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(errShape)
                    .background(kb.card)
                    .border(0.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f), errShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(state.message, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
        }
        if (state is AssistState.Result) {
            Column(
                Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val explained = state.reply != null
                state.result.sentences.forEachIndexed { i, sentence ->
                    androidx.compose.runtime.key(state.result, i) {
                        SentenceCard(
                            sentence,
                            detailsStates[sentence],
                            whyStates[sentence],
                            savedStates[sentence],
                            { onExpand(sentence) },
                            { onWhy(sentence) },
                            { onSave(sentence) },
                            done = i < guidedDone,
                            showEnglish = explained,
                        )
                    }
                }
                state.reply?.let { reply ->
                    Text(
                        "Suggested reply",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = LocalKb.current.label.copy(alpha = 0.58f),
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    androidx.compose.runtime.key(reply) {
                        SentenceCard(
                            reply,
                            detailsStates[reply],
                            whyStates[reply],
                            savedStates[reply],
                            { onExpand(reply) },
                            { onWhy(reply) },
                            { onSave(reply) },
                            showEnglish = true,
                        )
                    }
                }
            }
        }
    }
}

/** Consistent loading placeholder matching SentenceCard geometry (prevents layout jump). */
@Composable
private fun SentenceCardSkeleton() {
    val kb = LocalKb.current
    val shape = RoundedCornerShape(12.dp)
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.10f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "skeletonAlpha",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(kb.card)
            .border(0.5.dp, kb.hairline, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth(0.52f).height(24.dp).clip(RoundedCornerShape(6.dp)).background(kb.label.copy(alpha = pulse)))
        Box(Modifier.fillMaxWidth(0.72f).height(16.dp).clip(RoundedCornerShape(4.dp)).background(kb.label.copy(alpha = pulse * 0.8f)))
    }
}

/**
 * One sentence: hanzi and pinyin on a calm card with hairline stroke. Tap to expand into
 * word breakdown chips and a "Why?" explanation; tap again to collapse.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SentenceCard(
    sentence: Sentence,
    details: Load<SentenceDetails>?,
    why: Load<String>?,
    saved: Load<Unit>?,
    onExpand: () -> Unit,
    onWhy: () -> Unit,
    onSave: () -> Unit,
    done: Boolean = false,
    showEnglish: Boolean = false,
) {
    val kb = LocalKb.current
    var expanded by remember { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(kb.card)
            .border(0.5.dp, kb.hairline, cardShape)
            .clickable {
                expanded = !expanded
                if (expanded) onExpand()
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(sentence.hanzi, fontSize = 23.sp, fontWeight = FontWeight.Normal, color = kb.label)
                    if (done) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            Icons.Outlined.Check,
                            contentDescription = "Completed",
                            tint = Color(0xFF32D583),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                PinyinText(sentence.pinyin, 15, FontWeight.Medium)
                if (showEnglish) Text(sentence.en, fontSize = 13.sp, color = kb.label.copy(alpha = 0.72f))
            }
            // Side-by-side 38dp actions: Read aloud & Save.
            val speak = LocalSpeak.current
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                CardActionIcon(Icons.AutoMirrored.Outlined.VolumeUp, "Read aloud", tint = kb.label.copy(alpha = 0.75f)) {
                    speak(sentence.hanzi)
                }
                when (saved) {
                    Load.Loading -> Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = kb.accent)
                    }
                    else -> CardActionIcon(
                        icon = if (saved is Load.Loaded) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        description = "Save",
                        tint = if (saved is Load.Loaded) kb.accent else kb.label.copy(alpha = 0.75f),
                        enabled = saved !is Load.Loaded,
                        onClick = onSave,
                    )
                }
            }
        }
        if (saved is Load.Error) Text(saved.message, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
        if (!expanded) return@Column
        when (details) {
            null, Load.Loading -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = kb.accent)
            is Load.Error -> ErrorRow(details.message, onExpand)
            is Load.Loaded -> {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val speakWord = LocalSpeak.current
                    val chipShape = RoundedCornerShape(8.dp)
                    details.value.chunks.forEach { chunk ->
                        Column(
                            Modifier
                                .clip(chipShape)
                                .background(kb.functionKey)
                                .border(0.5.dp, kb.hairline, chipShape)
                                .clickable { speakWord(chunk.hanzi) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(chunk.hanzi, fontSize = 17.sp, color = kb.label)
                            PinyinText(chunk.pinyin, 12)
                            if (chunk.meaning.isNotEmpty()) Text(
                                chunk.meaning,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = kb.label,
                            )
                            Text(chunk.role, fontSize = 10.sp, color = kb.label.copy(alpha = 0.58f))
                        }
                    }
                }
                when (why) {
                    null -> TextButton(onClick = onWhy) { Text("Why?", color = kb.accent) }
                    Load.Loading -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = kb.accent)
                    is Load.Loaded -> Text(why.value, fontSize = 13.sp, lineHeight = 19.sp, color = kb.label.copy(alpha = 0.88f))
                    is Load.Error -> ErrorRow(why.message, onWhy)
                }
            }
        }
    }
}

@Composable
private fun ErrorRow(message: String, onRetry: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(message, fontSize = 13.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

/** Practice: the Chinese stays hidden; type each syllable in pinyin to earn the character. */
@Composable
private fun PracticePanel(state: PracticeState) {
    val kb = LocalKb.current
    val shape = RoundedCornerShape(12.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state is PracticeState.Error) Text(state.message, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        if (state is PracticeState.Active) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(kb.card)
                    .border(0.5.dp, kb.hairline, shape)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (state.done) {
                    Text("Done — review and send.", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = kb.label)
                } else {
                    val n = state.units.size
                    Text(
                        "Sentence ${state.sentenceIndex + 1}/$n · ${state.doneInSentence}/${state.totalInSentence}",
                        fontSize = 12.sp,
                        color = kb.label.copy(alpha = 0.58f),
                    )
                    Text(state.sentences[state.sentenceIndex].en, fontSize = 15.sp, color = kb.label)
                    val target = state.current?.syllable.orEmpty()
                    val next = if (state.hintShown) Practice.toToneMarks(target) else "?"
                    Text("Next: $next", fontSize = 14.sp, color = kb.accent, fontWeight = FontWeight.Medium)
                    if (state.buffer.isNotEmpty()) {
                        val ok = Practice.isPrefix(state.buffer, target, strictTones = true) ||
                            Practice.isPrefix(state.buffer, target, strictTones = false)
                        Text(
                            state.buffer,
                            fontSize = 19.sp,
                            color = if (ok) kb.label else MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

/** Frameless Tools button at the left of contextual ribbon bars (suggestions, paste). */
@Composable
private fun ToolsButton(onClick: () -> Unit) {
    RibbonIconButton(Icons.Outlined.GridView, "Show tools", onClick = onClick)
}

/** Three word suggestions, best in the middle (like Gboard). Tap to use; long-press to forget. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SuggestionBar(
    words: List<String>,
    onTools: () -> Unit,
    onPick: (String) -> Unit,
    onForget: (String) -> Unit,
    hint: WordHint? = null,
    onHintEmoji: (String) -> Unit = {},
    onHintChinese: (String) -> Unit = {},
) {
    val kb = LocalKb.current
    val shown = when (words.size) {
        1 -> listOf(null, words[0], null)
        2 -> listOf(words[1], words[0], null)
        else -> listOf(words[1], words[0], words[2])
    }
    RibbonChrome {
        ToolsButton(onTools)
        RibbonDivider()
        shown.forEachIndexed { i, w ->
            if (i > 0) Box(Modifier.size(width = 0.5.dp, height = 18.dp).background(kb.hairline))
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .combinedClickable(
                        enabled = w != null,
                        onClick = { w?.let(onPick) },
                        onLongClick = { w?.let(onForget) },
                    )
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = w,
                    transitionSpec = {
                        (fadeIn(tween(140)) + slideInVertically(tween(140)) { it / 3 }) togetherWith
                            fadeOut(tween(90))
                    },
                    label = "suggestion",
                ) { word ->
                    val auto = word?.startsWith(PinyinKeysService.AUTO) == true
                    if (word != null) Text(
                        if (word.startsWith(PinyinKeysService.LITERAL)) "\"${word.removePrefix(PinyinKeysService.LITERAL)}\""
                        else word.removePrefix(PinyinKeysService.AUTO),
                        fontSize = 16.sp,
                        color = if (auto) kb.accent else kb.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (auto) FontWeight.Bold else if (i == 1) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
        val speak = LocalSpeak.current
        if (hint?.hanzi != null) {
            val hintShape = RoundedCornerShape(8.dp)
            Column(
                Modifier
                    .padding(start = 4.dp)
                    .clip(hintShape)
                    .background(kb.key)
                    .border(0.5.dp, kb.hairline, hintShape)
                    .combinedClickable(onClick = { speak(hint.hanzi) }, onLongClick = { onHintChinese(hint.hanzi) })
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(hint.hanzi, fontSize = 14.sp, lineHeight = 16.sp, color = kb.label, maxLines = 1)
                hint.pinyin?.let { Text(it, fontSize = 10.sp, lineHeight = 12.sp, color = kb.accent, maxLines = 1) }
            }
        }
        if (hint?.emoji != null) Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).clickable { onHintEmoji(hint.emoji) },
            contentAlignment = Alignment.Center,
        ) { Text(hint.emoji, fontSize = 21.sp) }
    }
}

/** One-tap verification code chip extracted on-device from an incoming notification. */
@Composable
private fun OtpBar(code: String, onTools: () -> Unit, onPaste: () -> Unit) {
    val kb = LocalKb.current
    val pillShape = RoundedCornerShape(999.dp)
    RibbonChrome {
        ToolsButton(onTools)
        RibbonDivider()
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Row(
                Modifier
                    .height(34.dp)
                    .clip(pillShape)
                    .background(kb.accent)
                    .clickable(onClick = onPaste)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val fg = onAccentColor(kb.accent)
                Icon(Icons.Outlined.Lock, null, Modifier.size(15.dp), tint = fg)
                Text(
                    "Code: $code",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(40.dp))
    }
}

/** After a copy: a clean Paste pill with a preview of what was copied. */
@Composable
private fun PasteBar(preview: String, onTools: () -> Unit, onPaste: () -> Unit) {
    val kb = LocalKb.current
    val pillShape = RoundedCornerShape(999.dp)
    RibbonChrome {
        ToolsButton(onTools)
        RibbonDivider()
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Row(
                Modifier
                    .height(34.dp)
                    .clip(pillShape)
                    .background(kb.key)
                    .border(0.5.dp, kb.hairline, pillShape)
                    .clickable(onClick = onPaste)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.ContentPaste, null, Modifier.size(15.dp), tint = kb.accent)
                Spacer(Modifier.width(6.dp))
                Text(
                    preview,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = kb.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(40.dp))
    }
}

/** Lets any card read text aloud without passing the callback through every function. */
val LocalSpeak = staticCompositionLocalOf<(String) -> Unit> { {} }

/**
 * One-handed mode: [side] -1 = keys on the left, 1 = on the right, 0 = full width.
 * The narrow strip on the other side moves the keys across or goes back to full width.
 */
@Composable
private fun OneHanded(side: Int, onSide: (Int) -> Unit, content: @Composable () -> Unit) {
    if (side == 0) { content(); return }
    val kb = LocalKb.current
    val strip: @Composable RowScope.() -> Unit = {
        Column(
            Modifier.weight(0.14f).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RibbonIconButton(
                if (side > 0) Icons.Outlined.KeyboardDoubleArrowLeft else Icons.Outlined.KeyboardDoubleArrowRight,
                "Move keys",
                onClick = { onSide(-side) },
            )
            RibbonIconButton(Icons.Outlined.OpenInFull, "Full width", onClick = { onSide(0) })
        }
    }
    Row(Modifier.fillMaxWidth().background(kb.background), verticalAlignment = Alignment.CenterVertically) {
        if (side > 0) strip()
        Box(Modifier.weight(0.86f)) { content() }
        if (side < 0) strip()
    }
}

/** Glide typing for the letter keys (null = off: symbols, Chinese, password fields). */
val LocalGlide = staticCompositionLocalOf<GlideState?> { null }

/** Key-press feedback settings ("Vibrate on key press", "Sound on key press"). */
data class KeyFeedback(val vibrate: Boolean = true, val sound: Boolean = false)
val LocalFeedback = staticCompositionLocalOf { KeyFeedback() }

/** Short vibration and/or the system's key click, as chosen in settings. */
fun keyTap(view: android.view.View, fb: KeyFeedback) {
    // FLAG_IGNORE_VIEW_SETTING: vibrate even if this view didn't opt in (keyboards need it).
    if (fb.vibrate) view.performHapticFeedback(
        HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING,
    )
    if (fb.sound) (view.context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager)
        .playSoundEffect(android.media.AudioManager.FX_KEYPRESS_STANDARD, -1f)
}

/** True when pinyin should be coloured by tone (setting "Tone colours"). */
val LocalToneColors = staticCompositionLocalOf { true }

/** Pinyin, coloured by tone when that setting is on, otherwise in the theme's accent. */
@Composable
fun PinyinText(pinyin: String, size: Int, weight: FontWeight? = null) {
    val kb = LocalKb.current
    if (LocalToneColors.current) Text(
        ToneColors.colorize(pinyin, kb.dark),
        fontSize = size.sp,
        fontWeight = weight,
        color = kb.label.copy(alpha = 0.72f),
    ) else Text(pinyin, fontSize = size.sp, color = kb.accent, fontWeight = weight)
}

/** Briefly shown after an autocorrect, sliding in: "teh → the · tap to undo". */
@Composable
private fun CorrectionBar(correction: Pair<String, String>, onUndo: () -> Unit) {
    val kb = LocalKb.current
    var shown by remember(correction) { mutableStateOf(false) }
    LaunchedEffect(correction) { shown = true }
    val pillShape = RoundedCornerShape(999.dp)
    RibbonChrome {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            androidx.compose.animation.AnimatedVisibility(
                visible = shown,
                enter = fadeIn(tween(160)) + slideInVertically(tween(160)) { it / 2 },
            ) {
                Row(
                    Modifier
                        .height(34.dp)
                        .clip(pillShape)
                        .background(kb.key)
                        .border(0.5.dp, kb.hairline, pillShape)
                        .clickable(onClick = onUndo)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, null, Modifier.size(15.dp), tint = kb.accent)
                    Text(correction.first, fontSize = 14.sp, color = kb.label.copy(alpha = 0.58f))
                    Text("→", fontSize = 14.sp, color = kb.accent)
                    Text(correction.second, fontSize = 14.sp, color = kb.label, fontWeight = FontWeight.SemiBold)
                    Text("· tap to undo", fontSize = 12.sp, color = kb.label.copy(alpha = 0.52f))
                }
            }
        }
    }
}

/** Clean 38dp icon button on cards (Read aloud, Save). */
@Composable
private fun CardActionIcon(
    icon: ImageVector,
    description: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(19.dp), tint = tint)
    }
}
