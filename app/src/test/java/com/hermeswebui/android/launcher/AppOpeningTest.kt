package com.hermeswebui.android.launcher

import android.content.Intent
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppOpeningTest {
    @Test
    fun `opening the app is plain whoever opens it`() {
        assertThat(AppOpening.isPlain(Intent.ACTION_MAIN, hasData = false)).isTrue()
        // An installer's "Open" after an update names no action.
        assertThat(AppOpening.isPlain(null, hasData = false)).isTrue()
    }

    @Test
    fun `a link, a shared text and an alert ask for something`() {
        assertThat(AppOpening.isPlain(null, hasData = true)).isFalse()
        assertThat(AppOpening.isPlain(Intent.ACTION_VIEW, hasData = true)).isFalse()
        assertThat(AppOpening.isPlain(Intent.ACTION_SEND, hasData = false)).isFalse()
        assertThat(AppOpening.isPlain("com.hermeswebui.android.action.OPEN_WEBAPP", hasData = false)).isFalse()
    }
}
