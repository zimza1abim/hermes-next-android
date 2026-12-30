package com.hermeswebui.android.assistant

import android.media.ExifInterface
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AssistantImagesTest {

    @Test
    fun `EXIF orientation maps all 8 rotation and flip combinations accurately`() {
        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_NORMAL)).isEqualTo(0f)
        assertThat(AssistantImages.exifFlipHorizontal(ExifInterface.ORIENTATION_NORMAL)).isFalse()

        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_FLIP_HORIZONTAL)).isEqualTo(0f)
        assertThat(AssistantImages.exifFlipHorizontal(ExifInterface.ORIENTATION_FLIP_HORIZONTAL)).isTrue()

        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_ROTATE_90)).isEqualTo(90f)
        assertThat(AssistantImages.exifFlipHorizontal(ExifInterface.ORIENTATION_ROTATE_90)).isFalse()

        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_ROTATE_180)).isEqualTo(180f)
        assertThat(AssistantImages.exifFlipHorizontal(ExifInterface.ORIENTATION_ROTATE_180)).isFalse()

        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_ROTATE_270)).isEqualTo(270f)
        assertThat(AssistantImages.exifFlipHorizontal(ExifInterface.ORIENTATION_ROTATE_270)).isFalse()

        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_FLIP_VERTICAL)).isEqualTo(180f)
        assertThat(AssistantImages.exifFlipHorizontal(ExifInterface.ORIENTATION_FLIP_VERTICAL)).isTrue()

        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_TRANSPOSE)).isEqualTo(90f)
        assertThat(AssistantImages.exifFlipHorizontal(ExifInterface.ORIENTATION_TRANSPOSE)).isTrue()

        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_TRANSVERSE)).isEqualTo(270f)
        assertThat(AssistantImages.exifFlipHorizontal(ExifInterface.ORIENTATION_TRANSVERSE)).isTrue()
    }

    @Test
    fun `shouldRecycleIntermediate recycles only when transform produced a distinct bitmap`() {
        val original = Any()
        val transformed = Any()
        assertThat(AssistantImages.shouldRecycleIntermediate(original, transformed)).isTrue()
        assertThat(AssistantImages.shouldRecycleIntermediate(original, original)).isFalse()
    }

    @Test
    fun `computeScaledDimensions shrinks oversized images and keeps smaller ones untouched`() {
        assertThat(AssistantImages.computeScaledDimensions(800, 600, 1600)).isNull()
        assertThat(AssistantImages.computeScaledDimensions(1600, 1200, 1600)).isNull()
        assertThat(AssistantImages.computeScaledDimensions(3200, 1600, 1600)).isEqualTo(1600 to 800)
        assertThat(AssistantImages.computeScaledDimensions(1600, 3200, 1600)).isEqualTo(800 to 1600)
    }

    @Test
    fun `picture cache budget clamps to 16MB through 48MB and mediaProxyPath encodes cacheable URL`() {
        assertThat(AssistantController.pictureCacheBytes(64L * 1024 * 1024)).isEqualTo(16 * 1024 * 1024)
        assertThat(AssistantController.pictureCacheBytes(256L * 1024 * 1024)).isEqualTo(32 * 1024 * 1024)
        assertThat(AssistantController.pictureCacheBytes(1024L * 1024 * 1024)).isEqualTo(48 * 1024 * 1024)

        val key = AssistantController.mediaProxyPath("https://example.test/img/photo.png?v=1")
        assertThat(key).isEqualTo("/api/media/proxy?url=https%3A%2F%2Fexample.test%2Fimg%2Fphoto.png%3Fv%3D1")
        assertThat(AssistantController.mediaProxyPath("https://example.test/img/a b.png")).isNull()
        assertThat(AssistantController.mediaProxyPath("file:///etc/passwd")).isNull()
    }

    @Test
    fun `out of sight the app keeps few pictures, and none when Android runs short`() {
        assertThat(AssistantController.pictureBytesKept(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)).isEqualTo(8 * 1024 * 1024)
        assertThat(AssistantController.pictureBytesKept(android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)).isEqualTo(0)
        // On screen the pictures being looked at stay.
        assertThat(AssistantController.pictureBytesKept(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)).isNull()
    }
}
