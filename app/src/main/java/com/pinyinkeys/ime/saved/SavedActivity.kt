package com.pinyinkeys.ime.saved

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pinyinkeys.ime.ui.Haptics
import com.pinyinkeys.ime.ui.LocalAppTokens
import com.pinyinkeys.ime.ui.PageHeader
import com.pinyinkeys.ime.ui.PinyinKeysTheme
import com.pinyinkeys.ime.ui.SurfaceCard
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** The list of saved sentences, opened from the app's main screen. */
class SavedActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val dao = AppDatabase.get(this).saved()
        val toneColors = com.pinyinkeys.ime.Settings(this).toneColors
        setContent {
            val dark = isSystemInDarkTheme()
            PinyinKeysTheme(darkTheme = dark) {
                val tokens = LocalAppTokens.current
                val view = LocalView.current
                Surface(Modifier.fillMaxSize(), color = tokens.canvas) {
                    val list by dao.all().collectAsState(initial = emptyList())
                    val scope = rememberCoroutineScope()
                    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                        Column(
                            Modifier
                                .widthIn(max = 600.dp)
                                .fillMaxSize()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            PageHeader(title = "Saved sentences", onBack = { finish() })
                            if (list.isEmpty()) {
                                SurfaceCard(Modifier.padding(top = 8.dp)) {
                                    Text(
                                        "Tap the star icon on any translated sentence card to save it here.",
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                        color = tokens.textSecondary,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            } else {
                                LazyColumn(
                                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(list, key = { it.id }) { s ->
                                        SurfaceCard {
                                            Column(
                                                Modifier.fillMaxWidth().padding(16.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Row(verticalAlignment = Alignment.Top) {
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Text(s.hanzi, fontSize = 22.sp, color = tokens.textPrimary)
                                                        if (toneColors) {
                                                            Text(com.pinyinkeys.ime.ToneColors.colorize(s.pinyin, dark), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                                        } else {
                                                            Text(s.pinyin, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = tokens.accent)
                                                        }
                                                        Text(s.en, fontSize = 14.sp, color = tokens.textSecondary)
                                                    }
                                                    IconButton(
                                                        onClick = {
                                                            Haptics.selection(view)
                                                            scope.launch { dao.delete(s.id) }
                                                        },
                                                        modifier = Modifier.size(44.dp),
                                                    ) {
                                                        Icon(
                                                            Icons.Outlined.DeleteOutline,
                                                            contentDescription = "Delete sentence",
                                                            tint = tokens.textSecondary,
                                                        )
                                                    }
                                                }
                                                Text(
                                                    DateFormat.getDateInstance().format(Date(s.savedAt)),
                                                    fontSize = 12.sp,
                                                    color = tokens.textSecondary,
                                                    modifier = Modifier.padding(top = 4.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
