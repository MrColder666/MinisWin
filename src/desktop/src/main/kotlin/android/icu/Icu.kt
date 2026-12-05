package android.icu.text

import android.icu.util.Measure
import android.icu.util.MeasureUnit
import java.util.Locale

/**
 * `android.icu.text.*` — ICU is the one Android library with an exact JVM counterpart
 * in `java.text`, so word breaking and measure formatting are implemented for real
 * rather than stubbed: upstream uses them to split on word boundaries and to render
 * "12 MB" style labels.
 */
object BreakIterator {

    const val DONE = java.text.BreakIterator.DONE

    @JvmStatic
    fun getWordInstance(locale: Locale): java.text.BreakIterator =
        java.text.BreakIterator.getWordInstance(locale)

    @JvmStatic
    fun getWordInstance(): java.text.BreakIterator =
        java.text.BreakIterator.getWordInstance(Locale.getDefault())

    @JvmStatic
    fun getCharacterInstance(locale: Locale): java.text.BreakIterator =
        java.text.BreakIterator.getCharacterInstance(locale)

    @JvmStatic
    fun getLineInstance(locale: Locale): java.text.BreakIterator =
        java.text.BreakIterator.getLineInstance(locale)

    @JvmStatic
    fun getSentenceInstance(locale: Locale): java.text.BreakIterator =
        java.text.BreakIterator.getSentenceInstance(locale)
}

/** `MeasureFormat`: formats a [Measure] the way ICU's "unit" style does. */
class MeasureFormat private constructor(private val locale: Locale) {

    companion object {
        @JvmStatic
        fun getInstance(locale: Locale, formatWidth: FormatWidth): MeasureFormat =
            MeasureFormat(locale)

        @JvmStatic
        fun getCurrencyInstance(locale: Locale): MeasureFormat = MeasureFormat(locale)
    }

    enum class FormatWidth { NARROW, SHORT, WIDE }

    /** `MeasureFormat.formatMeasures(vararg)` — upstream formats count+unit pairs. */
    fun formatMeasures(vararg measures: Measure): String =
        measures.joinToString(", ") { format(it) }

    fun format(measure: Measure): String {
        val unit = measure.getUnit()
        val number = java.text.NumberFormat.getNumberInstance(locale).apply {
            maximumFractionDigits = 1
        }.format(measure.getNumber())
        return "$number ${unit.symbol()}"
    }

    fun format(obj: Any?): String = when (obj) {
        is Measure -> format(obj)
        else -> obj?.toString() ?: ""
    }

    fun getLocale(): Locale = locale
}
