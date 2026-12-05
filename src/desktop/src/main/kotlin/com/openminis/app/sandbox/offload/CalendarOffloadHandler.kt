package com.openminis.app.sandbox.offload

import android.content.Context
import com.openminis.app.sandbox.NativeOffloadHandler
import com.openminis.app.sandbox.NativeOffloadRequest
import com.openminis.app.sandbox.NativeOffloadResult
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Calendar

/**
 * `android-calendar` — the device calendar provider.
 *
 * Windows has no calendar provider this process may read or write, so the
 * handler refuses. The two date helpers are ported because they are pure: the
 * debug RPCs use them to compute all-day bounds, and their behaviour (relative
 * `-7d` / `-2h` offsets, `YYYY-MM-DD` as local midnight) is worth keeping exact.
 */
class CalendarOffloadHandler(private val context: Context) : NativeOffloadHandler {

    override fun handle(request: NativeOffloadRequest): NativeOffloadResult = desktopUnsupported(
        "android-calendar",
        "there is no calendar provider on Windows; use the platform calendar",
    )

    companion object {

        /**
         * Parse a date the way the CLI documents it: a relative offset (`-7d`,
         * `-2h`, `+30m`) or an ISO-8601 instant / local date-time / date.
         * Returns epoch millis, or null when the text is not a date.
         */
        internal fun parseDate(s: String): Long? {
            val text = s.trim()
            val rel = Regex("""^([+-]?)(\d+)([dhm])$""").matchEntire(text)
            if (rel != null) {
                val sign = if (rel.groupValues[1] == "-") -1L else 1L
                val n = rel.groupValues[2].toLong()
                val unitMs = when (rel.groupValues[3]) {
                    "d" -> 24L * 60 * 60 * 1000
                    "h" -> 60L * 60 * 1000
                    else -> 60L * 1000
                }
                return System.currentTimeMillis() + sign * n * unitMs
            }
            val zone = ZoneId.systemDefault()
            runCatching { return OffsetDateTime.parse(text).toInstant().toEpochMilli() }
            runCatching { return LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli() }
            runCatching { return LocalDate.parse(text).atStartOfDay(zone).toInstant().toEpochMilli() }
            return null
        }

        /**
         * First millisecond of [startMs]'s day .. last millisecond of
         * [endMs]'s day (one day when [endMs] is null). Same arithmetic as the
         * Android build, which the calendar provider's all-day semantics expect.
         */
        internal fun allDayBounds(startMs: Long, endMs: Long?): Pair<Long, Long> {
            fun startOfDay(ms: Long): Long = Calendar.getInstance().apply {
                timeInMillis = ms
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val startDay = startOfDay(startMs)
            var endDay = startOfDay(endMs ?: startMs)
            if (endDay < startDay) endDay = startDay
            val nextMidnight = Calendar.getInstance().apply {
                timeInMillis = endDay
                add(Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis
            return startDay to (nextMidnight - 1000L)
        }
    }
}
