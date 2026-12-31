package com.hermeswebui.android.assistant

import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A file of a group ends up in the phone's downloads as it was. It is taken away again. */
class RoomFilesTest {
    @Test
    fun aFileIsSavedWholeUnderItsNameWithoutSignsAFileCannotHave() {
        assumeTrue(android.os.Build.VERSION.SDK_INT >= 29)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bytes = ByteArray(300_000) { it.toByte() }
        val uri = RoomFiles.write(context, "가짜 계획?.hermes-test", "application/octet-stream", bytes)
        try {
            assertThat(context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }).isEqualTo(bytes)
            context.contentResolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.IS_PENDING), null, null, null)!!.use { row ->
                row.moveToFirst()
                assertThat(row.getString(0)).startsWith("가짜 계획_")
                assertThat(row.getInt(1)).isEqualTo(0)
            }
        } finally {
            context.contentResolver.delete(uri, null, null)
        }
    }
}
