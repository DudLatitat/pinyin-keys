package com.pinyinkeys.ime.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Semantic design tokens matching DESIGN.md (Light & Dark parity). */
@Immutable
data class AppTokens(
    val canvas: Color,
    val surface: Color,
    val elevated: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val hairline: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
    val success: Color,
)

private val LightTokens = AppTokens(
    canvas = Color(0xFFF6F7F9),
    surface = Color(0xFFFFFFFF),
    elevated = Color(0xFFEEF1F6),
    textPrimary = Color(0xFF111318),
    textSecondary = Color(0xFF5F6672),
    hairline = Color(0xFFE3E6EC),
    accent = Color(0xFF2F6BFF),
    onAccent = Color(0xFFFFFFFF),
    danger = Color(0xFFD92D20),
    success = Color(0xFF12B76A),
)

private val DarkTokens = AppTokens(
    canvas = Color(0xFF0D0F14),
    surface = Color(0xFF161920),
    elevated = Color(0xFF20242E),
    textPrimary = Color(0xFFF2F4F8),
    textSecondary = Color(0xFF9AA2B1),
    hairline = Color(0xFF262B36),
    accent = Color(0xFF7FA6FF),
    onAccent = Color(0xFF0B1426),
    danger = Color(0xFFF97066),
    success = Color(0xFF32D583),
)

val LocalAppTokens = staticCompositionLocalOf { LightTokens }

/** Unified Material 3 theme for SetupActivity and SavedActivity using Pinyin Keys' brand blue. */
@Composable
fun PinyinKeysTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val tokens = if (darkTheme) DarkTokens else LightTokens
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = tokens.accent,
            onPrimary = tokens.onAccent,
            primaryContainer = tokens.elevated,
            onPrimaryContainer = tokens.textPrimary,
            secondary = tokens.accent,
            secondaryContainer = tokens.elevated,
            onSecondaryContainer = tokens.textPrimary,
            background = tokens.canvas,
            onBackground = tokens.textPrimary,
            surface = tokens.canvas,
            onSurface = tokens.textPrimary,
            surfaceVariant = tokens.surface,
            onSurfaceVariant = tokens.textSecondary,
            outline = tokens.hairline,
            outlineVariant = tokens.hairline,
            error = tokens.danger,
        )
    } else {
        lightColorScheme(
            primary = tokens.accent,
            onPrimary = tokens.onAccent,
            primaryContainer = tokens.elevated,
            onPrimaryContainer = tokens.textPrimary,
            secondary = tokens.accent,
            secondaryContainer = tokens.elevated,
            onSecondaryContainer = tokens.textPrimary,
            background = tokens.canvas,
            onBackground = tokens.textPrimary,
            surface = tokens.canvas,
            onSurface = tokens.textPrimary,
            surfaceVariant = tokens.surface,
            onSurfaceVariant = tokens.textSecondary,
            outline = tokens.hairline,
            outlineVariant = tokens.hairline,
            error = tokens.danger,
        )
    }
    CompositionLocalProvider(LocalAppTokens provides tokens) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}

/** Quiet uppercase-style section heading placed above a grouped SurfaceCard. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        color = LocalAppTokens.current.textSecondary,
        modifier = modifier.padding(start = 4.dp, bottom = 8.dp),
    )
}

/** Flat grouped card with 12dp radius and a 0.5dp hairline stroke (no drop shadows). */
@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalAppTokens.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = tokens.surface,
        border = BorderStroke(0.5.dp, tokens.hairline),
    ) {
        Column(content = content)
    }
}

/** Inset 0.5dp hairline divider between flat rows inside a SurfaceCard. */
@Composable
fun InsetDivider(startIndentDp: Int = 16) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startIndentDp.dp),
        thickness = 0.5.dp,
        color = LocalAppTokens.current.hairline,
    )
}

/** Top header bar with optional 48dp back button and max 3 total controls. */
@Composable
fun PageHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val tokens = LocalAppTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = tokens.textPrimary,
                )
            }
        }
        Text(
            text = title,
            fontSize = 24.sp,
            fontWeight = FontWeight.SemiBold,
            color = tokens.textPrimary,
            modifier = Modifier.weight(1f).padding(start = if (onBack != null) 4.dp else 0.dp),
        )
        if (trailing != null) trailing()
    }
}
