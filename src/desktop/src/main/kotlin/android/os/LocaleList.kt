package android.os

import java.util.Locale

/**
 * `android.os.LocaleList`: an ordered, immutable list of locales.
 *
 * The JDK has no `java.util.LocaleList`, so the list is kept here: language tags are
 * parsed with `Locale.forLanguageTag`, which is the same BCP-47 parser Android's
 * `LocaleList.forLanguageTags` is built on.
 */
class LocaleList private constructor(private val delegate: List<Locale>) {

    constructor(vararg locales: Locale) : this(locales.toList())

    constructor(locales: List<Locale>) : this(locales.toList())

    fun size(): Int = delegate.size

    fun isEmpty(): Boolean = delegate.isEmpty()

    operator fun get(index: Int): Locale = delegate.getOrNull(index) ?: Locale.getDefault()

    fun indexOf(locale: Locale?): Int = if (locale == null) -1 else delegate.indexOfFirst { it == locale }

    fun toLanguageTags(): String = delegate.joinToString(",") { it.toLanguageTag() }

    fun getFirstMatch(supportedLocales: Array<String>?): Locale? = null

    override fun equals(other: Any?): Boolean = other is LocaleList && other.delegate == delegate

    override fun hashCode(): Int = delegate.hashCode()

    override fun toString(): String = delegate.toString()

    companion object {
        private var defaultList: LocaleList = LocaleList(java.util.Locale.getDefault())

        @JvmStatic
        fun forLanguageTags(list: String?): LocaleList {
            if (list.isNullOrBlank()) return getEmptyLocaleList()
            val locales = list.split(',').mapNotNull { tag ->
                runCatching { Locale.forLanguageTag(tag.trim()) }.getOrNull()?.takeIf { it.language.isNotEmpty() }
            }
            return LocaleList(locales)
        }

        @JvmStatic
        fun getEmptyLocaleList(): LocaleList = LocaleList(emptyList<Locale>())

        @JvmStatic
        fun getDefault(): LocaleList = defaultList

        @JvmStatic
        fun setDefault(locales: LocaleList?) {
            val value = locales ?: getEmptyLocaleList()
            defaultList = value
            if (value.size() > 0) Locale.setDefault(value.get(0))
        }

        @JvmStatic
        fun isPseudoLocalesOnly(tags: Array<String>?): Boolean = false

        @JvmStatic
        fun adjustLanguageTag(languageTag: String?): String = languageTag ?: ""
    }
}
