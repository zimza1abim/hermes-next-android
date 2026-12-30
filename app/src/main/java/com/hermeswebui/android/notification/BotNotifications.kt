package com.hermeswebui.android.notification

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.BotDirectory
import com.hermeswebui.android.assistant.ChatActivity
import com.hermeswebui.android.assistant.markPicture
import com.hermeswebui.android.launcher.AppShortcuts

/**
 * The bot a notification is from: its profile, the name people know it by, and its picture, square. One that is
 * not [here] is of another machine: it has no chats and no page on this phone.
 */
internal class BotIdentity(val profile: String, val name: String, val picture: Bitmap, val here: Boolean = true)

/** Something a bot said, and when. */
internal class BotLine(val bot: BotIdentity, val text: CharSequence, val at: Long)

/**
 * Notifications that come from a bot look like a message from it: its picture where the app's icon would
 * be, its name on top. Android shows that for a message style whose sender has a published conversation
 * shortcut, so each bot gets one, ranked behind the app's own shortcuts.
 */
internal object BotNotifications {
    private const val PICTURE = 192
    /** An adaptive icon shows the middle two thirds of its picture. */
    private const val ADAPTIVE = PICTURE * 3 / 2
    private const val RANK = 20
    private const val TAG = "HermesBotNotice"

    private class Kept(val stamp: Long, val name: String, val bot: BotIdentity)
    private val kept = mutableMapOf<String, Kept>()
    /** What each published shortcut shows, so it is pushed again only when that changed. */
    private val pushed = mutableMapOf<String, Pair<Long, String>>()

    fun shortcutId(profile: String): String = "bot:$profile"

    fun identity(context: Context, profile: String): BotIdentity {
        val file = BotDirectory.avatarFile(context, profile)
        val stamp = file.lastModified()
        val name = BotDirectory.title(context, profile)
        kept[profile]?.takeIf { it.stamp == stamp && it.name == name }?.let { return it.bot }
        val picture = decode(file) ?: markPicture(profile.takeUnless { BotDirectory.isOwn(context, it) }, PICTURE).asAndroidBitmap()
        return BotIdentity(profile, name, picture).also { kept[profile] = Kept(stamp, name, it) }
    }

    /** A bot of another machine, with the face its name gives it. */
    fun stranger(name: String): BotIdentity = BotIdentity("peer:$name", name, markPicture(name, PICTURE).asAndroidBitmap(), here = false)

    private fun decode(file: java.io.File): Bitmap? = runCatching {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PICTURE) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.let(::square)
    }.getOrNull()

    /** The middle of [source] as a square, as the app crops it. */
    private fun square(source: Bitmap): Bitmap = drawn(PICTURE) { canvas, paint ->
        paint.shader = cover(source, PICTURE, 0f)
        canvas.drawRect(0f, 0f, PICTURE.toFloat(), PICTURE.toFloat(), paint)
    }

    /** [bot]'s picture as the circle it is everywhere in the app. */
    fun round(bot: BotIdentity): Bitmap = drawn(PICTURE) { canvas, paint ->
        paint.shader = cover(bot.picture, PICTURE, 0f)
        canvas.drawCircle(PICTURE / 2f, PICTURE / 2f, PICTURE / 2f, paint)
    }

    private fun adaptive(bot: BotIdentity): Bitmap = drawn(ADAPTIVE) { canvas, paint ->
        // The rim outside the shown part repeats the picture's edge.
        paint.shader = cover(bot.picture, PICTURE, (ADAPTIVE - PICTURE) / 2f)
        canvas.drawRect(0f, 0f, ADAPTIVE.toFloat(), ADAPTIVE.toFloat(), paint)
    }

    private fun cover(source: Bitmap, size: Int, inset: Float) = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        val scale = size / minOf(source.width, source.height).toFloat()
        setLocalMatrix(Matrix().apply {
            setScale(scale, scale)
            postTranslate(inset + (size - source.width * scale) / 2, inset + (size - source.height * scale) / 2)
        })
    }

    private inline fun drawn(size: Int, draw: (Canvas, Paint) -> Unit): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { draw(Canvas(it), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)) }

    /** Makes [builder] a message with [text] from [bot], sent [at]. */
    fun dress(context: Context, builder: NotificationCompat.Builder, bot: BotIdentity, text: CharSequence, at: Long = System.currentTimeMillis()) {
        val round = round(bot)
        val person = person(bot, round)
        val me = Person.Builder().setName(context.getString(R.string.notification_me)).build()
        builder.setContentTitle(bot.name)
            .setContentText(text)
            .setStyle(NotificationCompat.MessagingStyle(me).addMessage(text, at, person))
        // Conversations with a shortcut show the sender's picture by themselves from Android 11 on.
        builder.setLargeIcon(round.takeIf { Build.VERSION.SDK_INT < Build.VERSION_CODES.R })
        if (publish(context, bot, person)) builder.setShortcutId(shortcutId(bot.profile)).setLocusId(LocusIdCompat(shortcutId(bot.profile)))
    }

    private fun person(bot: BotIdentity, round: Bitmap = round(bot)): Person =
        Person.Builder().setKey(shortcutId(bot.profile)).setName(bot.name).setIcon(IconCompat.createWithBitmap(round)).build()

    /**
     * Makes [builder] the latest words of a group chat. A group has no picture of its own, so it shows the one of
     * the bot that wrote last; every line has its own bot's. [room] is null when nothing of the chat may be shown.
     */
    fun dressGroup(context: Context, builder: NotificationCompat.Builder, room: String?, lines: List<BotLine>) {
        val last = lines.last().bot
        val people = lines.map { it.bot }.distinctBy { it.profile }.associate { it.profile to person(it) }
        val me = Person.Builder().setName(context.getString(R.string.notification_me)).build()
        val style = NotificationCompat.MessagingStyle(me)
        if (room != null) style.setConversationTitle(room).setGroupConversation(true)
        lines.forEach { style.addMessage(it.text, it.at, people.getValue(it.bot.profile)) }
        builder.setContentTitle(room ?: last.name).setContentText(if (room != null) "${last.name}: ${lines.last().text}" else lines.last().text).setStyle(style)
        val published = last.here && publish(context, last, people.getValue(last.profile))
        if (published) builder.setShortcutId(shortcutId(last.profile))
        // Without a shortcut nothing else would show whose words these are.
        builder.setLargeIcon(round(last).takeIf { !published || Build.VERSION.SDK_INT < Build.VERSION_CODES.R })
    }

    private fun publish(context: Context, bot: BotIdentity, person: Person): Boolean = try {
        val id = shortcutId(bot.profile)
        val shows = BotDirectory.avatarFile(context, bot.profile).lastModified() to bot.name
        // Android may have dropped it since: the app's own shortcuts are published anew at times.
        val there = pushed[id] == shows && ShortcutManagerCompat.getDynamicShortcuts(context).any { it.id == id }
        there || ShortcutManagerCompat.pushDynamicShortcut(
            context,
            ShortcutInfoCompat.Builder(context, id)
                .setShortLabel(bot.name)
                .setLongLived(true)
                .setPerson(person)
                .setLocusId(LocusIdCompat(id))
                .setIcon(IconCompat.createWithAdaptiveBitmap(adaptive(bot)))
                .setIntent(Intent(Intent.ACTION_VIEW, AppShortcuts.CHATS_URI).setClass(context, ChatActivity::class.java).putExtra(ChatActivity.EXTRA_BOT, bot.profile))
                .setRank(RANK)
                .build(),
        ).also { if (it) pushed[id] = shows }
    } catch (exception: RuntimeException) {
        Log.w(TAG, "Could not publish a bot's shortcut", exception)
        false
    }
}
