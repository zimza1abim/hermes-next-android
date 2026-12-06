package com.hermeswebui.android.assistant

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The conversation's times: a stored transcript's `timestamp`, a turn's send and completion times, and
 * the small label under a bubble.
 *
 * Every label is a fixed 24-hour `HH:mm` (`15:42`), never the device's 12/24-hour setting; only the
 * digits follow the device locale. The server writes `timestamp` as a float epoch
 * (`messages.timestamp` in `~/.hermes/state.db` is seconds) but the contract does not fix the unit, so
 * the magnitude decides.
 */
internal object AssistantClock {
    /**
     * 1e11 in seconds is the year 5138; in milliseconds it is March 1973. No stored conversation sits
     * near either edge, so one threshold separates the two units without guessing per row.
     */
    const val MILLIS_FLOOR = 100_000_000_000.0

    /** Every label is this one clock: two-digit 24-hour hour and minute, no seconds and no meridiem. */
    const val PATTERN = "HH:mm"

    /**
     * A stored `timestamp` — epoch seconds or milliseconds, as a number or a numeric string — as epoch
     * milliseconds. A missing, zero, negative or unreadable value is null, so nothing is drawn for it.
     */
    fun normalize(value: Any?): Long? {
        val epoch = when (value) {
            is Number -> value.toDouble()
            is String -> value.trim().toDoubleOrNull()
            else -> null
        } ?: return null
        if (!epoch.isFinite() || epoch <= 0.0) return null
        return (if (epoch < MILLIS_FLOOR) epoch * 1_000.0 else epoch).toLong()
    }

    /** [epochMs] as `HH:mm` in [zone], drawing the digits with [locale]'s own numbering system. */
    fun format(locale: Locale, zone: TimeZone, epochMs: Long): String =
        SimpleDateFormat(PATTERN, locale).apply { timeZone = zone }.format(Date(epochMs))

    /** [epochMs] on the device's own clock face: always `HH:mm` (`15:42`), in the device's zone and locale. */
    fun format(context: Context, epochMs: Long): String =
        format(deviceLocale(context), TimeZone.getDefault(), epochMs)

    /** The device's primary locale, which decides the digits and nothing else. */
    fun deviceLocale(context: Context): Locale = context.resources.configuration.locales.get(0)
}
