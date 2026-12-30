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

/** The files of a question as the server names them: `@file:` and a path, quoted when it has spaces. */
internal object FileRefs {
    private const val ONE = "@file:(?:`([^`\n]+)`|\"([^\"\n]+)\"|'([^'\n]+)'|(\\S+))"
    private val ref = Regex(ONE)
    private val atEnd = Regex("(?:\\n$ONE)+\\z")

    /** [prompt] with each of [refs] on a line of its own; one it already names is not named twice. */
    fun add(prompt: String, refs: List<String>): String = (listOf(prompt) + refs.filter { it !in prompt }).joinToString("\n")

    /** [prompt] without the files [add] put there: asked again, they are uploaded again. */
    fun strip(prompt: String): String = prompt.replace(atEnd, "")

    /** What people read: each file by its name. */
    fun shown(text: String): String = ref.replace(text) { match -> "\uD83D\uDCCE " + match.groupValues.drop(1).first { it.isNotEmpty() }.substringAfterLast('/') }
}
