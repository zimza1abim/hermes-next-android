package com.hermeswebui.android.assistant

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * Rose palette following system light/dark mode (`design.md` §1).
 * [Deep] is reserved for filled button backgrounds, icons, cursors and borders; emphasis text uses [ChipText].
 */
internal object Rose {
    var dark: Boolean by mutableStateOf(false)
        internal set

    val Panel: Color get() = if (dark) Color(0xFF1A1216) else Color(0xFFFFF9FC)
    val Soft: Color get() = if (dark) Color(0xFF2E1F27) else Color(0xFFFAEDF3)
    val Bubble: Color get() = if (dark) Color(0xFF3D2533) else Color(0xFFF9E1ED)
    val Rose: Color get() = if (dark) Color(0xFFB86D90) else Color(0xFFE8A1C0)
    val Petal: Color get() = if (dark) Color(0xFF8A4E69) else Color(0xFFF3BED4)
    val Deep: Color get() = Color(0xFFB04F7D)
    val ChipText: Color get() = if (dark) Color(0xFFF2A9C9) else Color(0xFF8E3F66)
    val Text: Color get() = if (dark) Color(0xFFEBD5DF) else Color(0xFF643C50)
    /** Bold text and headings: a step higher contrast than [Text]. */
    val Strong: Color get() = if (dark) Color(0xFFFFF0F6) else Color(0xFF4A2638)
    val Muted: Color get() = if (dark) Color(0xFFB896A7) else Color(0xFF7B566A)
    val Border: Color get() = if (dark) Color(0xFF46303C) else Color(0xFFEED6E2)
    val Dots: Color get() = if (dark) Color(0xFF3A2731) else Color(0xFFEFCFDD)
    val Field: Color get() = if (dark) Color(0xFF22171D) else Color(0xFFFFFCFD)
    val Online: Color get() = if (dark) Color(0xFF6FC296) else Color(0xFF4F9A72)
    val Scrim: Color get() = if (dark) Color(0x99080406) else Color(0x385C3448)
    val Disabled: Color get() = if (dark) Color(0xFF3A2A32) else Color(0xFFF3D5E3)
}

/** Syncs [Rose.dark] and the system status-bar icon polarity with system light/dark mode. */
@Composable
internal fun SyncRoseTheme(dark: Boolean = isSystemInDarkTheme()) {
    Rose.dark = dark
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark
    }
}

/** Material3 color scheme for [SettingsScreen] sharing the native Rose palette (`design.md` §7, no dynamic color). */
internal fun roseSettingsColorScheme(dark: Boolean): ColorScheme = if (dark) {
    darkColorScheme(
        background = Color(0xFF1A1216),
        surface = Color(0xFF22171D),
        surfaceVariant = Color(0xFF2E1F27),
        primary = Color(0xFFF2A9C9),
        onPrimary = Color(0xFF2A0E1C),
        primaryContainer = Color(0xFF3D2533),
        onPrimaryContainer = Color(0xFFF2A9C9),
        secondary = Color(0xFFF2A9C9),
        onSecondary = Color(0xFF2A0E1C),
        onSurface = Color(0xFFEBD5DF),
        onBackground = Color(0xFFEBD5DF),
        onSurfaceVariant = Color(0xFFB896A7),
        outline = Color(0xFFB86D90),
        outlineVariant = Color(0xFF46303C),
        error = Color(0xFFEF5350),
        onError = Color(0xFF1F0505),
    )
} else {
    lightColorScheme(
        background = Color(0xFFFFF9FC),
        surface = Color(0xFFFFFCFD),
        surfaceVariant = Color(0xFFFAEDF3),
        primary = Color(0xFF8E3F66),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFF9E1ED),
        onPrimaryContainer = Color(0xFF8E3F66),
        secondary = Color(0xFF8E3F66),
        onSecondary = Color(0xFFFFFFFF),
        onSurface = Color(0xFF643C50),
        onBackground = Color(0xFF643C50),
        onSurfaceVariant = Color(0xFF7B566A),
        outline = Color(0xFFE8A1C0),
        outlineVariant = Color(0xFFEED6E2),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
    )
}

@Composable
internal fun RoseSettingsTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    SyncRoseTheme(dark)
    MaterialTheme(colorScheme = roseSettingsColorScheme(dark), content = content)
}

/**
 * Every text style of the native screens. With a font picked in the app ([HermesFonts]) all of them use
 * it; without one, chat text uses the phone's own font and the display styles keep their own faces.
 * Read during composition, so a new pick redraws the text.
 */
internal object RoseType {
    private val picked: FontFamily? get() = HermesFonts.family
    val Body: TextStyle get() = TextStyle(fontFamily = picked, fontSize = 16.sp, lineHeight = 26.sp, color = Rose.Text)
    val Wordmark: TextStyle get() = TextStyle(fontFamily = picked ?: FontFamily.Serif, fontStyle = if (picked == null) FontStyle.Italic else FontStyle.Normal,
        fontWeight = FontWeight.Medium, fontSize = 22.sp, color = Rose.Text)
    val Greeting: TextStyle get() = TextStyle(fontFamily = picked ?: FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 34.sp, color = Rose.Text)
    val Meta: TextStyle get() = TextStyle(fontFamily = picked ?: FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp, color = Rose.Muted)
    val Label: TextStyle get() = TextStyle(fontFamily = picked, fontSize = 13.sp, color = Rose.Muted)
}

private val PETALS = listOf(
    1 to 0, 2 to 0, 4 to 0, 5 to 0,
    0 to 1, 1 to 1, 2 to 1, 4 to 1, 5 to 1, 6 to 1,
    0 to 2, 1 to 2, 5 to 2, 6 to 2,
    0 to 4, 1 to 4, 5 to 4, 6 to 4,
    0 to 5, 1 to 5, 2 to 5, 4 to 5, 5 to 5, 6 to 5,
    1 to 6, 2 to 6, 4 to 6, 5 to 6,
)

private val HEART = listOf(
    1 to 0, 2 to 0, 4 to 0, 5 to 0,
    0 to 1, 1 to 1, 2 to 1, 3 to 1, 4 to 1, 5 to 1, 6 to 1,
    0 to 2, 1 to 2, 2 to 2, 3 to 2, 4 to 2, 5 to 2, 6 to 2,
    1 to 3, 2 to 3, 3 to 3, 4 to 3, 5 to 3,
    2 to 4, 3 to 4, 4 to 4,
    3 to 5,
)

/** The 7×7 pixel flower: four petals around a deep rose centre with one highlight pixel. */
@Composable
internal fun PixelFlower(size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val cell = this.size.width / 7f
        val px = Size(cell, cell)
        PETALS.forEach { (x, y) -> drawRect(Rose.Petal, Offset(x * cell, y * cell), px) }
        drawRect(Rose.Deep, Offset(2 * cell, 2 * cell), Size(3 * cell, 3 * cell))
        drawRect(Color.White.copy(alpha = 0.7f), Offset(2 * cell, 2 * cell), px)
    }
}

@Composable
internal fun PixelHeart(width: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width, width * 6f / 7f)) {
        val cell = this.size.width / 7f
        HEART.forEach { (x, y) -> drawRect(Rose.Rose, Offset(x * cell, y * cell), Size(cell, cell)) }
    }
}

/** The faint dot grid at the top of the panel, fading out downwards. */
@Composable
internal fun DotGrid(modifier: Modifier = Modifier, spacing: Dp = 11.dp, color: Color = Rose.Dots) {
    Canvas(modifier) {
        val step = spacing.toPx()
        val radius = 1.1.dp.toPx()
        var y = step / 2
        while (y < size.height) {
            val alpha = (1f - y / size.height).coerceIn(0f, 1f)
            var x = step / 2
            while (x < size.width) {
                drawCircle(color.copy(alpha = color.alpha * alpha), radius, Offset(x, y))
                x += step
            }
            y += step
        }
    }
}
