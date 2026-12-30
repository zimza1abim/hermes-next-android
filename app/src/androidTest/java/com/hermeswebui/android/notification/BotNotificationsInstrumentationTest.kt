package com.hermeswebui.android.notification

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.app.NotificationCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.BotDirectory
import com.hermeswebui.android.assistant.ProfileRow
import com.hermeswebui.android.assistant.ChatActivity
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A finished answer looks like a message from the bot that wrote it. */
@RunWith(AndroidJUnit4::class)
class BotNotificationsInstrumentationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun roster() {
        BotDirectory.keep(context, listOf(ProfileRow("default", "Hermes", own = true), ProfileRow("abd2-122", "김아무개"), ProfileRow("nova", "Nova")))
        BotDirectory.avatarFile(context, "nova").delete()
        val file = BotDirectory.avatarFile(context, "abd2-122")
        file.parentFile!!.mkdirs()
        file.outputStream().use { Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun build(profile: String, text: String = "가격표를 정리했어요"): Notification {
        val builder = NotificationCompat.Builder(context, "test").setSmallIcon(R.drawable.ic_notification)
        BotNotifications.dress(context, builder, BotNotifications.identity(context, profile), text, at = 1_000)
        return builder.build()
    }

    @Test
    fun theBotIsTheSenderWithItsNameAndPicture() {
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(build("abd2-122"))!!
        val message = style.messages.single()
        assertThat(message.text.toString()).isEqualTo("가격표를 정리했어요")
        assertThat(message.person!!.name.toString()).isEqualTo("김아무개")
        assertThat(message.person!!.icon).isNotNull()
        val round = BotNotifications.round(BotNotifications.identity(context, "abd2-122"))
        assertThat(round.width).isEqualTo(round.height)
        assertThat(round.getPixel(round.width / 2, round.height / 2)).isEqualTo(Color.RED)
        assertThat(Color.alpha(round.getPixel(0, 0))).isEqualTo(0)
    }

    @Test
    fun itBelongsToAPublishedConversationThatOpensTheBot() {
        val notification = build("abd2-122")
        assertThat(NotificationCompat.getShortcutId(notification)).isEqualTo("bot:abd2-122")
        val shortcut = ShortcutManagerCompat.getDynamicShortcuts(context).single { it.id == "bot:abd2-122" }
        assertThat(shortcut.shortLabel.toString()).isEqualTo("김아무개")
        assertThat(shortcut.intent.getStringExtra(ChatActivity.EXTRA_BOT)).isEqualTo("abd2-122")
    }

    @Test
    fun aBotWithoutAPictureHasItsDrawnFaceAndTheMainBotItsOwn() {
        val nova = BotNotifications.identity(context, "nova")
        val main = BotNotifications.identity(context, "default")
        assertThat(nova.name).isEqualTo("Nova")
        assertThat(main.name).isEqualTo("Hermes")
        // The middle of the face is the bot's colour, not the empty ground.
        val ground = nova.picture.getPixel(1, 1)
        val low = (nova.picture.height * 0.68f).toInt()
        assertThat(nova.picture.getPixel(nova.picture.width / 2, low)).isNotEqualTo(ground)
        assertThat(nova.picture.getPixel(nova.picture.width / 2, low)).isNotEqualTo(main.picture.getPixel(main.picture.width / 2, low))
    }

    @Test
    fun aGroupShowsWhoWroteLastAndEveryLineItsOwnBot() {
        val builder = NotificationCompat.Builder(context, "test").setSmallIcon(R.drawable.ic_notification)
        val nova = BotNotifications.identity(context, "nova")
        val kim = BotNotifications.identity(context, "abd2-122")
        BotNotifications.dressGroup(context, builder, "제품 회의", listOf(BotLine(nova, "가격은요?", 1), BotLine(kim, "정리했어요", 2)))
        val notification = builder.build()
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)!!
        assertThat(style.conversationTitle.toString()).isEqualTo("제품 회의")
        assertThat(style.isGroupConversation).isTrue()
        assertThat(style.messages.map { it.person!!.name.toString() }).containsExactly("Nova", "김아무개").inOrder()
        assertThat(style.messages.all { it.person!!.icon != null }).isTrue()
        // The picture of the conversation is the one of the bot that wrote last.
        assertThat(NotificationCompat.getShortcutId(notification)).isEqualTo("bot:abd2-122")
    }

    @Test
    fun aGroupsWordsAreNotNamedWithPreviewsOffAndABotOfAnotherMachineStillHasAFace() {
        val builder = NotificationCompat.Builder(context, "test").setSmallIcon(R.drawable.ic_notification)
        val mac = BotNotifications.stranger("맥북 봇")
        BotNotifications.dressGroup(context, builder, null, listOf(BotLine(mac, "새 그룹 메시지", 1)))
        val notification = builder.build()
        assertThat(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)!!.conversationTitle).isNull()
        assertThat(notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()).contains("맥북 봇")
        assertThat(notification.getLargeIcon()).isNotNull()
        assertThat(NotificationCompat.getShortcutId(notification)).isNull()
        assertThat(ShortcutManagerCompat.getDynamicShortcuts(context).none { it.id.startsWith("bot:peer") }).isTrue()
    }

    @Test
    fun aProfileNeverSeenGoesByItsOwnName() {
        assertThat(BotNotifications.identity(context, "patch-pilot").name).isEqualTo("patch-pilot")
    }
}
