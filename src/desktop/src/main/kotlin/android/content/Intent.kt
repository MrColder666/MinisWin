package android.content

/** `android.content.Intent` on the desktop: a data holder, no dispatching. */
class Intent(action: String? = null, data: android.net.Uri? = null) {
    private val extras = HashMap<String, Any?>()
    private val categories = mutableSetOf<String>()

    // Android is Java: getAction()/setAction() exist as methods. Kotlin call sites read
    // and write them as properties (`intent.action`, `intent.data = uri`) but also chain
    // `Intent(ctx, Foo::class.java).setAction(...)`. Both spellings therefore have to
    // exist, so the property setters carry distinct JVM names.
    @set:JvmName("setActionValue")
    var action: String? = action

    @set:JvmName("setDataValue")
    var data: android.net.Uri? = data

    fun setAction(action: String?): Intent = apply { this.action = action }
    fun setData(data: android.net.Uri?): Intent = apply { this.data = data }

    /** `Intent(Context, Class)` — the launch-an-activity form. */
    constructor(context: android.content.Context?, cls: Class<*>?) : this(null as String?, null as android.net.Uri?) {
        component = cls?.let { android.content.ComponentName(context?.packageName ?: "", it.name) }
    }

    @get:JvmName("jvmType")
    @set:JvmName("jvmSetType")
    var type: String? = null
    @get:JvmName("jvmFlags")
    @set:JvmName("jvmSetFlags")
    var flags: Int = 0
    @set:JvmName("setPackageValue")
    var `package`: String? = null

    fun setPackage(packageName: String?): Intent = apply { this.`package` = packageName }
    var component: android.content.ComponentName? = null

    fun putExtra(name: String, value: String?) = apply { extras[name] = value }
    fun putExtra(name: String, value: Int) = apply { extras[name] = value }
    fun putExtra(name: String, value: Long) = apply { extras[name] = value }
    fun putExtra(name: String, value: Boolean) = apply { extras[name] = value }
    fun putExtra(name: String, value: android.os.Bundle?) = apply { extras[name] = value }
    fun putExtra(name: String, value: Intent?) = apply { extras[name] = value }
    fun putExtras(bundle: android.os.Bundle) = apply { extras.putAll(bundle.all()) }

    fun getStringExtra(name: String): String? = extras[name] as? String
    fun getIntExtra(name: String, defValue: Int): Int = (extras[name] as? Number)?.toInt() ?: defValue
    fun getLongExtra(name: String, defValue: Long): Long = (extras[name] as? Number)?.toLong() ?: defValue
    fun getBooleanExtra(name: String, defValue: Boolean): Boolean = extras[name] as? Boolean ?: defValue
    fun hasExtra(name: String): Boolean = extras.containsKey(name)
    fun removeExtra(name: String) { extras.remove(name) }
    fun addFlags(flags: Int) = apply { this.flags = this.flags or flags }
    fun getExtras(): android.os.Bundle = android.os.Bundle().also { b -> extras.forEach { (k, v) -> b.putAny(k, v) } }

    fun putExtra(name: String, value: android.net.Uri?) = apply { extras[name] = value }
    fun putExtra(name: String, value: java.io.Serializable?) = apply { extras[name] = value }
    fun putExtra(name: String, value: Array<String>?) = apply { extras[name] = value }
    fun putExtra(name: String, value: ArrayList<String>?) = apply { extras[name] = value }
    fun putExtra(name: String, value: CharSequence?) = apply { extras[name] = value?.toString() }
    fun putExtra(name: String, value: Float) = apply { extras[name] = value }
    fun putExtra(name: String, value: Double) = apply { extras[name] = value }
    fun putExtra(name: String, value: ByteArray?) = apply { extras[name] = value }
    fun putExtra(name: String, value: android.os.ParcelFileDescriptor?) = apply { extras[name] = value }

    fun getParcelableExtra(name: String): Any? = extras[name]
    fun <T> getParcelableExtra(name: String, clazz: Class<T>): T? = extras[name] as? T
    fun getStringArrayListExtra(name: String): ArrayList<String>? {
        @Suppress("UNCHECKED_CAST")
        return extras[name] as? ArrayList<String>
    }

    fun getCharSequenceExtra(name: String): CharSequence? = extras[name] as? CharSequence
    fun getFloatExtra(name: String, defValue: Float): Float = (extras[name] as? Number)?.toFloat() ?: defValue
    fun getDoubleExtra(name: String, defValue: Double): Double = (extras[name] as? Number)?.toDouble() ?: defValue
    fun getSerializableExtra(name: String): java.io.Serializable? = extras[name] as? java.io.Serializable
    fun getDataString(): String? = data?.toString()
    fun setType(type: String?) = apply { this.type = type }

    fun setDataAndType(uri: android.net.Uri?, type: String?) = apply {
        data = uri
        this.type = type
    }
    fun addCategory(category: String?) = apply { categories += category ?: return@apply }

    /** Upstream wraps ACTION_SEND in a mailto: selector; kept as a plain field. */
    var selector: android.content.Intent? = null

    /** `Intent.clipData` — the share sheet attaches a clip to the intent. */
    var clipData: android.content.ClipData? = null

    fun setSelector(sel: android.content.Intent?) = apply { selector = sel }

    /**
     * No package on Windows resolves intent filters, so resolution always
     * fails; callers take their "no handler, fall back" branch — which is what
     * the desktop does anyway (it opens URLs in the system browser).
     */
    fun resolveActivity(pm: android.content.pm.PackageManager?): android.content.ComponentName? = null

    fun hasCategory(category: String?): Boolean = categories?.contains(category) == true
    fun setFlags(flags: Int) = apply { this.flags = flags }
    fun clone(): Intent = Intent(action, data).also { copy ->
        copy.type = type
        copy.flags = flags
        copy.`package` = `package`
        extras.forEach { (k, v) -> copy.extras[k] = v }
    }

    override fun toString(): String = "Intent(${action ?: ""}, ${data ?: ""})"

    companion object {

        const val URI_INTENT_SCHEME = 1

        /** Android returns null for an unparsable URI; upstream never checks, so neither do we. */
        @JvmStatic
        fun parseUri(uri: String?, flags: Int): android.content.Intent =
            Intent(ACTION_VIEW, android.net.Uri.parse(uri.orEmpty()))

        const val ACTION_MAIN = "android.intent.action.MAIN"
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val ACTION_SEND = "android.intent.action.SEND"
        const val ACTION_SEND_MULTIPLE = "android.intent.action.SEND_MULTIPLE"
        const val ACTION_EDIT = "android.intent.action.EDIT"
        const val ACTION_INSERT = "android.intent.action.INSERT"
        const val ACTION_PICK = "android.intent.action.PICK"
        const val ACTION_CREATE_DOCUMENT = "android.intent.action.CREATE_DOCUMENT"
        const val ACTION_OPEN_DOCUMENT = "android.intent.action.OPEN_DOCUMENT"
        const val ACTION_OPEN_DOCUMENT_TREE = "android.intent.action.OPEN_DOCUMENT_TREE"
        const val ACTION_GET_CONTENT = "android.intent.action.GET_CONTENT"
        const val ACTION_CHOOSER = "android.intent.action.CHOOSER"
        const val ACTION_SENDTO = "android.intent.action.SENDTO"
        const val ACTION_DIAL = "android.intent.action.DIAL"
        const val ACTION_VIEW_MULTIPLE = "android.intent.action.VIEW_MULTIPLE"

        const val CATEGORY_DEFAULT = "android.intent.category.DEFAULT"
        const val CATEGORY_BROWSABLE = "android.intent.category.BROWSABLE"
        const val CATEGORY_LAUNCHER = "android.intent.category.LAUNCHER"
        const val CATEGORY_OPENABLE = "android.intent.category.OPENABLE"

        const val EXTRA_TEXT = "android.intent.extra.TEXT"
        const val EXTRA_HTML_TEXT = "android.intent.extra.HTML_TEXT"
        const val EXTRA_STREAM = "android.intent.extra.STREAM"
        const val EXTRA_SUBJECT = "android.intent.extra.SUBJECT"
        const val EXTRA_TITLE = "android.intent.extra.TITLE"
        const val EXTRA_EMAIL = "android.intent.extra.EMAIL"
        const val EXTRA_CC = "android.intent.extra.CC"
        const val EXTRA_BCC = "android.intent.extra.BCC"
        const val EXTRA_MIME_TYPES = "android.intent.extra.MIME_TYPES"
        const val EXTRA_ALLOW_MULTIPLE = "android.intent.extra.ALLOW_MULTIPLE"
        const val EXTRA_INTENT = "android.intent.extra.INTENT"
        const val EXTRA_PACKAGE_NAME = "android.intent.extra.PACKAGE_NAME"

        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_ACTIVITY_CLEAR_TOP = 0x04000000
        const val FLAG_ACTIVITY_SINGLE_TOP = 0x20000000
        const val FLAG_ACTIVITY_CLEAR_TASK = 0x00008000
        const val FLAG_ACTIVITY_NO_HISTORY = 0x40000000
        const val FLAG_GRANT_READ_URI_PERMISSION = 0x1
        const val FLAG_GRANT_WRITE_URI_PERMISSION = 0x2
        const val FLAG_GRANT_PERSISTABLE_URI_PERMISSION = 0x40

        /** Windows has exactly one handler per intent, so a chooser is the intent itself. */
        @JvmStatic
        fun createChooser(target: Intent, title: CharSequence?): Intent =
            Intent(ACTION_CHOOSER, null).apply {
                putExtra(EXTRA_INTENT, target)
                putExtra(EXTRA_TITLE, title?.toString())
            }

        @JvmStatic
        fun createChooser(target: Intent, title: CharSequence?, sender: Any?): Intent =
            createChooser(target, title)

        @JvmStatic
        fun makeMainActivity(activity: ComponentName?): Intent = Intent(ACTION_MAIN, null)
    }
}

/** `ContentResolver` on the desktop: file:// and plain paths only. */
/** `ContentResolver.UriPermission` — the desktop never holds one. */
class UriPermission(
    val uri: android.net.Uri = android.net.Uri.parse(""),
    val isReadPermission: Boolean = false,
    val isWritePermission: Boolean = false,
    val persistedTime: Long = 0L,
)

class ContentResolver {
    /**
     * Only `file:` URIs and plain paths (v0.8.6, audit C P1-9).
     *
     * The old body was `FileInputStream(File(java.net.URI(uri.toString())))`, which
     * threw `IllegalArgumentException` for the FileProvider URIs (unescaped
     * backslashes / spaces) and `FileSystemNotFoundException` for content URIs.
     * A scheme the desktop has no provider for is reported as
     * `FileNotFoundException("unsupported scheme: …")` instead — an IOException
     * the callers already handle, with a message that says what happened.
     */
    fun openInputStream(uri: android.net.Uri): java.io.InputStream {
        val file = android.net.FileUriPaths.toFile(uri.toString())
        if (!file.isFile) throw java.io.FileNotFoundException("no such file: ${file.path}")
        return java.io.FileInputStream(file)
    }

    fun openOutputStream(uri: android.net.Uri): java.io.OutputStream {
        val file = android.net.FileUriPaths.toFile(uri.toString())
        file.parentFile?.mkdirs()
        return java.io.FileOutputStream(file)
    }

    /** Upstream calls the truncate-mode overload when publishing MediaStore rows. */
    fun openOutputStream(uri: android.net.Uri, mode: String?): java.io.OutputStream =
        openOutputStream(uri)

    /**
     * Persisted SAF grants. Windows folders are mounted by path, so there is no
     * system grant to take or release — the calls are accepted and ignored.
     */
    fun takePersistableUriPermission(uri: android.net.Uri, modeFlags: Int) {}

    fun releasePersistableUriPermission(uri: android.net.Uri, modeFlags: Int) {}

    fun getPersistedUriPermissions(): List<UriPermission> = emptyList()

    /** No content providers on the desktop: the row cannot be created. */
    fun insert(uri: android.net.Uri, values: android.content.ContentValues?): android.net.Uri? = null

    fun update(
        uri: android.net.Uri,
        values: android.content.ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    /**
     * Query a content provider. The desktop build has no providers, so this
     * returns null and callers take their "not found" branch.
     */
    fun query(
        uri: android.net.Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): android.database.Cursor? = null

    fun getType(uri: android.net.Uri): String? =
        java.net.URLConnection.guessContentTypeFromName(uri.lastPathSegment ?: "")
}
