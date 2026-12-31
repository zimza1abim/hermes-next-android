package com.hermeswebui.android.assistant

import android.app.Activity
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * The colours in use, by role. Which values they have is the picked [InkTheme]'s [InkPalette], in the
 * light or dark version the system asks for.
 *
 * Surfaces, back to front: [Backdrop] under the chat list, [Canvas] under a conversation, then [Fill]
 * for anything lying on it (an answer, a quiet button, a group of rows), then [Raised] for anything
 * floating over it (round buttons, the input, menus).
 */
internal object Ink {
    var dark: Boolean by mutableStateOf(false)
        internal set
    val palette: InkPalette get() = HermesThemes.current.palette(dark)

    val Backdrop: Color get() = palette.backdrop
    val Canvas: Color get() = palette.canvas
    val Raised: Color get() = palette.raised
    val Fill: Color get() = palette.fill
    /** A selected or pressed [Fill], and a control that is off. */
    val FillStrong: Color get() = palette.fillStrong
    /** The main action; what is drawn on it is [OnPrimary]. */
    val Primary: Color get() = palette.primary
    val OnPrimary: Color get() = palette.onPrimary
    /** The user's own words, and the text on them. */
    val Mine: Color get() = palette.mine
    val OnMine: Color get() = palette.onMine
    val Text: Color get() = palette.text
    /** Bold text and headings: a step higher contrast than [Text]. */
    val Strong: Color get() = palette.strong
    val Muted: Color get() = palette.muted
    /** Decoration only (chevrons, idle dots): too light to carry text. */
    val Faint: Color get() = palette.faint
    val Hairline: Color get() = palette.hairline
    /** Unread, links and the text selection. */
    val Accent: Color get() = palette.accent
    val Green: Color get() = palette.green
    val GreenFill: Color get() = palette.greenFill
    val Red: Color get() = palette.red
    val RedFill: Color get() = palette.redFill
    val Amber: Color get() = palette.amber
    val Scrim: Color get() = palette.scrim
    /** The soft shadow under [Raised] things. */
    val Shadow: Color get() = if (dark) Color(0x66000000) else Color(0x24000000)
}

/** Whether the app is dark now: as the user picked, else as the phone is. */
@Composable
internal fun isInkDark(): Boolean {
    val context = LocalContext.current
    remember { HermesFonts.preload(context); HermesThemes.preload(context) }
    return HermesThemes.brightness.isDark(isSystemInDarkTheme())
}

/** Under the system's bars, with their icons light or dark from the first frame on; [SyncInkTheme] keeps them so. */
internal fun ComponentActivity.edgeToEdge() {
    HermesThemes.preload(applicationContext)
    val phone = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val clear = android.graphics.Color.TRANSPARENT
    val bars = if (HermesThemes.brightness.isDark(phone)) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
    enableEdgeToEdge(bars, bars)
}

/** Syncs [Ink.dark] and the system bars' icon polarity with [isInkDark]. */
@Composable
internal fun SyncInkTheme(dark: Boolean = isInkDark()) {
    Ink.dark = dark
    val view = LocalView.current
    val sync = {
        (view.context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).run {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    SideEffect { sync() }
    // A change of brightness that reaches a screen while it is behind another one puts the bars back to what its
    // window started with, after the effect above: once more when the change is through, and when it comes up again.
    LaunchedEffect(dark, LocalConfiguration.current) {
        withFrameNanos { }
        sync()
    }
    LifecycleResumeEffect(dark) {
        sync()
        onPauseOrDispose { }
    }
}

/** The Material3 colours of every screen, native or around the WebView, from the same palette; no dynamic colour. */
internal fun inkColorScheme(dark: Boolean, palette: InkPalette = HermesThemes.current.palette(dark)): ColorScheme =
    (if (dark) darkColorScheme() else lightColorScheme()).copy(
        background = palette.canvas,
        onBackground = palette.text,
        surface = palette.fill,
        onSurface = palette.text,
        surfaceVariant = palette.fill,
        onSurfaceVariant = palette.muted,
        surfaceTint = palette.primary,
        surfaceContainerLowest = palette.canvas,
        surfaceContainerLow = palette.raised,
        surfaceContainer = palette.raised,
        surfaceContainerHigh = palette.raised,
        surfaceContainerHighest = palette.fillStrong,
        primary = palette.primary,
        onPrimary = palette.onPrimary,
        primaryContainer = palette.fillStrong,
        onPrimaryContainer = palette.strong,
        secondary = palette.primary,
        onSecondary = palette.onPrimary,
        secondaryContainer = palette.fillStrong,
        onSecondaryContainer = palette.strong,
        tertiary = palette.accent,
        onTertiary = palette.onPrimary,
        outline = palette.faint,
        outlineVariant = palette.hairline,
        error = palette.red,
        onError = if (dark) Color(0xFF1F0505) else Color.White,
        errorContainer = palette.redFill,
        onErrorContainer = palette.red,
    )

/** Large, even corners for Material's own dialogs, menus and sheets, matching the hand-drawn parts. */
private val InkShapes = Shapes(
    extraSmall = RoundedCornerShape(14.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

/** Material's scale without its wide tracking, which Korean and long settings text do not want. */
private fun inkTypography(family: androidx.compose.ui.text.font.FontFamily?) = (if (family == null) Typography() else Typography().inFont(family)).run {
    copy(
        headlineMedium = headlineMedium.copy(letterSpacing = (-0.02).em),
        titleLarge = titleLarge.copy(letterSpacing = (-0.01).em),
        titleMedium = titleMedium.copy(letterSpacing = 0.em),
        titleSmall = titleSmall.copy(letterSpacing = 0.em),
        bodyLarge = bodyLarge.copy(letterSpacing = 0.em),
        bodyMedium = bodyMedium.copy(letterSpacing = 0.em),
        bodySmall = bodySmall.copy(letterSpacing = 0.em),
        labelLarge = labelLarge.copy(letterSpacing = 0.em),
        labelMedium = labelMedium.copy(letterSpacing = 0.em),
        labelSmall = labelSmall.copy(letterSpacing = 0.em),
    )
}

private fun Typography.inFont(family: androidx.compose.ui.text.font.FontFamily) = Typography(
    displayLarge.copy(fontFamily = family), displayMedium.copy(fontFamily = family), displaySmall.copy(fontFamily = family),
    headlineLarge.copy(fontFamily = family), headlineMedium.copy(fontFamily = family), headlineSmall.copy(fontFamily = family),
    titleLarge.copy(fontFamily = family), titleMedium.copy(fontFamily = family), titleSmall.copy(fontFamily = family),
    bodyLarge.copy(fontFamily = family), bodyMedium.copy(fontFamily = family), bodySmall.copy(fontFamily = family),
    labelLarge.copy(fontFamily = family), labelMedium.copy(fontFamily = family), labelSmall.copy(fontFamily = family),
)

/** Material3 in the app's own colours, shapes and picked font; every activity's content goes in it. */
@Composable
internal fun HermesTheme(dark: Boolean = isInkDark(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    // Before anything is drawn, so a screen never shows in the other theme first.
    remember { HermesFonts.preload(context); HermesThemes.preload(context) }
    SyncInkTheme(dark)
    val family = HermesFonts.family
    val typography = remember(family) { inkTypography(family) }
    MaterialThemeInMotion(inkColorScheme(dark), InkShapes, typography) {
        CompositionLocalProvider(
            LocalTextSelectionColors provides TextSelectionColors(handleColor = Ink.Accent, backgroundColor = Ink.Accent.copy(alpha = 0.28f)),
            content = content,
        )
    }
}

/**
 * [HermesTheme] for the hand-drawn chat screens. Their texts name every size themselves, so Material's
 * default line height and tracking must not leak into the ones that name only a size and a colour.
 */
@Composable
internal fun ChatTheme(content: @Composable () -> Unit) = HermesTheme {
    CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = HermesFonts.family), content = content)
}

/**
 * Every text style of the native screens. With a font picked in the app ([HermesFonts]) all of them use
 * it; without one, the phone's own. Read during composition, so a new pick redraws the text.
 */
internal object InkType {
    private val picked get() = HermesFonts.family
    /** The one line a screen opens with. */
    val Display: TextStyle get() = TextStyle(fontFamily = picked, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 34.sp, letterSpacing = (-0.02).em, color = Ink.Strong)
    /** A screen's or a sheet's name. */
    val Title: TextStyle get() = TextStyle(fontFamily = picked, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.01).em, color = Ink.Strong)
    /** A row's first line. */
    val Row: TextStyle get() = TextStyle(fontFamily = picked, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = (-0.01).em, color = Ink.Text)
    val Body: TextStyle get() = TextStyle(fontFamily = picked, fontSize = 16.sp, lineHeight = 24.sp, color = Ink.Text)
    /** A row's second line, notes and hints. */
    val Label: TextStyle get() = TextStyle(fontFamily = picked, fontSize = 14.sp, lineHeight = 19.sp, color = Ink.Muted)
    val Meta: TextStyle get() = TextStyle(fontFamily = picked, fontSize = 12.sp, lineHeight = 16.sp, color = Ink.Muted)
}
