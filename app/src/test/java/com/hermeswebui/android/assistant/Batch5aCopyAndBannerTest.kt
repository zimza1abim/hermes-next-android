package com.hermeswebui.android.assistant

import com.hermeswebui.android.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Batch5aCopyAndBannerTest {

    private val testStrings = StringResolver { id, args ->
        val raw = when (id) {
            R.string.chat_tab_all -> "전체"
            R.string.chat_section_bot -> "봇 대화"
            R.string.chat_section_room -> "그룹 대화"
            R.string.chat_section_app -> "앱 대화"
            R.string.chat_section_cron -> "예약 작업"
            R.string.chat_tag_bot -> "봇"
            R.string.chat_tag_cron -> "예약"
            R.string.chat_tag_room -> "그룹"
            R.string.chat_platform_telegram -> "텔레그램"
            R.string.chat_platform_discord -> "디스코드"
            R.string.chat_platform_slack -> "슬랙"
            R.string.chat_platform_whatsapp -> "왓츠앱"
            R.string.chat_platform_email -> "이메일"
            R.string.chat_platform_sms -> "문자"
            R.string.assistant_banner_signed_out -> "Hermes 앱에서 다시 로그인해 주세요"
            R.string.assistant_banner_signed_out_step1 -> "1. 앱 열기를 눌러 로그인 상태를 확인하세요"
            R.string.assistant_banner_signed_out_step2 -> "2. 로그인 뒤 이 화면으로 돌아오면 자동으로 다시 연결돼요"
            R.string.assistant_banner_open_app -> "앱 열기"
            R.string.assistant_banner_unsupported -> "공식 Hermes Webapp 서버에서만 쓸 수 있어요"
            R.string.assistant_banner_unsupported_step1 -> "1. 설정의 서버 주소가 공식 Hermes Webapp인지 확인하세요"
            R.string.assistant_banner_unsupported_step2 -> "2. 서버가 최신 버전으로 실행 중인지 확인하세요"
            R.string.assistant_banner_recheck -> "다시 확인"
            R.string.assistant_banner_backoff -> "서버에 닿지 않아요. 쓰던 글은 그대로 있어요"
            R.string.assistant_banner_backoff_step1 -> "1. 와이파이·모바일 데이터 연결 상태를 확인하세요"
            R.string.assistant_banner_backoff_step2 -> "2. Hermes 서버가 켜져 있고 접근 가능한지 확인하세요"
            R.string.assistant_banner_backoff_step3 -> "3. 계속 안 되면 진단을 복사해 상태를 확인하세요"
            R.string.assistant_banner_reconnect -> "다시 연결"
            else -> error("Unexpected string resource id=$id")
        }
        if (args.isEmpty()) raw else String.format(raw, *args)
    }

    @Test
    fun `A3 section titles and cron tag follow terminology table`() {
        val rows = listOf(
            ChatRow(id = "b1", title = "Bot", preview = null, lastActiveAt = 1.0, kind = ChatKind.BOT),
            ChatRow(id = "r1", title = "Room", preview = null, lastActiveAt = 2.0, kind = ChatKind.ROOM),
            ChatRow(id = "c1", title = "Chat", preview = null, lastActiveAt = 3.0, kind = ChatKind.CHAT),
            ChatRow(id = "j1", title = "Cron", preview = null, lastActiveAt = 4.0, kind = ChatKind.CRON),
        )

        val titles = chatSections(rows, tab = null, strings = testStrings).map { it.first }
        assertEquals(listOf("봇 대화", "그룹 대화", "앱 대화", "예약 작업"), titles)
        assertEquals("봇", kindTag(rows[0], testStrings))
        assertEquals("그룹", kindTag(rows[1], testStrings))
        assertNull(kindTag(rows[2], testStrings))
        assertEquals("예약", kindTag(rows[3], testStrings))
    }

    @Test
    fun `A5 bannerSpec keeps 3 existing states with 2 to 3 guidance steps`() {
        val signedOut = bannerSpec(AssistantLink.SignedOut, testStrings)
        assertNotNull(signedOut)
        assertEquals("앱 열기", signedOut!!.button)
        assertTrue(signedOut.filled)
        assertTrue(signedOut.steps.size in 2..3)

        val unsupported = bannerSpec(AssistantLink.Unsupported, testStrings)
        assertNotNull(unsupported)
        assertEquals("다시 확인", unsupported!!.button)
        assertFalse(unsupported.filled)
        assertTrue(unsupported.steps.size in 2..3)

        val backoff = bannerSpec(AssistantLink.Backoff(attempt = 2), testStrings)
        assertNotNull(backoff)
        assertEquals("다시 연결", backoff!!.button)
        assertFalse(backoff.filled)
        assertTrue(backoff.steps.size in 2..3)

        assertNull(bannerSpec(AssistantLink.Ready, testStrings))
        assertNull(bannerSpec(AssistantLink.Idle, testStrings))
    }

    @Test
    fun `A5 connectionDiagnosticsText reuses sanitized api diagnostics or recent log`() {
        val fromApi = connectionDiagnosticsText(
            link = AssistantLink.Backoff(attempt = 3),
            lastApiDiagnostics = "Probed: https://example.test/api/health?token=REDACTED\nHTTP: 503",
            recentLog = "older-log-line",
        )
        assertTrue(fromApi.contains("State: Backoff(attempt=3)"))
        assertTrue(fromApi.contains("Probed: https://example.test/api/health?token=REDACTED"))
        assertFalse(fromApi.contains("older-log-line"))

        val fromLog = connectionDiagnosticsText(
            link = AssistantLink.SignedOut,
            lastApiDiagnostics = null,
            recentLog = "2026-01-01T00:00:00.000Z auth_expired status=401",
        )
        assertTrue(fromLog.contains("State: SignedOut"))
        assertTrue(fromLog.contains("auth_expired status=401"))
    }

    @Test
    fun `A8 every link state has its own words and only a refusal is red`() {
        assertEquals(R.string.assistant_link_online, linkLabel(AssistantLink.Ready).first)
        assertEquals(R.string.assistant_link_connecting, linkLabel(AssistantLink.Connecting(0)).first)
        assertEquals(R.string.assistant_link_offline, linkLabel(AssistantLink.Backoff(1)).first)
        assertEquals(R.string.assistant_link_signed_out, linkLabel(AssistantLink.SignedOut).first)
        assertEquals(R.string.assistant_link_unsupported, linkLabel(AssistantLink.Unsupported).first)
        assertEquals(Ink.Green, linkLabel(AssistantLink.Ready).second)
        listOf(AssistantLink.SignedOut, AssistantLink.Unsupported).forEach { assertEquals(Ink.Red, linkLabel(it).second) }
        listOf(AssistantLink.Idle, AssistantLink.Connecting(0), AssistantLink.Backoff(1)).forEach { assertFalse(linkLabel(it).second == Ink.Red) }
    }
}
