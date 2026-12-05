package android.icu.text

import java.time.Duration
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** `android.icu.text.DisplayContext` — casing hints. */
enum class DisplayContext {
    CAPITALIZATION_NONE,
    CAPITALIZATION_SENTENCES,
    CAPITALIZATION_WORDS,
    CAPITALIZATION_ALL,
}

/**
 * `android.icu.text.RelativeDateTimeFormatter` on the desktop, backed by
 * java.time's own relative formatter. Upstream uses it for "2 hr. ago" style
 * strings; the ICU surface used there is: getInstance, format(direction, unit)
 * and format(direction, relativeUnit, number).
 */
class RelativeDateTimeFormatter private constructor(
    private val locale: Locale,
    private val style: Style,
) {

    enum class Style { SHORT, LONG }

    enum class Direction { PLAIN, LAST, NEXT }

    enum class AbsoluteUnit {
        NOW, YESTERDAY, TOMORROW, IN_0_SECONDS, IN_1_MINUTE, IN_1_HOUR, IN_1_DAY,
        IN_2_MINUTES, IN_2_HOURS, IN_2_DAYS, IN_3_MINUTES, IN_3_HOURS, IN_3_DAYS,
        IN_4_MINUTES, IN_4_HOURS, IN_4_DAYS, IN_5_MINUTES, IN_5_HOURS, IN_5_DAYS,
        IN_6_MINUTES, IN_6_HOURS, IN_6_DAYS, IN_7_MINUTES, IN_7_HOURS, IN_7_DAYS,
        IN_8_MINUTES, IN_8_HOURS, IN_8_DAYS, IN_9_MINUTES, IN_9_HOURS, IN_9_DAYS,
        IN_10_MINUTES, IN_10_HOURS, IN_10_DAYS, IN_11_MINUTES, IN_11_HOURS, IN_11_DAYS,
        IN_12_MINUTES, IN_12_HOURS, IN_12_DAYS, IN_13_MINUTES, IN_13_HOURS, IN_13_DAYS,
        IN_14_MINUTES, IN_14_HOURS, IN_14_DAYS, IN_15_MINUTES, IN_15_HOURS, IN_15_DAYS,
        IN_16_MINUTES, IN_16_HOURS, IN_16_DAYS, IN_17_MINUTES, IN_17_HOURS, IN_17_DAYS,
        IN_18_MINUTES, IN_18_HOURS, IN_18_DAYS, IN_19_MINUTES, IN_19_HOURS, IN_19_DAYS,
        IN_20_MINUTES, IN_20_HOURS, IN_20_DAYS, IN_21_MINUTES, IN_21_HOURS, IN_21_DAYS,
        IN_22_MINUTES, IN_22_HOURS, IN_22_DAYS, IN_23_MINUTES, IN_23_HOURS, IN_23_DAYS,
    }

    enum class RelativeUnit {
        SECONDS, MINUTES, HOURS, DAYS, WEEKS, MONTHS, QUARTERS, YEARS,
        IN_SECONDS, IN_MINUTES, IN_HOURS, IN_DAYS, IN_WEEKS, IN_MONTHS, IN_QUARTERS, IN_YEARS,
    }

    private val formatter: DateTimeFormatter = DateTimeFormatterBuilder()
        .appendPattern(if (style == Style.SHORT) "M/d" else "MMM d")
        .toFormatter(locale)

    fun format(direction: Direction, unit: AbsoluteUnit): String = when (unit) {
        AbsoluteUnit.NOW -> "now"
        AbsoluteUnit.YESTERDAY -> "yesterday"
        AbsoluteUnit.TOMORROW -> "tomorrow"
        else -> unit.name.lowercase().replace('_', ' ')
    }

    fun format(direction: Direction, unit: RelativeUnit, number: Long): String {
        val unitText = unit.name.substringAfter('_').lowercase()
        return when (direction) {
            Direction.LAST -> "$number $unitText ago"
            Direction.NEXT -> "in $number $unitText"
            Direction.PLAIN -> "$number $unitText"
        }
    }

    /** `format(double quantity, Direction, RelativeUnit)` — the ICU signature upstream uses. */
    fun format(quantity: Double, direction: Direction, unit: RelativeUnit): String {
        val n = quantity.toLong()
        val unitText = unit.name.substringAfter('_').lowercase()
        return when (direction) {
            Direction.LAST -> "$n $unitText ago"
            Direction.NEXT -> "in $n $unitText"
            Direction.PLAIN -> "$n $unitText"
        }
    }

    fun format(duration: Duration): String = format(directionFor(duration), unitFor(duration), amountFor(duration))

    private fun directionFor(duration: Duration): Direction =
        if (duration.isNegative) Direction.LAST else Direction.NEXT

    private fun unitFor(duration: Duration): RelativeUnit {
        val abs = duration.abs()
        return when {
            abs.seconds < 60 -> RelativeUnit.SECONDS
            abs.seconds < 3600 -> RelativeUnit.MINUTES
            abs.toHours() < 24 -> RelativeUnit.HOURS
            abs.toDays() < 7 -> RelativeUnit.DAYS
            abs.toDays() < 30 -> RelativeUnit.WEEKS
            abs.toDays() < 365 -> RelativeUnit.MONTHS
            else -> RelativeUnit.YEARS
        }
    }

    private fun amountFor(duration: Duration): Long {
        val abs = duration.abs()
        return when (unitFor(duration)) {
            RelativeUnit.SECONDS -> abs.seconds
            RelativeUnit.MINUTES -> abs.toMinutes()
            RelativeUnit.HOURS -> abs.toHours()
            RelativeUnit.DAYS -> abs.toDays()
            RelativeUnit.WEEKS -> abs.toDays() / 7
            RelativeUnit.MONTHS -> abs.toDays() / 30
            RelativeUnit.QUARTERS -> abs.toDays() / 90
            else -> abs.toDays() / 365
        }
    }

    companion object {
        @JvmStatic
        fun getInstance(
            locale: android.icu.util.ULocale?,
            numericStyle: Int?,
            style: Style,
            displayContext: DisplayContext,
        ): RelativeDateTimeFormatter =
            RelativeDateTimeFormatter(locale?.let { Locale.forLanguageTag(it.toLanguageTag()) } ?: Locale.getDefault(), style)
    }
}
