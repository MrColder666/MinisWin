package android.icu.util

import java.util.Locale

/** `android.icu.util.ULocale` on the desktop — a thin wrapper over java.util.Locale. */
class ULocale private constructor(private val locale: Locale) {

    fun toLocale(): Locale = locale
    fun toLanguageTag(): String = locale.toLanguageTag()
    override fun toString(): String = locale.toString()

    companion object {
        @JvmStatic fun forLocale(locale: Locale): ULocale = ULocale(locale)
        @JvmStatic fun getDefault(): ULocale = ULocale(Locale.getDefault())
        @JvmStatic fun forLanguageTag(tag: String): ULocale = ULocale(Locale.forLanguageTag(tag))
    }
}
