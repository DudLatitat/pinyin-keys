package com.pinyinkeys.ime

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.KeyboardDoubleArrowRight
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Which panel replaces the letter keys. */
enum class Panel { Keys, Tools, Emoji, Clipboard, Edit }

/** Cursor and editing actions for the text-editing panel. */
enum class EditAction { Left, Right, Up, Down, Home, End, SelectAll, Cut, Copy, Paste }

/** Same height as the key area, so switching panels doesn't make the keyboard jump. */
val PANEL_HEIGHT: androidx.compose.ui.unit.Dp
    @Composable get() = LocalKeyHeights.current.let {
        if (it.showNumberRow) it.number + it.key * 4 + KEY_GAP_V * 5
        else it.key * 4 + KEY_GAP_V * 4
    }

/** Shared top ribbon chrome: unified 48dp height with crisp 0.5dp top & bottom hairlines. */
@Composable
internal fun RibbonChrome(content: @Composable RowScope.() -> Unit) {
    val kb = LocalKb.current
    Column(Modifier.fillMaxWidth().background(kb.toolbar), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(kb.hairline))
        Row(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .height(47.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(kb.hairline))
    }
}

/** Frameless flat ribbon icon button (40x40dp hit target, clean hover/active pill). */
@Composable
internal fun RibbonIconButton(
    icon: ImageVector,
    description: String,
    active: Boolean = false,
    enabled: Boolean = true,
    tintOverride: androidx.compose.ui.graphics.Color? = null,
    onClick: () -> Unit,
) {
    val kb = LocalKb.current
    val view = LocalView.current
    val feedback = LocalFeedback.current
    val tint = tintOverride ?: when {
        !enabled -> kb.label.copy(alpha = 0.32f)
        active -> kb.accent
        else -> kb.label.copy(alpha = 0.82f)
    }
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) kb.accentMuted else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(enabled = enabled) {
                keyTap(view, feedback)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(20.dp), tint = tint)
    }
}

/** Subtle vertical hairline separator inside the top ribbon. */
@Composable
internal fun RibbonDivider() {
    val kb = LocalKb.current
    Box(
        Modifier
            .padding(horizontal = 4.dp)
            .size(width = 0.5.dp, height = 20.dp)
            .background(kb.hairline),
    )
}

/** Top bar while the Tools drawer is open. */
@Composable
fun ToolsHeader(onClose: () -> Unit) {
    val kb = LocalKb.current
    RibbonChrome {
        RibbonIconButton(Icons.Outlined.Keyboard, "Keyboard", onClick = onClose)
        RibbonDivider()
        Text(
            "Tools",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = kb.label,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
    }
}

/**
 * Clean 2-row action drawer for secondary keyboard & translation utilities (replaces
 * stuffing cryptic single-character icons into the top ribbon).
 */
@Composable
fun ToolsGrid(
    sensitive: Boolean,
    clipboardAllowed: Boolean,
    mode: Mode,
    tone: com.pinyinkeys.ime.translate.Tone,
    canUndo: Boolean,
    oneHanded: Int,
    onToggleMode: () -> Unit,
    onCycleTone: () -> Unit,
    onExplain: () -> Unit,
    onOpenClipboard: () -> Unit,
    onOpenEdit: () -> Unit,
    onToggleOneHanded: () -> Unit,
    onUndo: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .height(PANEL_HEIGHT)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ToolTile(
                icon = if (mode == Mode.Practice) Icons.Outlined.School else Icons.Outlined.Translate,
                label = if (mode == Mode.Practice) "Practice" else "Assist",
                subtitle = if (mode == Mode.Practice) "Switch to Assist" else "Mode",
                active = mode == Mode.Practice,
                enabled = !sensitive,
                onClick = onToggleMode,
            )
            ToolTile(
                icon = Icons.Outlined.RecordVoiceOver,
                label = tone.label,
                subtitle = "Tone",
                active = tone != com.pinyinkeys.ime.translate.Tone.Casual,
                enabled = !sensitive,
                onClick = onCycleTone,
            )
            ToolTile(
                icon = Icons.Outlined.AutoAwesome,
                label = "Explain",
                subtitle = "Copied CN",
                active = false,
                enabled = !sensitive,
                onClick = onExplain,
            )
            ToolTile(
                icon = Icons.Outlined.ContentPaste,
                label = "Clipboard",
                subtitle = null,
                active = false,
                enabled = clipboardAllowed,
                onClick = onOpenClipboard,
            )
        }
        Row(
            Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ToolTile(
                icon = Icons.Outlined.Edit,
                label = "Text edit",
                subtitle = null,
                active = false,
                enabled = true,
                onClick = onOpenEdit,
            )
            ToolTile(
                icon = Icons.Outlined.KeyboardDoubleArrowRight,
                label = "One-handed",
                subtitle = if (oneHanded != 0) "On" else null,
                active = oneHanded != 0,
                enabled = true,
                onClick = onToggleOneHanded,
            )
            ToolTile(
                icon = Icons.AutoMirrored.Outlined.Undo,
                label = "Undo",
                subtitle = null,
                active = false,
                enabled = canUndo,
                onClick = onUndo,
            )
            ToolTile(
                icon = Icons.Outlined.Settings,
                label = "Settings",
                subtitle = null,
                active = false,
                enabled = true,
                onClick = onOpenSettings,
            )
        }
    }
}

@Composable
private fun RowScope.ToolTile(
    icon: ImageVector,
    label: String,
    subtitle: String?,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val kb = LocalKb.current
    val view = LocalView.current
    val feedback = LocalFeedback.current
    val shape = RoundedCornerShape(12.dp)
    val bg = when {
        !enabled -> kb.functionKey.copy(alpha = 0.55f)
        active -> kb.accentMuted
        else -> kb.key
    }
    val border = if (active && enabled) BorderStroke(1.dp, kb.accent.copy(alpha = 0.65f))
    else BorderStroke(0.5.dp, kb.hairline)
    val fgAlpha = if (enabled) 1f else 0.35f
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(shape)
            .background(bg)
            .border(border, shape)
            .clickable(enabled = enabled) {
                keyTap(view, feedback)
                onClick()
            }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            modifier = Modifier.size(22.dp),
            tint = if (active && enabled) kb.accent else kb.label.copy(alpha = fgAlpha * 0.9f),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = kb.label.copy(alpha = fgAlpha),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle != null) {
            Text(
                subtitle,
                fontSize = 10.sp,
                color = if (active && enabled) kb.accent else kb.label.copy(alpha = fgAlpha * 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A plain tactile button used inside the Edit panel. */
@Composable
private fun RowScope.PanelButton(
    text: String? = null,
    icon: ImageVector? = null,
    description: String = text ?: "",
    weight: Float = 1f,
    elevated: Boolean = false,
    onClick: () -> Unit,
) {
    val kb = LocalKb.current
    val view = LocalView.current
    val feedback = LocalFeedback.current
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .weight(weight)
            .fillMaxHeight()
            .clip(shape)
            .background(if (elevated) kb.key else kb.functionKey)
            .border(0.5.dp, kb.hairline, shape)
            .semantics { contentDescription = description }
            .clickable {
                keyTap(view, feedback)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Icon(icon, description, Modifier.size(20.dp), tint = kb.label)
        } else if (text != null) {
            Text(
                text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = kb.label,
            )
        }
    }
}

/** Emoji categories with "Recent" first. */
val EMOJI_TABS: List<Emoji.Category> =
    listOf(Emoji.Category("🕘", "Recent", emptyList())) + Emoji.categories

/**
 * Top bar while the emoji / emoticons panel is open (unified 48dp height).
 * Includes a persistent ":-)" / "😀" pill toggle so Emoticons are always 1 tap away.
 */
@Composable
fun EmojiHeader(
    selected: Int,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit,
    onBackspace: () -> Unit,
    onSearch: () -> Unit = {},
    emoticonMode: Boolean = false,
    onToggleEmoticons: () -> Unit = {},
    emoticonTab: Int = 0,
    onSelectEmoticonTab: (Int) -> Unit = {},
) {
    val kb = LocalKb.current
    RibbonChrome {
        RibbonIconButton(Icons.Outlined.Keyboard, "Keyboard", onClick = onClose)
        if (!emoticonMode) {
            RibbonIconButton(Icons.Outlined.Search, "Search emoji", onClick = onSearch)
        }
        RibbonDivider()
        if (emoticonMode) {
            LazyRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(Emoji.emoticons) { i, cat ->
                    val active = i == emoticonTab
                    val pillShape = RoundedCornerShape(999.dp)
                    Box(
                        Modifier
                            .height(32.dp)
                            .clip(pillShape)
                            .background(if (active) kb.accentMuted else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { onSelectEmoticonTab(i) }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            cat.name,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) kb.accent else kb.label.copy(alpha = 0.72f),
                            maxLines = 1,
                        )
                    }
                }
            }
        } else {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(EMOJI_TABS) { i, c ->
                    EmojiTabButton(c.icon, c.name, active = i == selected) { onSelect(i) }
                }
            }
        }
        RibbonDivider()
        // Dedicated toggle pill between Emoji and Emoticons (always visible above the fold).
        val toggleShape = RoundedCornerShape(999.dp)
        Box(
            Modifier
                .height(32.dp)
                .clip(toggleShape)
                .background(if (emoticonMode) kb.accentMuted else kb.key)
                .border(
                    0.5.dp,
                    if (emoticonMode) kb.accent.copy(alpha = 0.55f) else kb.hairline,
                    toggleShape,
                )
                .semantics { contentDescription = if (emoticonMode) "Emoji" else "Emoticons" }
                .clickable(onClick = onToggleEmoticons)
                .padding(horizontal = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (emoticonMode) "😀" else ":-)",
                fontSize = if (emoticonMode) 16.sp else 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (emoticonMode) kb.accent else kb.label.copy(alpha = 0.88f),
            )
        }
        RibbonIconButton(Icons.AutoMirrored.Outlined.Backspace, "Delete", onClick = onBackspace)
    }
}

@Composable
private fun EmojiTabButton(icon: String, description: String, active: Boolean, onClick: () -> Unit) {
    val kb = LocalKb.current
    Box(
        Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) kb.accentMuted else androidx.compose.ui.graphics.Color.Transparent)
            .semantics { contentDescription = description }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(icon, fontSize = 19.sp, color = kb.label) }
}

/**
 * Emoji search: the query (typed with the keys below) and matching emoji in a row.
 * Tap one to type it; close goes back to the emoji grid.
 */
@Composable
fun EmojiSearchBar(query: String, onEmoji: (String) -> Unit, onClose: () -> Unit) {
    val kb = LocalKb.current
    val context = androidx.compose.ui.platform.LocalContext.current
    // The keyword list is loaded once, in the background, the first time you search.
    val index by androidx.compose.runtime.produceState<EmojiSearch?>(EmojiSearch.loaded) {
        if (value == null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { EmojiSearch.get(context) }
    }
    val results = remember(query, index) { index?.search(query) ?: emptyList() }
    RibbonChrome {
        RibbonIconButton(Icons.Outlined.Close, "Close search", onClick = onClose)
        Text(
            if (query.isEmpty()) "Search emoji…" else query,
            fontSize = 14.sp,
            maxLines = 1,
            color = kb.label.copy(alpha = if (query.isEmpty()) 0.5f else 1f),
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(results) { e ->
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).clickable { onEmoji(e) },
                    contentAlignment = Alignment.Center,
                ) { Text(e, fontSize = 24.sp) }
            }
        }
    }
}

/**
 * Big emoji grid (8 per row on a phone), filling the key area.
 * The "Recent" tab freezes its displayed order while you stay on it so tapping an emoji
 * repeatedly never shifts other emoji underneath your finger; switching tabs or reopening
 * the emoji panel refreshes the order.
 */
@Composable
fun EmojiGrid(selected: Int, recent: List<String>, onEmoji: (String) -> Unit) {
    val kb = LocalKb.current
    val tab = EMOJI_TABS[selected.coerceIn(0, EMOJI_TABS.lastIndex)]
    val frozenRecent = remember(selected) { recent }
    val items = if (tab.name == "Recent") frozenRecent else tab.items
    Box(Modifier.fillMaxWidth().height(PANEL_HEIGHT)) {
        if (items.isEmpty()) {
            Text(
                "Emoji you use will show up here.",
                fontSize = 14.sp,
                color = kb.label.copy(alpha = 0.6f),
                modifier = Modifier.align(Alignment.Center),
            )
        }
        LazyVerticalGrid(columns = GridCells.Adaptive(44.dp), modifier = Modifier.fillMaxSize()) {
            items(items, key = { it }) { e -> EmojiCell(e, onEmoji) }
        }
    }
}

/** Tactile grid of classic text emoticons and kaomoji, sized so wide faces never clip. */
@Composable
fun EmoticonGrid(selected: Int, onEmoticon: (String) -> Unit) {
    val kb = LocalKb.current
    val view = LocalView.current
    val feedback = LocalFeedback.current
    val cat = Emoji.emoticons[selected.coerceIn(0, Emoji.emoticons.lastIndex)]
    val columns = if (cat.compact) GridCells.Fixed(4) else GridCells.Fixed(2)
    val cellShape = RoundedCornerShape(10.dp)
    LazyVerticalGrid(
        columns = columns,
        modifier = Modifier.fillMaxWidth().height(PANEL_HEIGHT).padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(cat.items, key = { it }) { face ->
            Box(
                Modifier
                    .height(46.dp)
                    .clip(cellShape)
                    .background(kb.key)
                    .border(0.5.dp, kb.hairline, cellShape)
                    .clickable {
                        keyTap(view, feedback)
                        onEmoticon(face)
                    }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    face,
                    fontSize = if (cat.compact) 15.sp else 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = kb.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * One emoji. Tap: type it once. Hold: type it, then keep repeating until you let go.
 * Scrolling the grid cancels the press, so swiping doesn't type anything.
 */
@Composable
private fun EmojiCell(e: String, onEmoji: (String) -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val latest by androidx.compose.runtime.rememberUpdatedState(onEmoji)
    val view = LocalView.current
    val latestFeedback by androidx.compose.runtime.rememberUpdatedState(LocalFeedback.current)
    Box(
        Modifier.height(48.dp).pointerInput(e) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var held = false
                val repeat = scope.launch {
                    delay(400)
                    held = true
                    while (true) {
                        keyTap(view, latestFeedback)
                        latest(e)
                        delay(90)
                    }
                }
                val up = waitForUpOrCancellation()
                repeat.cancel()
                if (up != null && !held) {
                    keyTap(view, latestFeedback)
                    latest(e) // a normal tap
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) { Text(e, fontSize = 28.sp) }
}

/** Top bar while the clipboard panel is open. */
@Composable
fun ClipboardHeader(onClose: () -> Unit, onClearHistory: () -> Unit) {
    val kb = LocalKb.current
    RibbonChrome {
        RibbonIconButton(Icons.Outlined.DeleteSweep, "Clear history", onClick = onClearHistory)
        RibbonDivider()
        Text(
            "Clipboard",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = kb.label,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
        RibbonIconButton(Icons.Outlined.Keyboard, "Keyboard", onClick = onClose)
    }
}

/** Top bar while the Text Edit panel is open. */
@Composable
fun EditHeader(onClose: () -> Unit) {
    val kb = LocalKb.current
    RibbonChrome {
        RibbonIconButton(Icons.Outlined.Keyboard, "Keyboard", onClick = onClose)
        RibbonDivider()
        Text(
            "Text edit",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = kb.label,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
    }
}

/** One clipboard item and where it came from. */
data class ClipItem(val text: String, val pinned: Boolean, val current: Boolean)

/** Small preview of a copied image, decoded asynchronously at reduced size off the UI thread. */
@Composable
private fun ClipImage(entry: String, modifier: Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val bitmap by androidx.compose.runtime.produceState<ImageBitmap?>(null, entry) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            Clips.imageFile(context, entry)?.takeIf { it.exists() }?.let { f ->
                android.graphics.BitmapFactory.decodeFile(
                    f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 },
                )?.asImageBitmap()
            }
        }
    }
    if (bitmap != null) androidx.compose.foundation.Image(
        bitmap!!, contentDescription = "Copied image", modifier = modifier,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
    ) else Box(modifier, contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Image, contentDescription = "Image", tint = LocalKb.current.label.copy(alpha = 0.6f), modifier = Modifier.size(28.dp))
    }
}

/**
 * Clipboard as a grid of cards: what's copied now (read only because you opened
 * this panel), pinned snippets, then things you've pasted with this keyboard.
 */
@Composable
fun ClipboardGrid(
    items: List<ClipItem>,
    onPaste: (String) -> Unit,
    onTogglePin: (ClipItem) -> Unit,
    onDelete: (ClipItem) -> Unit,
) {
    val kb = LocalKb.current
    Box(Modifier.fillMaxWidth().height(PANEL_HEIGHT).padding(top = 4.dp)) {
        if (items.isEmpty()) {
            Text(
                "Copy text or an image to see it here.",
                fontSize = 14.sp,
                color = kb.label.copy(alpha = 0.6f),
                modifier = Modifier.align(Alignment.Center),
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(116.dp),
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(items, key = { it.text }) { item ->
                val shape = RoundedCornerShape(12.dp)
                Column(
                    Modifier
                        .height(108.dp)
                        .clip(shape)
                        .background(if (item.current) kb.card else kb.key)
                        .border(
                            if (item.current) BorderStroke(1.dp, kb.accent.copy(alpha = 0.45f))
                            else BorderStroke(0.5.dp, kb.hairline),
                            shape,
                        )
                        .clickable { onPaste(item.text) }
                        .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 4.dp),
                ) {
                    if (Clips.isImage(item.text)) {
                        ClipImage(item.text, Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(8.dp)))
                    } else {
                        Text(
                            item.text,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = kb.label,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (item.current) Text(
                            "Latest",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = kb.accent,
                            modifier = Modifier.weight(1f),
                        ) else Box(Modifier.weight(1f))
                        Box(
                            Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).clickable { onTogglePin(item) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (item.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                contentDescription = if (item.pinned) "Unpin" else "Pin",
                                tint = if (item.pinned) kb.accent else kb.label.copy(alpha = 0.45f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        if (!item.pinned && !item.current) Box(
                            Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).clickable { onDelete(item) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = "Delete clip",
                                tint = kb.label.copy(alpha = 0.55f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Cursor arrows and editing actions, using crisp vector icons on the 8dp grid. */
@Composable
fun EditPanel(
    onEdit: (EditAction) -> Unit,
    onBackspace: () -> Unit,
    onClose: () -> Unit,
    onUndo: () -> Unit = {},
    onRedo: () -> Unit = {},
    onOneHanded: () -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxWidth()
            .height(PANEL_HEIGHT)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton(text = "Select all") { onEdit(EditAction.SelectAll) }
            PanelButton(icon = Icons.Outlined.KeyboardArrowUp, description = "Up", elevated = true) { onEdit(EditAction.Up) }
            PanelButton(text = "Copy") { onEdit(EditAction.Copy) }
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton(icon = Icons.Outlined.ChevronLeft, description = "Left", elevated = true) { onEdit(EditAction.Left) }
            PanelButton(text = "Home") { onEdit(EditAction.Home) }
            PanelButton(text = "End") { onEdit(EditAction.End) }
            PanelButton(icon = Icons.Outlined.ChevronRight, description = "Right", elevated = true) { onEdit(EditAction.Right) }
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton(text = "Cut") { onEdit(EditAction.Cut) }
            PanelButton(icon = Icons.Outlined.KeyboardArrowDown, description = "Down", elevated = true) { onEdit(EditAction.Down) }
            PanelButton(text = "Paste") { onEdit(EditAction.Paste) }
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton(text = "ABC", description = "Back to keyboard", onClick = onClose)
            PanelButton(icon = Icons.AutoMirrored.Outlined.Undo, description = "Undo", onClick = onUndo)
            PanelButton(icon = Icons.AutoMirrored.Outlined.Redo, description = "Redo", onClick = onRedo)
            PanelButton(icon = Icons.Outlined.KeyboardDoubleArrowRight, description = "Toggle one-handed mode", onClick = onOneHanded)
            PanelButton(icon = Icons.AutoMirrored.Outlined.Backspace, description = "Backspace", onClick = onBackspace)
        }
    }
}
