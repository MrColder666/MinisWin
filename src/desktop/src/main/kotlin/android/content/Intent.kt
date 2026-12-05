package android.content

/** `android.content.Intent` on the desktop: a data holder, no dispatching. */
class Intent(var action: String? = null, var data: android.net.Uri? = null) {
    private val extras = HashMap<String, Any?>()

    constructor(action: String, uri: android.net.Uri) : this(action, uri as android.net.Uri?)

    var type: String? = null
    var flags: Int = 0
    var `package`: String? = null

    fun putExtra(name: String, value: String?) = apply { extras[name] = value }
    fun putExtra(name: String, value: Int) = apply { extras[name] = value }
    fun putExtra(name: String, value: Long) = apply { extras[name] = value }
    fun putExtra(name: String, value: Boolean) = apply { extras[name] = value }
    fun putExtra(name: String, value: android.os.Bundle?) = apply { extras[name] = value }
    fun putExtras(bundle: android.os.Bundle) = apply { extras.putAll(bundle.all()) }

    fun getStringExtra(name: String): String? = extras[name] as? String
    fun getIntExtra(name: String, defValue: Int): Int = (extras[name] as? Number)?.toInt() ?: defValue
    fun getLongExtra(name: String, defValue: Long): Long = (extras[name] as? Number)?.toLong() ?: defValue
    fun getBooleanExtra(name: String, defValue: Boolean): Boolean = extras[name] as? Boolean ?: defValue
    fun hasExtra(name: String): Boolean = extras.containsKey(name)
    fun removeExtra(name: String) { extras.remove(name) }
    fun setData(uri: android.net.Uri?) = apply { data = uri }
    fun addFlags(flags: Int) = apply { this.flags = this.flags or flags }
    fun getExtras(): android.os.Bundle = android.os.Bundle().also { b -> extras.forEach { (k, v) -> b.put(k, v) } }

    companion object {
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_GRANT_READ_URI_PERMISSION = 0x1
    }
}

/** `ContentResolver` on the desktop: file:// and plain paths only. */
class ContentResolver {
    fun openInputStream(uri: android.net.Uri): java.io.InputStream =
        java.io.FileInputStream(java.io.File(java.net.URI(uri.toString())))

    fun openOutputStream(uri: android.net.Uri): java.io.OutputStream =
        java.io.FileOutputStream(java.io.File(java.net.URI(uri.toString())))

    fun getType(uri: android.net.Uri): String? =
        java.net.URLConnection.guessContentTypeFromName(uri.lastPathSegment ?: "")
}
