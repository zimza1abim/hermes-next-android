package com.hermeswebui.android.assistant

import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import java.io.File

/** A font the user can pick: a Galaxy font installed on the phone, by its package. */
data class FontChoice(val id: String, val label: String)

/**
 * The one font of every native Hermes screen. The picked font's file is copied into the app, and
 * [preload] reads it before the first frame is composed, so a screen is never drawn in another font
 * first. No pick means the phone's own font.
 */
object HermesFonts {
    private const val PREFS = "hermes_font"
    private const val KEY_ID = "id"
    private const val KEY_LABEL = "label"
    private const val FILE = "picked-font"
    /** Galaxy fonts (Settings, Font style) are installed as packages under this name. */
    private const val GALAXY_PREFIX = "com.monotype.android.font."

    /** Null is the phone's own font. Compose state, so a new pick redraws every screen showing text. */
    var family: FontFamily? by mutableStateOf(null)
        private set
    var pickedId: String? by mutableStateOf(null)
        private set
    var pickedLabelState: String? by mutableStateOf(null)
        private set
    private var loaded = false
    private val previewCache = android.util.LruCache<String, Typeface>(24)

    /** Reads the picked font from the app's own copy. Synchronous and cheap: call before `setContent`. */
    fun preload(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = prefs.getString(KEY_ID, null) ?: return
        val typeface = runCatching { Typeface.createFromFile(File(context.filesDir, FILE)) }.getOrNull()
        if (typeface == null || typeface == Typeface.DEFAULT) return
        pickedId = id
        pickedLabelState = prefs.getString(KEY_LABEL, null)
        family = FontFamily(typeface)
    }

    fun pickedLabel(context: Context): String? {
        if (pickedId == null) return null
        return pickedLabelState ?: context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LABEL, null)
            .also { pickedLabelState = it }
    }

    /** The Galaxy fonts installed on this phone, by name. Reads the package list: call off the main thread. */
    fun installed(context: Context): List<FontChoice> {
        val manager = context.packageManager
        return runCatching { manager.getInstalledApplications(0) }.getOrDefault(emptyList())
            .filter { it.packageName.startsWith(GALAXY_PREFIX) }
            .map { FontChoice(it.packageName, manager.getApplicationLabel(it).toString().ifBlank { it.packageName.removePrefix(GALAXY_PREFIX) }) }
            .sortedBy { it.label.lowercase() }
    }

    /** The font inside a Galaxy font package, for a preview. Call off the main thread. */
    fun typeface(context: Context, id: String): Typeface? {
        previewCache.get(id)?.let { return it }
        return runCatching {
            val assets = context.createPackageContext(id, 0).assets
            val name = assets.list("fonts").orEmpty().firstOrNull { it.endsWith(".ttf", true) || it.endsWith(".otf", true) } ?: return null
            Typeface.createFromAsset(assets, "fonts/$name")
        }.getOrNull()?.also { previewCache.put(id, it) }
    }

    /**
     * Makes [choice] the app's font (null: the phone's own). Copies the font file into the app, so the
     * next start needs neither the package list nor the font's package. Call off the main thread;
     * returns false when the font could not be read, leaving the current one.
     */
    @Volatile
    internal var stateUpdater: (() -> Unit) -> Unit = { update ->
        val mainLooper = Looper.getMainLooper()
        if (Looper.myLooper() == mainLooper) update() else Handler(mainLooper).post(update)
    }

    internal fun commitStagedFont(staged: File, target: File): Boolean {
        if (staged.renameTo(target)) return true
        staged.delete()
        return false
    }

    /** One pick at a time: two quick taps must not interleave their copies of the same file. */
    @Synchronized
    fun pick(context: Context, choice: FontChoice?): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val file = File(context.filesDir, FILE)
        if (choice == null) {
            prefs.edit().remove(KEY_ID).remove(KEY_LABEL).apply()
            file.delete()
            stateUpdater {
                pickedId = null
                pickedLabelState = null
                family = null
            }
            return true
        }
        val staged = File(context.filesDir, "$FILE.new")
        val copied = try {
            val assets = context.createPackageContext(choice.id, 0).assets
            val name = assets.list("fonts").orEmpty().firstOrNull { it.endsWith(".ttf", true) || it.endsWith(".otf", true) } ?: return false
            assets.open("fonts/$name").use { input -> staged.outputStream().use { input.copyTo(it) } }
            if (!commitStagedFont(staged, file)) return false
            val typeface = Typeface.createFromFile(file)
            if (typeface == null || typeface == Typeface.DEFAULT) return false
            typeface
        } catch (_: Exception) {
            staged.delete()
            return false
        }
        prefs.edit().putString(KEY_ID, choice.id).putString(KEY_LABEL, choice.label).apply()
        val fontFamily = FontFamily(copied)
        stateUpdater {
            pickedId = choice.id
            pickedLabelState = choice.label
            family = fontFamily
        }
        return true
    }
}
