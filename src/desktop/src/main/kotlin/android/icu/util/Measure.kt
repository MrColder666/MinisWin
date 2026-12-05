package android.icu.util

/**
 * `android.icu.util.Measure` / `MeasureUnit`: a magnitude plus a unit, which is what
 * the ported storage/usage labels carry before formatting.
 */
class Measure(private val number: Number, private val unit: MeasureUnit) {

    fun getNumber(): Number = number

    fun getUnit(): MeasureUnit = unit

    override fun toString(): String = "$number ${unit.symbol()}"
}

/** `MeasureUnit`: only the units the ported screens name are declared. */
class MeasureUnit private constructor(private val id: String) {

    fun getType(): String = when {
        id.endsWith("-byte") -> "digital"
        id.endsWith("-second") -> "duration"
        else -> "unknown"
    }

    fun getSubtype(): String = id.substringBefore('-')

    internal fun symbol(): String = when (id) {
        "byte" -> "byte"
        "kilobyte" -> "kB"
        "megabyte" -> "MB"
        "gigabyte" -> "GB"
        "terabyte" -> "TB"
        "second" -> "s"
        "minute" -> "min"
        "hour" -> "h"
        "day" -> "d"
        "percent" -> "%"
        else -> id
    }

    override fun toString(): String = symbol()

    companion object {
        @JvmField val BYTE = MeasureUnit("byte")
        @JvmField val KILOBYTE = MeasureUnit("kilobyte")
        @JvmField val MEGABYTE = MeasureUnit("megabyte")
        @JvmField val GIGABYTE = MeasureUnit("gigabyte")
        @JvmField val TERABYTE = MeasureUnit("terabyte")
        @JvmField val SECOND = MeasureUnit("second")
        @JvmField val MINUTE = MeasureUnit("minute")
        @JvmField val HOUR = MeasureUnit("hour")
        @JvmField val DAY = MeasureUnit("day")
        @JvmField val PERCENT = MeasureUnit("percent")

        @JvmStatic
        fun getAvailable(type: String): Set<MeasureUnit> = emptySet()

        @JvmStatic
        fun addUnit(measureUnit: MeasureUnit) {}
    }
}
