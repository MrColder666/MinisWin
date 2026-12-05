package android.os

import java.util.Locale

/**
 * `android.os.LocaleList`: an ordered, immutable list of locales with the framework's
 * BCP-47 tag syntax. The implementation wraps `java.util.LocaleList`, so language tags
 * parse the same way they do on Android.
 */
class LocaleList private constructor(private val delegate: java.util.LocaleList) {

    constructor(vararg locales: Locale) : this(java.util.LocaleList(*locales))

    fun size(): Int = delegate.size()

    fun isEmpty(): Boolean = delegate.isEmpty

    operator fun get(index: Int): Locale = delegate.get(index) ?: Locale.getDefault()

    fun indexOf(locale: Locale?): Int = delegate.indexOf(locale)

    fun toLanguageTags(): String = delegate.toLanguageTags()

    fun getFirstMatch(supportedLocales: Array<String>?): Locale? = null

    override fun equals(other: Any?): Boolean = other is LocaleList && other.delegate == delegate

    override fun hashCode(): Int = delegate.hashCode()

    override fun toString(): String = delegate.toString()

    companion object {
        private var defaultList: LocaleList = LocaleList(java.util.LocaleList.getDefault())

        @JvmStatic
        fun forLanguageTags(list: String?): LocaleList {
            if (list.isNullOrBlank()) return getEmptyLocaleList()
            return LocaleList(java.util.LocaleList.forLanguageTags(list))
        }

        @JvmStatic
        fun getEmptyLocaleList(): LocaleList = LocaleList(java.util.LocaleList())

        @JvmStatic
        fun getDefault(): LocaleList = defaultList

        @JvmStatic
        fun setDefault(locales: LocaleList?) {
            val value = locales ?: getEmptyLocaleList()
            defaultList = value
            if (value.size() > 0) {
                val first = value.get(0) ?: return
                Locale.setDefault(first)
                java.util.LocaleList.setDefault(value.delegate)
            }
        }

        @JvmStatic
        fun isPseudoLocalesOnly(tags: Array<String>?): Boolean = false

        @JvmStatic
        fun adjustLanguageTag(languageTag: String?): String = languageTag ?: ""
    }
}
