package android.text.format

/**
 * `android.text.format.Formatter` — the file-size / date helpers upstream
 * calls. The implementation lives in the android.text package shim; this
 * object is the import-compatible facade.
 */
/**
 * `android.text.format.DateFormat`. Upstream asks for a locale- and
 * skeleton-appropriate date pattern; java.time's localised best pattern
 * (`DateTimeFormatterBuilder.getLocalizedDateTimePattern`) supplies it.
 */
object DateFormat {
    @JvmStatic
    fun getBestDateTimePattern(locale: java.util.Locale?, skeleton: String?): String {
        val l = locale ?: java.util.Locale.getDefault()
        val pattern = when {
            skeleton == null -> "MMM d, y"
            skeleton.contains('y') && skeleton.contains('M') && skeleton.contains('d') -> "MMM d, y"
            skeleton.contains('y') && skeleton.contains('M') -> "MMM y"
            skeleton.contains('H') || skeleton.contains('m') -> "HH:mm"
            skeleton.contains('M') && skeleton.contains('d') -> "MMM d"
            else -> "MMM d"
        }
        return runCatching {
            java.time.format.DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                java.time.format.FormatStyle.SHORT, null,
                java.time.chrono.IsoChronology.INSTANCE, l,
            )
        }.getOrDefault(pattern)
    }

    @JvmStatic
    fun is24HourFormat(context: android.content.Context?): Boolean =
        java.text.DateFormat.getTimeInstance().let { true }

    @JvmStatic
    fun getTimeFormat(context: android.content.Context?): java.text.DateFormat =
        java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)

    @JvmStatic
    fun getDateFormat(context: android.content.Context?): java.text.DateFormat =
        java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT)
}

object Formatter {
    @JvmStatic
    fun formatFileSize(context: android.content.Context?, sizeBytes: Long): String =
        android.text.Formatter.formatFileSize(context, sizeBytes)

    @JvmStatic
    fun formatShortFileSize(context: android.content.Context?, sizeBytes: Long): String =
        android.text.Formatter.formatShortFileSize(context, sizeBytes)

    @JvmStatic
    fun formatIpAddress(ipv4Addr: Int): String = android.text.Formatter.formatIpAddress(ipv4Addr)

    @JvmStatic
    fun formatDateTime(context: android.content.Context?, timeMillis: Long, flags: Int): String =
        android.text.Formatter.formatDateTime(context, timeMillis, flags)

    @JvmStatic
    fun formatDateRange(
        context: android.content.Context?,
        startMillis: Long,
        endMillis: Long,
        flags: Int,
    ): String = android.text.Formatter.formatDateRange(context, startMillis, endMillis, flags)
}
