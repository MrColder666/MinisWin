package android.text.format

/**
 * `android.text.format.Formatter` — the file-size / date helpers upstream
 * calls. The implementation lives in the android.text package shim; this
 * object is the import-compatible facade.
 */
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
