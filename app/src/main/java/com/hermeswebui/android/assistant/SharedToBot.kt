package com.hermeswebui.android.assistant

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.hermeswebui.android.data.SharePayload
import com.hermeswebui.android.domain.ShareIntentParser

/** Something another app shared, on its way to a bot: the chats ask which one, and it waits in that chat's field. */
internal object SharedToBot {
    /** The same share for the chats, with the right to read its files; null when [intent] shares nothing. */
    fun forward(context: Context, intent: Intent?): Intent? {
        val share = read(context, intent) ?: return null
        return Intent(context, ChatActivity::class.java).setAction(Intent.ACTION_SEND_MULTIPLE.takeIf { share.fileUris.size > 1 } ?: Intent.ACTION_SEND).apply {
            type = intent?.type
            share.sharedText?.let { putExtra(Intent.EXTRA_TEXT, it) }
            if (share.fileUris.size > 1) putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(share.fileUris))
            else share.fileUris.firstOrNull()?.let { putExtra(Intent.EXTRA_STREAM, it) }
            if (share.fileUris.isNotEmpty()) {
                clipData = ClipData.newRawUri(null, share.fileUris.first()).also { clip -> share.fileUris.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    fun read(context: Context, intent: Intent?): SharePayload? {
        val share = runCatching { ShareIntentParser().parse(intent) }.getOrNull() ?: return null
        val files = share.fileUris.filter { isForeign(it.scheme, it.authority, context.packageName) }
        val text = share.sharedText?.takeIf { it.isNotBlank() }?.take(MAX_TEXT)
        return if (text == null && files.isEmpty()) null else SharePayload(text, files)
    }

    /** Only what another app hands over: a path or one of this app's own files would be read with this app's rights. */
    fun isForeign(scheme: String?, authority: String?, packageName: String): Boolean =
        scheme == ContentResolver.SCHEME_CONTENT && !authority.isNullOrEmpty() && authority.substringAfterLast('@') != packageName &&
            !authority.substringAfterLast('@').startsWith("$packageName.")

    fun isPhoto(context: Context, uri: Uri): Boolean = context.contentResolver.getType(uri)?.startsWith("image/") == true

    /** What is shared goes after what was already typed. */
    fun joined(draft: String, shared: String): String = if (draft.isBlank()) shared else draft.trimEnd() + "\n\n" + shared

    private const val MAX_TEXT = 100_000
}

/**
 * What a question refers to as the server names it: `@file:`, `@folder:` or `@url:` and where it is, quoted when it
 * has spaces. The server keeps the question with all it read there written under it, for the model alone.
 */
internal object FileRefs {
    private const val ONE = "@file:(?:`([^`\n]+)`|\"([^\"\n]+)\"|'([^'\n]+)'|(\\S+))"
    private val atEnd = Regex("(?:\\n$ONE)+\\z")
    private val any = Regex("(?<![\\p{L}\\p{N}_/])@(file|folder|url):(?:`([^`\n]+)`|\"([^\"\n]+)\"|'([^'\n]+)'|(\\S+))")
    private val reference = Regex("(?<![\\p{L}\\p{N}_/])@(?:(?:diff|staged)\\b|[A-Za-z][\\w-]*:\\S)")
    /** How what the server adds begins (`agent/context_references.py`); the same line over anything else is the user's own. */
    private val added = Regex("(?:^|\n)--- (?:Attached Context ---\\s*\n(?:📄|🧾|📎|📁|🌐|📌) \\S.*?(?: \\(| — )|Context Warnings ---\\s*\n- \\S.*?: )")

    /** [prompt] with each of [refs] on a line of its own; one it already names is not named twice. */
    fun add(prompt: String, refs: List<String>): String = (listOf(prompt) + refs.filter { it !in prompt }).joinToString("\n")

    /** [prompt] without the files [add] put there: asked again, they are uploaded again. */
    fun strip(prompt: String): String = prompt.replace(atEnd, "")

    /** What a routine's run is told before its task, and what time it is; that is for the model alone. */
    private const val ROUTINE = "[IMPORTANT: You are running as a scheduled cron job."
    private val runTime = Regex("^\\[CURRENT RUN TIME: [^\\]]*]\\s*")

    /** A routine's [text] without that: the task as it was written, or nothing when all there is of it is cut off before the task. */
    fun task(text: String): String {
        if (!text.startsWith(ROUTINE)) return text
        return text.substringAfter("]\n\n", "").trimStart().replace(runTime, "")
    }

    /** The question as it was asked, without what the server read for it. */
    fun typed(stored: String): String {
        // What the app added for the bot was not said by anybody either.
        val text = task(stored).substringBefore(DiscoverTalk.ADDED)
        val at = added.find(text)?.range?.first ?: return text
        // Only something referred to can have been read.
        return if (reference.containsMatchIn(text.substring(0, at))) text.substring(0, at).trimEnd() else text
    }

    /** What people read: the question as it was asked, each file by its name and each link as the link it is. */
    fun shown(text: String): String = any.replace(typed(text)) { match ->
        val bare = match.groupValues[5]
        val value = bare.ifEmpty { match.groupValues.subList(2, 5).first { it.isNotEmpty() } }.let { if (bare.isEmpty()) it else it.trimEnd(*PUNCTUATION) }
        val rest = if (bare.isEmpty()) "" else bare.substring(value.length)
        when (match.groupValues[1]) {
            "url" -> value
            "folder" -> "\uD83D\uDCC1 " + value.trimEnd('/').substringAfterLast('/')
            else -> "\uD83D\uDCCE " + value.substringAfterLast('/')
        } + rest
    }

    /** Whether the server's [kept] question is the one that was [sent]: it may name a file shorter and has more under it. */
    fun same(kept: String, sent: String): Boolean = kept.trim() == sent.trim() || shown(kept).trim() == shown(sent).trim()

    private val PUNCTUATION = charArrayOf(',', '.', ';', '!', '?')
}
