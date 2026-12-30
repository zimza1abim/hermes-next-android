package com.hermeswebui.android.assistant

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.hermeswebui.android.R

/** Every colour of one theme in one brightness; [Ink] names what each is for. */
@Immutable
internal data class InkPalette(
    val backdrop: Color,
    val canvas: Color,
    val raised: Color,
    val fill: Color,
    val fillStrong: Color,
    val primary: Color,
    val onPrimary: Color,
    val mine: Color,
    val onMine: Color,
    val text: Color,
    val strong: Color,
    val muted: Color,
    val faint: Color,
    val hairline: Color,
    val accent: Color,
    val green: Color,
    val greenFill: Color,
    val red: Color,
    val redFill: Color,
    val amber: Color,
    val scrim: Color,
    val code: CodePalette,
)

/** The code pane, dark in light mode too. */
@Immutable
internal data class CodePalette(
    val back: Color, val text: Color, val dim: Color, val gutter: Color,
    val comment: Color, val string: Color, val number: Color, val keyword: Color,
)

/** The call screen is always dark, so it takes only its light from the theme: the accent of a bot without a picture and its tints. */
@Immutable
internal data class CallPalette(val accent: Color, val light: Color, val highlight: Color, val secondary: Color)

private val MonoCode = CodePalette(
    back = Color(0xFF161618), text = Color(0xFFEDEDF0), dim = Color(0xFFA6A6AD), gutter = Color(0xFF6B6B73),
    comment = Color(0xFF85858E), string = Color(0xFF9BE3B4), number = Color(0xFFFFC470), keyword = Color(0xFF8FBCFF),
)

private val RoseCode = CodePalette(
    back = Color(0xFF2E1F2A), text = Color(0xFFF6E7EE), dim = Color(0xFFC9A9BA), gutter = Color(0xFF7D6071),
    comment = Color(0xFF9C8191), string = Color(0xFFF7C59F), number = Color(0xFFB9E3C6), keyword = Color(0xFFF59CC4),
)

private val MonoLight = InkPalette(
    backdrop = Color(0xFFF5F5F4), canvas = Color(0xFFFCFCFC), raised = Color(0xFFFFFFFF), fill = Color(0xFFF1F1F0), fillStrong = Color(0xFFE1E1DF),
    primary = Color(0xFF0B0B0B), onPrimary = Color(0xFFFFFFFF), mine = Color(0xFF0B0B0B), onMine = Color(0xFFFFFFFF),
    text = Color(0xFF141414), strong = Color(0xFF000000), muted = Color(0xFF606063), faint = Color(0xFFB4B4B6), hairline = Color(0xFFE6E6E4),
    accent = Color(0xFF0A62EB), green = Color(0xFF0B7A47), greenFill = Color(0xFFE2F4EA),
    red = Color(0xFFC9291C), redFill = Color(0xFFFCE9E7), amber = Color(0xFFF08C00), scrim = Color(0x52000000), code = MonoCode,
)

private val MonoDark = InkPalette(
    backdrop = Color(0xFF000000), canvas = Color(0xFF0D0D0E), raised = Color(0xFF242427), fill = Color(0xFF1C1C1E), fillStrong = Color(0xFF303034),
    primary = Color(0xFFF5F5F5), onPrimary = Color(0xFF0B0B0B), mine = Color(0xFFF5F5F5), onMine = Color(0xFF0B0B0B),
    text = Color(0xFFECECEE), strong = Color(0xFFFFFFFF), muted = Color(0xFFA3A3A8), faint = Color(0xFF66666C), hairline = Color(0xFF2E2E32),
    accent = Color(0xFF5BA2FF), green = Color(0xFF4CCB87), greenFill = Color(0xFF14301F),
    red = Color(0xFFFF7A70), redFill = Color(0xFF3A1714), amber = Color(0xFFFFB340), scrim = Color(0x99000000), code = MonoCode,
)

/** The app's original pink, value for value where the role is the same one. */
private val RoseLight = InkPalette(
    backdrop = Color(0xFFFDF3F8), canvas = Color(0xFFFFF9FC), raised = Color(0xFFFFFCFD), fill = Color(0xFFFAEDF3), fillStrong = Color(0xFFF3D5E3),
    primary = Color(0xFFB04F7D), onPrimary = Color(0xFFFFFFFF), mine = Color(0xFFF9E1ED), onMine = Color(0xFF643C50),
    text = Color(0xFF643C50), strong = Color(0xFF4A2638), muted = Color(0xFF7B566A), faint = Color(0xFFE8A1C0), hairline = Color(0xFFEED6E2),
    accent = Color(0xFF8E3F66), green = Color(0xFF2C7350), greenFill = Color(0xFFE3F3EA),
    red = Color(0xFFBA1A1A), redFill = Color(0xFFFDE7E7), amber = Color(0xFFE8A1C0), scrim = Color(0x385C3448), code = RoseCode,
)

private val RoseDark = InkPalette(
    backdrop = Color(0xFF140D11), canvas = Color(0xFF1A1216), raised = Color(0xFF33232C), fill = Color(0xFF2E1F27), fillStrong = Color(0xFF46303C),
    primary = Color(0xFFB04F7D), onPrimary = Color(0xFFFFFFFF), mine = Color(0xFF3D2533), onMine = Color(0xFFEBD5DF),
    text = Color(0xFFEBD5DF), strong = Color(0xFFFFF0F6), muted = Color(0xFFB896A7), faint = Color(0xFFB86D90), hairline = Color(0xFF46303C),
    accent = Color(0xFFF2A9C9), green = Color(0xFF6FC296), greenFill = Color(0xFF1E3329),
    red = Color(0xFFFF8A84), redFill = Color(0xFF44191F), amber = Color(0xFFB86D90), scrim = Color(0x99080406), code = RoseCode,
)

/** The colour themes the user can pick from. [id] is what is stored. */
internal enum class InkTheme(
    val id: String,
    @param:StringRes val label: Int,
    @param:StringRes val detail: Int,
    private val light: InkPalette,
    private val dark: InkPalette,
    val call: CallPalette,
) {
    MONO(
        "mono", R.string.theme_mono, R.string.theme_mono_detail, MonoLight, MonoDark,
        CallPalette(accent = Color(0xFF2F6BFF), light = Color(0xFF8DAEFF), highlight = Color(0xFFBCD0FF), secondary = Color(0xFF70F5C4)),
    ),
    ROSE(
        "rose", R.string.theme_rose, R.string.theme_rose_detail, RoseLight, RoseDark,
        CallPalette(accent = Color(0xFFB04F7D), light = Color(0xFFE8A1C0), highlight = Color(0xFFF3BED4), secondary = Color(0xFF977CBD)),
    );

    fun palette(dark: Boolean): InkPalette = if (dark) this.dark else light

    companion object {
        fun byId(id: String?): InkTheme = entries.firstOrNull { it.id == id } ?: MONO
    }
}

/** Light or dark, as the phone is or as the user wants this app to be. [id] is what is stored. */
internal enum class Brightness(val id: String, @param:StringRes val label: Int) {
    PHONE("phone", R.string.brightness_phone),
    LIGHT("light", R.string.brightness_light),
    DARK("dark", R.string.brightness_dark);

    fun isDark(phoneIsDark: Boolean): Boolean = when (this) {
        PHONE -> phoneIsDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun byId(id: String?): Brightness = entries.firstOrNull { it.id == id } ?: PHONE
    }
}

/** The picked colour theme and brightness of every native screen, kept across starts like the picked font ([HermesFonts]). */
internal object HermesThemes {
    private const val PREFS = "hermes_theme"
    private const val KEY = "theme"
    private const val KEY_BRIGHTNESS = "brightness"

    /** Compose state, so a new pick redraws every screen at once. */
    var current: InkTheme by mutableStateOf(InkTheme.MONO)
        internal set
    var brightness: Brightness by mutableStateOf(Brightness.PHONE)
        internal set
    private var loaded = false

    /** Reads the stored pick, once per process. Synchronous and cheap: call before anything is drawn. */
    fun preload(context: Context): InkTheme {
        if (!loaded) {
            loaded = true
            val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            current = InkTheme.byId(stored.getString(KEY, null))
            brightness = Brightness.byId(stored.getString(KEY_BRIGHTNESS, null))
        }
        return current
    }

    /**
     * From Android 12 on the system is told too: it draws the app's first moment, and a page of the server follows it.
     * Before that only the app's own screens can differ from the phone.
     */
    fun pick(context: Context, brightness: Brightness) {
        preload(context)
        this.brightness = brightness
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_BRIGHTNESS, brightness.id).apply()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
                when (brightness) {
                    Brightness.PHONE -> UiModeManager.MODE_NIGHT_AUTO
                    Brightness.LIGHT -> UiModeManager.MODE_NIGHT_NO
                    Brightness.DARK -> UiModeManager.MODE_NIGHT_YES
                },
            )
        }
    }

    fun pick(context: Context, theme: InkTheme) {
        preload(context)
        current = theme
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, theme.id).apply()
    }
}
