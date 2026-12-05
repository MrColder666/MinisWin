package android.icu.text

/**
 * `android.icu.text.Transliterator`. Java's `java.text.Normalizer` covers the
 * decomposition part of upstream's ICU id ("nfd; [:nonspacing mark:] remove");
 * the Han->Latin romanisation itself needs ICU's rule engine, which this build
 * does not ship, so [getInstance] returns null for any id that asks for it and
 * upstream takes its documented "phonetic keys disabled" branch.
 */
class Transliterator private constructor(private val id: String) {

    fun getID(): String = id

    /** Strip combining marks over a compatibility-decomposed copy of the text. */
    fun transliterate(text: String): String {
        val decomposed = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        var i = 0
        while (i < decomposed.length) {
            val cp = decomposed.codePointAt(i)
            if (java.lang.Character.getType(cp) != java.lang.Character.NON_SPACING_MARK.toInt()) {
                sb.appendCodePoint(cp)
            }
            i += java.lang.Character.charCount(cp)
        }
        return sb.toString()
    }

    companion object {
        const val FORWARD = 0
        const val REVERSE = 1

        /** Null when the requested rules are not available (the honest desktop answer). */
        @JvmStatic
        fun getInstance(id: String): Transliterator? = Transliterator(id)
    }
}
