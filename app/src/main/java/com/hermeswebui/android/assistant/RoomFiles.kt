package com.hermeswebui.android.assistant

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import java.io.File
import java.util.concurrent.Executors

/** Files somebody put into a group from the Desktop. The server hands each over whole, inside an answer on the group's own connection. */
internal object RoomFiles {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Saves [file] of [message] to the phone's downloads; [said] gets how that goes, on the main thread. */
    fun save(context: Context, rooms: RoomController, room: RoomRow, message: RoomMessage, file: RoomFile, said: (String) -> Unit) {
        val id = file.id ?: return said("서버가 이 파일을 내주지 않아요")
        rooms.ask("groups.attachment.download", RoomProtocol.attachment(room.id, message.eventId, id, room.profile)) { reply ->
            when {
                reply == null -> said("서버에 닿지 않아요")
                !reply.ok -> said("파일이 서버에 없거나 읽을 수 없어요")
                else -> worker.execute {
                    val saved = runCatching { write(context, file.name, file.mime, RoomProtocol.attachmentBytes(reply.result)!!) }.isSuccess
                    main.post { said(if (saved) "받았어요. 다운로드 폴더에 있어요" else "받지 못했어요") }
                }
            }
        }
    }

    /** Puts [bytes] into the phone's downloads and tells where they are. */
    internal fun write(context: Context, name: String, mime: String?, bytes: ByteArray): Uri {
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // Older Android would ask for all of the storage; the app's own folder needs nothing.
            val folder = checkNotNull(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS))
            return Uri.fromFile(File(folder, safe).apply { writeBytes(bytes) })
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safe)
            put(MediaStore.Downloads.MIME_TYPE, mime ?: "application/octet-stream")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        runCatching {
            checkNotNull(resolver.openOutputStream(uri)).use { it.write(bytes) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        }.onFailure {
            resolver.delete(uri, null, null)
            throw it
        }
        return uri
    }
}
