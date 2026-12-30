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

/** A photo ready to upload: a re-encoded JPEG (no EXIF, so no location) and a small preview. */
internal class PreparedImage(val base64: String, val filename: String, val thumbnail: ImageBitmap)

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

    /** The middle square of a photo as a small JPEG in Base64, for a bot's picture. */
    fun avatar(context: Context, uri: Uri): String {
        val whole = decode(context, uri, MAX_SIDE)
        val side = minOf(whole.width, whole.height)
        val square = Bitmap.createBitmap(whole, (whole.width - side) / 2, (whole.height - side) / 2, side, side)
        val small = if (side > AVATAR_SIDE) Bitmap.createScaledBitmap(square, AVATAR_SIDE, AVATAR_SIDE, true) else square
        // A see-through picture would turn black in a JPEG.
        val flat = Bitmap.createBitmap(small.width, small.height, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(flat).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(small, 0f, 0f, null) }
        val out = ByteArrayOutputStream()
        flat.compress(Bitmap.CompressFormat.JPEG, 90, out)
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
        } finally {
            // If scale returns a new Bitmap or throws, the intermediate decoded Bitmap is recycled.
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
