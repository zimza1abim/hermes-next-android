package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

/** The stored transcript's `timestamp` and the fixed 24-hour clock labels under bubbles. */
class AssistantClockTest {
    private val utc = TimeZone.getTimeZone("UTC")

    private fun at(locale: Locale, epochMs: Long) = AssistantClock.format(locale, utc, epochMs)

    /** 2023-11-14T22:13:20Z: a 12-hour clock would say `10:13 PM`, the app says `22:13`. */
    private val instant = 1_700_000_000_250L

    /** 2023-11-14T00:00:00Z, so both clock fields need zero padding near it. */
    private val midnight = 1_699_920_000_000L

    @Test
    fun `a stored timestamp in seconds becomes epoch milliseconds`() {
        assertThat(AssistantClock.normalize(1_700_000_000)).isEqualTo(1_700_000_000_000L)
        // A fractional second keeps its milliseconds exactly; the server stores a float.
        assertThat(AssistantClock.normalize(1_700_000_000.25)).isEqualTo(instant)
    }

    @Test
    fun `a stored timestamp already in milliseconds keeps its value`() {
        assertThat(AssistantClock.normalize(1_700_000_000_250L)).isEqualTo(instant)
        assertThat(AssistantClock.normalize(1_700_000_000_250.0)).isEqualTo(instant)
    }

    @Test
    fun `a numeric string is read in either unit`() {
        assertThat(AssistantClock.normalize("1700000000.25")).isEqualTo(instant)
        assertThat(AssistantClock.normalize("1700000000250")).isEqualTo(instant)
        assertThat(AssistantClock.normalize(" 1700000000 ")).isEqualTo(1_700_000_000_000L)
    }

    @Test
    fun `a missing, zero, negative or unreadable timestamp is null`() {
        assertThat(AssistantClock.normalize(null)).isNull()
        assertThat(AssistantClock.normalize(JSONObject.NULL)).isNull()
        assertThat(AssistantClock.normalize(0)).isNull()
        assertThat(AssistantClock.normalize(0.0)).isNull()
        assertThat(AssistantClock.normalize(-1_700_000_000)).isNull()
        assertThat(AssistantClock.normalize("")).isNull()
        assertThat(AssistantClock.normalize("soon")).isNull()
        assertThat(AssistantClock.normalize(Double.NaN)).isNull()
        assertThat(AssistantClock.normalize(true)).isNull()
    }

    @Test
    fun `a twelve-hour locale still gets the twenty-four-hour clock`() {
        // The US convention is `h:mm a`; the label ignores it and stays on the app's fixed clock.
        assertThat(at(Locale.US, instant)).isEqualTo("22:13")
    }

    @Test
    fun `a twenty-four-hour locale gets the same clock`() {
        assertThat(at(Locale.GERMANY, instant)).isEqualTo("22:13")
        assertThat(at(Locale.FRANCE, instant)).isEqualTo("22:13")
        assertThat(at(Locale.KOREA, instant)).isEqualTo("22:13")
    }

    @Test
    fun `hour and minute are always two digits and seconds never appear`() {
        assertThat(at(Locale.US, midnight + (5 * 60 + 20) * 1_000L)).isEqualTo("00:05")
        assertThat(at(Locale.US, midnight + ((9 * 60 + 5) * 60 + 20) * 1_000L)).isEqualTo("09:05")
        // 250 ms into the second is dropped, not rounded.
        assertThat(at(Locale.US, instant)).isEqualTo("22:13")
    }

    @Test
    fun `the digits keep the device locale's numbering system`() {
        // Arabic (Egypt) writes its own digits; the 24-hour shape and the colon stay the same.
        assertThat(at(Locale.forLanguageTag("ar-EG"), instant)).isEqualTo("٢٢:١٣")
    }

    @Test
    fun `a stored timestamp formats to the same clock as a device time`() {
        // The whole path a transcript row takes: seconds in, a labeled bubble out.
        val stored = AssistantClock.normalize(1_700_000_000.25)!!
        assertThat(AssistantClock.format(Locale.KOREA, utc, stored)).isEqualTo("22:13")
    }
}
