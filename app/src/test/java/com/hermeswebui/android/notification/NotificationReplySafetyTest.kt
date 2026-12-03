package com.hermeswebui.android.notification

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class NotificationReplySafetyTest {
    @Test
    fun `reply action requires authentication on lock screen`() {
        val action = NotificationReplyActions.buildReplyAction(
            label = "Reply",
            hint = "Write a reply",
            pendingIntent = null
        )
        assertThat(action.isAuthenticationRequired).isTrue()
    }

    @Test
    fun `timeout task throwing runtime exception does not kill shared timer`() {
        val firstDone = CountDownLatch(1)
        val secondDone = CountDownLatch(1)

        WebUiNotificationReplyClient.scheduleTimeout(5) {
            firstDone.countDown()
            throw IllegalStateException("simulated disconnect failure")
        }
        assertThat(firstDone.await(2, TimeUnit.SECONDS)).isTrue()

        WebUiNotificationReplyClient.scheduleTimeout(5) {
            secondDone.countDown()
        }
        assertThat(secondDone.await(2, TimeUnit.SECONDS)).isTrue()
    }
}
