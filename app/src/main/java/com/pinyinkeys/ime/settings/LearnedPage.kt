package com.pinyinkeys.ime.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pinyinkeys.ime.Settings
import com.pinyinkeys.ime.ui.Haptics
import com.pinyinkeys.ime.ui.InsetDivider
import com.pinyinkeys.ime.ui.LocalAppTokens
import com.pinyinkeys.ime.ui.SectionLabel
import com.pinyinkeys.ime.ui.SurfaceCard

/** One row in the Fixes tab. `line` is the exact stored string, so removal matches it. */
private data class FixEntry(val line: String, val from: String, val to: String, val isPick: Boolean)

/** Parse "a\tb[\t...]" defensively: extra fields (count, day...) are ignored. */
private fun parseFix(line: String, isPick: Boolean): FixEntry? {
    val parts = line.split('\t')
    if (parts.size < 2) return null
    return FixEntry(line, parts[0], parts[1], isPick)
}

private const val PAGE_SIZE = 30

/** What the keyboard learned from your typing; remove anything wrong. */
@Composable
fun LearnedPage(settings: Settings) {
    val tokens = LocalAppTokens.current
    val view = LocalView.current
    var fixes by remember { mutableStateOf(settings.learnedFixes) }
    var picks by remember { mutableStateOf(settings.preferredPicks) }
    var words by remember { mutableStateOf(settings.userWords) }
    var keysLearned by remember { mutableIntStateOf(settings.touchBias.size) }
    var pairs by remember { mutableIntStateOf(settings.nextWordData.lines().count { it.isNotBlank() }) }
    fun bump() { settings.learnVersion = settings.learnVersion + 1 }

    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var shown by remember { mutableIntStateOf(PAGE_SIZE) }
    var confirm by remember { mutableStateOf<String?>(null) }

    val fixEntries = fixes.asReversed().mapNotNull { parseFix(it, false) } +
        picks.asReversed().mapNotNull { parseFix(it, true) }
    val fixCount = fixEntries.size

    SurfaceCard {
        Text(
            "${words.size} words · $pairs pairs · $fixCount fixes · $keysLearned keys",
            fontSize = 14.sp,
            color = tokens.textSecondary,
            modifier = Modifier.padding(16.dp),
        )
    }

    OutlinedTextField(
        value = query,
        onValueChange = { query = it; shown = PAGE_SIZE },
        label = { Text("Search") },
        singleLine = true,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    )

    SurfaceCard {
        TabRow(selectedTabIndex = tab, containerColor = tokens.surface) {
            Tab(selected = tab == 0, onClick = { Haptics.selection(view); tab = 0; shown = PAGE_SIZE }, text = { Text("Fixes ($fixCount)") })
            Tab(selected = tab == 1, onClick = { Haptics.selection(view); tab = 1; shown = PAGE_SIZE }, text = { Text("Words (${words.size})") })
        }
        val q = query.trim()
        if (tab == 0) {
            val list = fixEntries.filter { q.isEmpty() || it.from.contains(q, true) || it.to.contains(q, true) }
            if (list.isEmpty()) {
                Text("No learned fixes.", fontSize = 14.sp, color = tokens.textSecondary, modifier = Modifier.padding(16.dp))
            } else {
                list.take(shown).forEachIndexed { idx, e ->
                    if (idx > 0) InsetDivider()
                    EntryRow("${e.from} → ${e.to}") {
                        Haptics.selection(view)
                        if (e.isPick) { picks = picks - e.line; settings.preferredPicks = picks }
                        else { fixes = fixes - e.line; settings.learnedFixes = fixes }
                        bump()
                    }
                }
                if (list.size > shown) {
                    InsetDivider()
                    TextButton(onClick = { shown += PAGE_SIZE }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Show more") }
                }
            }
        } else {
            val list = words.asReversed().filter { q.isEmpty() || it.contains(q, true) }
            if (list.isEmpty()) {
                Text("No saved words.", fontSize = 14.sp, color = tokens.textSecondary, modifier = Modifier.padding(16.dp))
            } else {
                list.take(shown).forEachIndexed { idx, w ->
                    if (idx > 0) InsetDivider()
                    EntryRow(w) {
                        Haptics.selection(view)
                        words = words - w; settings.userWords = words; bump()
                    }
                }
                if (list.size > shown) {
                    InsetDivider()
                    TextButton(onClick = { shown += PAGE_SIZE }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Show more") }
                }
            }
        }
    }

    Column {
        SectionLabel("Reset")
        SurfaceCard {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Touch habits ($keysLearned keys)", fontSize = 15.sp, color = tokens.textPrimary, modifier = Modifier.weight(1f))
                TextButton(onClick = { Haptics.selection(view); settings.touchBias = emptyList(); keysLearned = 0; bump() }) { Text("Reset") }
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(
            onClick = { Haptics.warning(view); confirm = "clear" },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) { Text("Clear list") }
        Button(
            onClick = { Haptics.warning(view); confirm = "forget" },
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = tokens.danger, contentColor = tokens.onAccent),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) { Text("Forget all") }
    }

    when (confirm) {
        "clear" -> ConfirmDialog(
            text = if (tab == 0) "Remove all $fixCount learned fixes?" else "Remove all ${words.size} learned words?",
            onDismiss = { confirm = null },
        ) {
            if (tab == 0) {
                fixes = emptyList(); picks = emptyList()
                settings.learnedFixes = fixes; settings.preferredPicks = picks
            } else {
                words = emptyList(); settings.userWords = words
            }
            bump(); confirm = null
        }
        "forget" -> ConfirmDialog(
            text = "Forget all words, fixes, word pairs and touch habits? This can't be undone.",
            onDismiss = { confirm = null },
        ) {
            settings.forgetAllLearning()
            fixes = emptyList(); picks = emptyList(); words = emptyList(); keysLearned = 0; pairs = 0
            confirm = null
        }
    }
}

@Composable
private fun EntryRow(text: String, onRemove: () -> Unit) {
    val tokens = LocalAppTokens.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 15.sp, color = tokens.textPrimary, modifier = Modifier.weight(1f))
        IconButton(onClick = onRemove, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "Remove", tint = tokens.textSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ConfirmDialog(text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Remove") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
