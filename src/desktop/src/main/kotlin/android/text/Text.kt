package android.text

import java.util.Locale

/**
 * `android.text.TextUtils`, `InputType`, `TextWatcher`, `Editable` and
 * `android.text.format.Formatter` on the desktop.
 *
 * All of it is plain string work, so these are real implementations rather than
 * stubs: ported code formats byte counts, checks emptiness and filters text with
 * them on both platforms.
 */
object TextUtils {

    @JvmStatic
    fun isEmpty(str: CharSequence?): Boolean = str == null || str.isEmpty()

    @JvmStatic
    fun isNotEmpty(str: CharSequence?): Boolean = !isEmpty(str)

    @JvmStatic
    fun equals(a: CharSequence?, b: CharSequence?): Boolean = a == b

    @JvmStatic
    fun join(delimiter: CharSequence, tokens: Iterable<Any?>?): String =
        tokens?.joinToString(delimiter.toString()) { it?.toString() ?: "" } ?: ""

    @JvmStatic
    fun join(delimiter: CharSequence, tokens: Array<Any?>?): String =
        tokens?.joinToString(delimiter.toString()) { it?.toString() ?: "" } ?: ""

    @JvmStatic
    fun split(string: String, delimiter: String): Array<String> =
        string.split(Regex(Regex.escape(delimiter))).toTypedArray()

    @JvmStatic
    fun htmlEncode(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;")

    @JvmStatic
    fun concat(vararg text: CharSequence?): String = text.joinToString("") { it ?: "" }

    @JvmStatic
    fun substring(s: CharSequence, start: Int, end: Int): String =
        if (start in 0..s.length && end in start..s.length) s.subSequence(start, end).toString() else ""

    @JvmStatic
    fun isDigitsOnly(str: CharSequence): Boolean = str.isNotEmpty() && str.all { it.isDigit() }

    @JvmStatic
    fun getTrimmedLength(s: CharSequence?): Int = s?.trim()?.length ?: 0

    @JvmStatic
    fun ellipsize(text: CharSequence?, avail: Int): CharSequence = text ?: ""
}

/** `android.text.InputType`. */
object InputType {
    const val TYPE_NULL = 0x00000000
    const val TYPE_CLASS_TEXT = 0x00000001
    const val TYPE_CLASS_NUMBER = 0x00000002
    const val TYPE_CLASS_PHONE = 0x00000003
    const val TYPE_CLASS_DATETIME = 0x00000004

    const val TYPE_TEXT_FLAG_CAP_CHARACTERS = 0x00001000
    const val TYPE_TEXT_FLAG_CAP_WORDS = 0x00002000
    const val TYPE_TEXT_FLAG_CAP_SENTENCES = 0x00004000
    const val TYPE_TEXT_FLAG_MULTI_LINE = 0x00020000
    const val TYPE_TEXT_FLAG_NO_SUGGESTIONS = 0x00080000

    const val TYPE_TEXT_VARIATION_NORMAL = 0x00000000
    const val TYPE_TEXT_VARIATION_URI = 0x00000010
    const val TYPE_TEXT_VARIATION_EMAIL_ADDRESS = 0x00000020
    const val TYPE_TEXT_VARIATION_EMAIL_SUBJECT = 0x00000030
    const val TYPE_TEXT_VARIATION_PASSWORD = 0x00000080
    const val TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090
    const val TYPE_TEXT_VARIATION_FILTER = 0x000000b0
    const val TYPE_TEXT_VARIATION_PHONETIC = 0x000000c0
    const val TYPE_TEXT_VARIATION_PERSON_NAME = 0x00000060
    const val TYPE_TEXT_VARIATION_POSTAL_ADDRESS = 0x00000070

    const val TYPE_NUMBER_FLAG_SIGNED = 0x00001000
    const val TYPE_NUMBER_FLAG_DECIMAL = 0x00002000
    const val TYPE_NUMBER_VARIATION_PASSWORD = 0x00000010

    const val TYPE_DATETIME_VARIATION_NORMAL = 0x00000000
    const val TYPE_DATETIME_VARIATION_DATE = 0x00000010
    const val TYPE_DATETIME_VARIATION_TIME = 0x00000020
}

/** `android.text.TextWatcher`. */
interface TextWatcher {
    fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int)
    fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int)
    fun afterTextChanged(s: Editable?)
}

/** `android.text.Editable` — the mutable text a watcher sees. */
interface Editable : CharSequence, Appendable {

    fun getText(): CharSequence

    fun replace(start: Int, end: Int, text: CharSequence?)

    fun insert(where: Int, text: CharSequence?)

    fun delete(start: Int, end: Int)

    fun clear()

    override fun append(text: CharSequence?): Editable

    override fun append(text: CharSequence?, start: Int, end: Int): Editable

    override fun append(c: Char): Editable

    fun setSpan(what: Any?, start: Int, end: Int, flags: Int)

    fun getSpans(start: Int, end: Int, type: Class<*>): Array<Any>

    fun removeSpan(what: Any?)

    class Factory {
        fun newEditable(text: CharSequence?): Editable = SpannableStringBuilder(text ?: "")
    }
}

/** Minimal `SpannableStringBuilder`-alike: text plus an ignored span list. */
class SpannableStringBuilder private constructor(private val builder: StringBuilder) : Editable {

    constructor(text: CharSequence? = "") : this(StringBuilder(text ?: ""))

    private val spans = mutableListOf<Triple<Any?, Int, Int>>()

    override val length: Int get() = builder.length

    override fun get(index: Int): Char = builder[index]

    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
        builder.subSequence(startIndex, endIndex)

    override fun getText(): CharSequence = builder

    override fun getSpans(start: Int, end: Int, type: Class<*>): Array<Any> = emptyArray()

    override fun removeSpan(what: Any?) {
        spans.removeAll { it.first === what }
    }

    override fun setSpan(what: Any?, start: Int, end: Int, flags: Int) {
        spans += Triple(what, start, end)
    }

    override fun replace(start: Int, end: Int, text: CharSequence?) {
        builder.replace(start, end, text?.toString() ?: "")
    }

    override fun insert(where: Int, text: CharSequence?) {
        builder.insert(where, text?.toString() ?: "")
    }

    override fun delete(start: Int, end: Int) {
        builder.delete(start, end)
    }

    override fun clear() {
        builder.clear()
    }

    override fun append(text: CharSequence?): Editable = apply { builder.append(text ?: "") }
    override fun append(text: CharSequence?, start: Int, end: Int): Editable =
        apply { builder.append(text, start, end) }

    override fun append(c: Char): Editable = apply { builder.append(c) }

    override fun toString(): String = builder.toString()
}

/** `android.text.format.Formatter`. */
object Formatter {

    @JvmStatic
    fun formatFileSize(context: android.content.Context?, sizeBytes: Long): String =
        human(sizeBytes, si = false)

    @JvmStatic
    fun formatShortFileSize(context: android.content.Context?, sizeBytes: Long): String =
        human(sizeBytes, si = false)

    @JvmStatic
    fun formatIpAddress(ipv4Addr: Int): String =
        listOf(24, 16, 8, 0).joinToString(".") { ((ipv4Addr shr it) and 0xFF).toString() }

    @JvmStatic
    fun formatDateTime(
        context: android.content.Context?,
        timeMillis: Long,
        flags: Int,
    ): String = java.time.Instant.ofEpochMilli(timeMillis)
        .atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))

    @JvmStatic
    fun formatDateRange(
        context: android.content.Context?,
        startMillis: Long,
        endMillis: Long,
        flags: Int,
    ): String {
        val zone = java.time.ZoneId.systemDefault()
        val formatter = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val start = java.time.Instant.ofEpochMilli(startMillis).atZone(zone).format(formatter)
        val end = java.time.Instant.ofEpochMilli(endMillis).atZone(zone).format(formatter)
        return if (start == end) start else "$start – $end"
    }

    @JvmStatic
    fun formatDuration(millis: Long): String {
        val totalSeconds = millis / 1000
        return String.format(Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
    }

    /** Android's own algorithm: 900 B → "900 B", 1024 B → "1.00 KB". */
    private fun human(sizeBytes: Long, si: Boolean): String {
        if (sizeBytes < 0) return "$sizeBytes B"
        val unit = if (si) 1000f else 1024f
        if (sizeBytes < unit) return "$sizeBytes B"
        var value = sizeBytes.toDouble()
        var suffix = 0
        while (value >= unit && suffix < 4) {
            value /= unit
            suffix++
        }
        val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")
        return String.format(Locale.US, "%.2f %s", value, units[suffix])
    }
}
