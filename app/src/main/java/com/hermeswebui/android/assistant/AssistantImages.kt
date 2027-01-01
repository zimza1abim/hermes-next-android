package com.hermeswebui.android.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream

/**
 * A photo ready to upload: a re-encoded JPEG (no EXIF, so no location) and a small preview. With [mime] it is a file
 * of another kind, which goes as it is.
 */
internal class PreparedImage(val base64: String, val filename: String, val thumbnail: ImageBitmap, val mime: String? = null)

internal object AssistantImages {
    /** The long side the model gets; enough to read text in a photo, small enough for one socket frame. */
    private const val MAX_SIDE = 1600
    private const val THUMB_SIDE = 256
    private const val QUALITY = 85
    private const val AVATAR_SIDE = 512

    fun prepare(context: Context, uri: Uri): PreparedImage {
        val bitmap = decode(context, uri, MAX_SIDE)
        var thumb: Bitmap? = null
        try {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
            thumb = scale(bitmap, THUMB_SIDE)
            return PreparedImage(
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP),
                "photo-${System.currentTimeMillis()}.jpg",
                thumb.asImageBitmap(),
            )
        } finally {
            if (thumb !== bitmap) bitmap.recycle()
        }
    }

    /** Everything of one question goes out at once, and the socket holds 16 MB: this much of files, before Base64. */
    const val MAX_FILE_BYTES = 8 * 1024 * 1024

    /** Whether a file whose Base64 is [next] long still fits beside those already waiting. */
    fun fits(waiting: List<Int>, next: Int): Boolean = waiting.sumOf { it.toLong() } + next <= MAX_FILE_BYTES * 4L / 3 + 4

    /** A shared file as it is. Fails when it cannot be read or is too large. */
    fun file(context: Context, uri: Uri): PreparedImage {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?.substringAfterLast('/')?.trim()?.takeIf { it.isNotEmpty() }?.take(120) ?: "file"
        val bytes = requireNotNull(resolver.openInputStream(uri)).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(out.size() + count <= MAX_FILE_BYTES) { "too large" }
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
        require(bytes.isNotEmpty()) { "empty" }
        return PreparedImage(Base64.encodeToString(bytes, Base64.NO_WRAP), name, label(name), resolver.getType(uri) ?: "application/octet-stream")
    }

    /** A file has no picture: its kind stands in for one. */
    private fun label(name: String): ImageBitmap {
        val bitmap = Bitmap.createBitmap(THUMB_SIDE, THUMB_SIDE, Bitmap.Config.ARGB_8888)
        val kind = name.substringAfterLast('.', "").uppercase().take(4).ifEmpty { "\uD83D\uDCC4" }
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF3A3A3C.toInt(); textAlign = android.graphics.Paint.Align.CENTER; textSize = THUMB_SIDE * 0.28f; isFakeBoldText = true
        }
        android.graphics.Canvas(bitmap).apply {
            drawColor(0xFFE9E9EC.toInt())
            drawText(kind, THUMB_SIDE / 2f, THUMB_SIDE / 2f - (paint.ascent() + paint.descent()) / 2, paint)
        }
        return bitmap.asImageBitmap()
    }

    /** The middle square of a photo as a small JPEG in Base64, for a bot's picture. */
    fun avatar(context: Context, uri: Uri): String {
        val whole = decode(context, uri, MAX_SIDE)
        val side = minOf(whole.width, whole.height)
        // Drawn at once from the whole picture into the small one, with nothing large in between.
        val small = minOf(side, AVATAR_SIDE)
        val flat = Bitmap.createBitmap(small, small, Bitmap.Config.ARGB_8888)
        try {
            val left = (whole.width - side) / 2
            val top = (whole.height - side) / 2
            android.graphics.Canvas(flat).apply {
                // A see-through picture would turn black in a JPEG.
                drawColor(android.graphics.Color.WHITE)
                drawBitmap(whole, android.graphics.Rect(left, top, left + side, top + side), android.graphics.Rect(0, 0, small, small), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            }
        } finally {
            whole.recycle()
        }
        val out = ByteArrayOutputStream()
        flat.compress(Bitmap.CompressFormat.JPEG, 90, out)
        flat.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** Decodes already shrunk; ImageDecoder also applies the EXIF rotation. */
    private fun decode(context: Context, uri: Uri, maxSide: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val (w, h) = info.size.width to info.size.height
                val factor = maxOf(w, h).toFloat() / maxSide
                if (factor > 1f) decoder.setTargetSize((w / factor).toInt().coerceAtLeast(1), (h / factor).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("Unreadable image")
        val scaled = try {
            scale(decoded, maxSide)
        } catch (failed: Throwable) {
            decoded.recycle()
            throw failed
        }
        if (scaled !== decoded) decoded.recycle()
        return applyExifOrientation(scaled, orientation)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val degrees = exifRotationDegrees(orientation)
        val flipH = exifFlipHorizontal(orientation)
        if (degrees == 0f && !flipH) return bitmap
        val matrix = Matrix().apply {
            if (flipH) postScale(-1f, 1f)
            if (degrees != 0f) postRotate(degrees)
        }
        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (transformed !== bitmap) bitmap.recycle()
        return transformed
    }

    internal fun exifRotationDegrees(orientation: Int): Float = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90f
        ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f
        ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270f
        else -> 0f
    }

    internal fun exifFlipHorizontal(orientation: Int): Boolean = when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
        ExifInterface.ORIENTATION_TRANSPOSE,
        ExifInterface.ORIENTATION_TRANSVERSE,
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> true
        else -> false
    }

    internal fun shouldRecycleIntermediate(original: Any, result: Any): Boolean = original !== result

    internal fun computeScaledDimensions(width: Int, height: Int, maxSide: Int): Pair<Int, Int>? {
        val factor = maxOf(width, height).toFloat() / maxSide
        if (factor <= 1f) return null
        return (width / factor).toInt().coerceAtLeast(1) to (height / factor).toInt().coerceAtLeast(1)
    }

    private fun scale(bitmap: Bitmap, maxSide: Int): Bitmap {
        val (w, h) = computeScaledDimensions(bitmap.width, bitmap.height, maxSide) ?: return bitmap
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }
}
