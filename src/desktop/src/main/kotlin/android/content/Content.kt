package android.content

import android.net.Uri

/**
 * Clipboard, broadcasts, components and `ContentValues` on the desktop.
 *
 * The clipboard is the real Windows clipboard through `java.awt.Toolkit`, so a
 * copy in the ported UI can be pasted into another application and vice versa.
 * Broadcasts have no system bus to travel on: [Context.sendBroadcast] delivers to
 * the receivers registered in [BroadcastRegistry] in-process, which covers the
 * app-internal receivers upstream registers at runtime.
 */

/** `android.content.ClipData`: one or more items, each holding text, a URI or an intent. */
class ClipData private constructor(private val label: CharSequence?, private val mimeTypes: Array<String>) {

    class Item {
        val text: CharSequence?
        val uri: Uri?
        val htmlText: String?
        val intent: Intent?

        constructor(text: CharSequence?) {
            this.text = text
            this.uri = null
            this.htmlText = null
            this.intent = null
        }

        constructor(uri: Uri?) {
            this.text = null
            this.uri = uri
            this.htmlText = null
            this.intent = null
        }

        constructor(intent: Intent?) {
            this.text = null
            this.uri = null
            this.htmlText = null
            this.intent = intent
        }

        constructor(text: CharSequence?, htmlText: String?) {
            this.text = text
            this.uri = null
            this.htmlText = htmlText
            this.intent = null
        }

        fun coerceToText(context: Context?): CharSequence =
            text ?: uri?.let { it.toString() } ?: intent?.let { it.toString() } ?: ""

        fun coerceToStyledText(context: Context?): CharSequence = coerceToText(context)

        override fun toString(): String = "ClipData.Item(${text ?: uri ?: intent})"
    }

    private val items = mutableListOf<Item>()

    val itemCount: Int get() = items.size

    fun getItemAt(index: Int): Item? = items.getOrNull(index)

    fun getDescription(): Description = Description(label, mimeTypes)

    fun addItem(item: Item) {
        if (item.text == null && item.uri == null && item.intent == null) {
            throw IllegalArgumentException("No item to add")
        }
        items += item
    }

    override fun toString(): String = "ClipData(${getItemAt(0)?.coerceToText(null) ?: ""})"

    class Description(val label: CharSequence?, private val mimeTypes: Array<String>) {
        fun getMimeTypeCount(): Int = mimeTypes.size
        fun getMimeType(index: Int): String = mimeTypes[index]
    }

    companion object {
        @JvmStatic
        fun newPlainText(label: CharSequence?, text: CharSequence?): ClipData =
            ClipData(label, arrayOf("text/plain")).apply { addItem(Item(text)) }

        @JvmStatic
        fun newHtmlText(label: CharSequence?, text: CharSequence?, htmlText: String?): ClipData =
            ClipData(label, arrayOf("text/html", "text/plain")).apply { addItem(Item(text, htmlText)) }

        @JvmStatic
        fun newRawUri(label: CharSequence?, uri: Uri?): ClipData =
            ClipData(label, arrayOf("application/octet-stream")).apply { addItem(Item(uri)) }

        @JvmStatic
        fun newUri(resolver: ContentResolver?, label: CharSequence?, uri: Uri?): ClipData =
            ClipData(label, arrayOf(resolver?.getType(uri ?: Uri.parse("")) ?: "*/*")).apply { addItem(Item(uri)) }

        @JvmStatic
        fun newIntent(label: CharSequence?, intent: Intent?): ClipData =
            ClipData(label, arrayOf("text/vnd.android.intent")).apply { addItem(Item(intent)) }
    }
}

/**
 * `android.content.ClipboardManager` over the AWT system clipboard.
 *
 * AWT's clipboard is unavailable in a headless JVM (tests, CLI runs), so every
 * operation is wrapped: without a display the clipboard degrades to an in-process
 * buffer, which keeps copy/paste assertions in the app working.
 */
open class ClipboardManager {

    private val fallback = arrayOfNulls<ClipData>(1)
    private val listeners = mutableListOf<OnPrimaryClipChangedListener>()

    /**
     * Both spellings are used upstream (`cm.primaryClip?.getItemAt(0)` and
     * `cm.setPrimaryClip(clip)`). The property getter/setter would take the JVM names
     * `getPrimaryClip`/`setPrimaryClip`, so they are renamed and the functions keep the
     * Android names.
     */
    @get:JvmName("primaryClipSnapshot")
    @set:JvmName("primaryClipUpdate")
    var primaryClip: ClipData?
        get() = read()
        set(value) {
            write(value)
        }

    open fun getPrimaryClip(): ClipData? = read()

    open fun setPrimaryClip(clip: ClipData) = write(clip)

    open fun hasPrimaryClip(): Boolean = read() != null

    open fun hasText(): Boolean = read()?.getItemAt(0)?.text != null

    open fun getText(): CharSequence? = read()?.getItemAt(0)?.text

    open fun clearPrimaryClip() {
        fallback[0] = null
        runCatching {
            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(""), null)
        }
        listeners.toList().forEach { runCatching { it.onPrimaryClipChanged() } }
    }

    open fun addPrimaryClipChangedListener(listener: OnPrimaryClipChangedListener) {
        listeners += listener
    }

    open fun removePrimaryClipChangedListener(listener: OnPrimaryClipChangedListener) {
        listeners -= listener
    }

    fun interface OnPrimaryClipChangedListener {
        fun onPrimaryClipChanged()
    }

    private fun read(): ClipData? {
        val awt = runCatching {
            val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
            clipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String
        }.getOrNull()
        if (awt != null) return ClipData.newPlainText("clipboard", awt)
        return fallback[0]
    }

    private fun write(clip: ClipData?) {
        fallback[0] = clip
        val text = clip?.getItemAt(0)?.coerceToText(null)?.toString()
        runCatching {
            val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(java.awt.datatransfer.StringSelection(text ?: ""), null)
        }
        listeners.toList().forEach { runCatching { it.onPrimaryClipChanged() } }
    }
}

/**
 * `android.content.BroadcastReceiver`. Registration and delivery live in
 * [BroadcastRegistry]; subclasses only implement `onReceive`.
 */
abstract class BroadcastReceiver {

    abstract fun onReceive(context: Context, intent: Intent)

    open fun goAsync(): PendingResult = PendingResult()

    open fun abortBroadcast() {}

    open fun setResultCode(code: Int) {}

    open fun setResultData(data: String?) {}

    open fun getResultCode(): Int = 0

    open fun getResultData(): String? = null

    /** Nothing is broadcast on the desktop, so ordered-broadcast extras are always empty. */
    open fun getResultExtras(makeMap: Boolean): android.os.Bundle? = android.os.Bundle()

    open fun isInitialStickyBroadcast(): Boolean = false

    class PendingResult {
        fun finish() {}
        fun setResultCode(code: Int) {}
        fun setResultData(data: String?) {}
        fun abortBroadcast() {}
    }
}

/** `android.content.IntentFilter`: action matching plus a category/data-scheme check. */
class IntentFilter {

    private val actions = mutableListOf<String>()
    private val categories = mutableListOf<String>()
    private val schemes = mutableListOf<String>()
    private val mimeTypes = mutableListOf<String>()
    private var priority = 0

    constructor()

    constructor(action: String) {
        addAction(action)
    }

    fun addAction(action: String) {
        if (action !in actions) actions += action
    }

    fun addCategory(category: String) {
        if (category !in categories) categories += category
    }

    fun addDataScheme(scheme: String) {
        if (scheme !in schemes) schemes += scheme
    }

    fun addDataType(type: String) {
        if (type !in mimeTypes) mimeTypes += type
    }

    fun addDataSchemeSpecificPart(schemeSpecificPart: String, type: Int) {}
    fun addDataAuthority(host: String?, port: String?) {}
    fun addDataPath(path: String, type: Int) {}

    fun countActions(): Int = actions.size
    fun getAction(index: Int): String = actions[index]
    fun countCategories(): Int = categories.size
    fun getCategory(index: Int): String = categories[index]
    fun setPriority(priority: Int) { this.priority = priority }

    fun hasAction(action: String?): Boolean = action != null && action in actions

    fun match(action: String?, type: String?, scheme: String?, data: Uri?, categories: Set<String>?): Int {
        if (action != null && !hasAction(action)) return NO_MATCH_ACTION
        if (categories != null && !this.categories.containsAll(categories)) return NO_MATCH_CATEGORY
        if (scheme != null && schemes.isNotEmpty() && scheme !in schemes) return NO_MATCH_DATA
        return MATCH_CATEGORY_EMPTY
    }

    companion object {
        const val MATCH_CATEGORY_EMPTY = 0x01000000
        const val MATCH_CATEGORY_SCHEME = 0x02000000
        const val MATCH_ACTION_EMPTY = 0x00200000
        const val MATCH_ACTION = 0x00400000
        const val NO_MATCH_ACTION = -3
        const val NO_MATCH_CATEGORY = -4
        const val NO_MATCH_TYPE = -5
        const val NO_MATCH_DATA = -2
        const val SYSTEM_HIGH_PRIORITY = 1000
        const val SYSTEM_LOW_PRIORITY = -1000
    }
}

/** `android.content.ComponentName`. */
class ComponentName : Comparable<ComponentName> {

    private val pkg: String
    private val cls: String

    constructor(packageName: String, className: String) {
        pkg = packageName
        cls = className
    }

    constructor(packageName: String, className: Class<*>) : this(packageName, className.name)

    constructor(context: Context, className: String) : this(context.packageName, className)

    constructor(context: Context, className: Class<*>) : this(context.packageName, className.name)

    /**
     * `ComponentName.getClassName()` — read as the property `component.className`
     * by the pending-intent/service dispatch. The setter-less `val` keeps the JVM
     * getter Android has.
     */
    val className: String get() = cls

    fun getShortClassName(): String = cls.removePrefix(pkg).removePrefix(".")

    fun flattenToString(): String = "$pkg/$cls"
    fun flattenToShortString(): String = "$pkg/${getShortClassName()}"
    fun toShortString(): String = flattenToShortString()

    override fun toString(): String = "ComponentInfo{$pkg/$cls}"
    override fun equals(other: Any?): Boolean = other is ComponentName && other.pkg == pkg && other.cls == cls
    override fun hashCode(): Int = pkg.hashCode() * 31 + cls.hashCode()
    override fun compareTo(other: ComponentName): Int = toString().compareTo(other.toString())

    companion object {
        @JvmStatic
        fun createRelative(packageName: String, className: String): ComponentName =
            ComponentName(packageName, if (className.startsWith(".")) packageName + className else className)

        @JvmStatic
        fun unflattenFromString(str: String?): ComponentName? {
            if (str.isNullOrEmpty()) return null
            val slash = str.indexOf('/')
            if (slash <= 0) return null
            val pkg = str.substring(0, slash)
            var cls = str.substring(slash + 1)
            if (cls.startsWith(".")) cls = pkg + cls
            return ComponentName(pkg, cls)
        }

        @JvmStatic
        fun readFromParcel(parcel: Any?): ComponentName? = null

        @JvmStatic
        fun writeToParcel(componentName: ComponentName?, parcel: Any?) {}
    }
}

/** `android.content.ContentValues`: an ordered column → value map. */
class ContentValues {

    private val map = LinkedHashMap<String, Any?>()

    constructor()

    constructor(values: ContentValues) {
        map.putAll(values.map)
    }

    constructor(size: Int) : this()

    fun put(key: String, value: String?) { map[key] = value }
    fun put(key: String, value: Int?) { map[key] = value }
    fun put(key: String, value: Long?) { map[key] = value }
    fun put(key: String, value: Boolean?) { map[key] = value }
    fun put(key: String, value: Byte?) { map[key] = value }
    fun put(key: String, value: Short?) { map[key] = value }
    fun put(key: String, value: Float?) { map[key] = value }
    fun put(key: String, value: Double?) { map[key] = value }
    fun put(key: String, value: ByteArray?) { map[key] = value }
    fun putNull(key: String) { map[key] = null }
    fun putAll(values: ContentValues) { map.putAll(values.map) }

    fun get(key: String): Any? = map[key]
    fun getAsString(key: String): String? = map[key]?.toString()
    fun getAsLong(key: String): Long? = (map[key] as? Number)?.toLong()
    fun getAsInteger(key: String): Int? = (map[key] as? Number)?.toInt()
    fun getAsBoolean(key: String): Boolean? = map[key] as? Boolean
    fun getAsDouble(key: String): Double? = (map[key] as? Number)?.toDouble()
    fun getAsByteArray(key: String): ByteArray? = map[key] as? ByteArray

    fun containsKey(key: String): Boolean = map.containsKey(key)
    fun keySet(): MutableSet<String> = map.keys
    fun valueSet(): Collection<Any?> = map.values
    fun size(): Int = map.size
    fun isEmpty(): Boolean = map.isEmpty()
    fun remove(key: String) { map.remove(key) }
    fun clear() { map.clear() }

    override fun toString(): String = map.toString()

    override fun equals(other: Any?): Boolean = other is ContentValues && other.map == map
    override fun hashCode(): Int = map.hashCode()
}

/** `android.content.ActivityNotFoundException`. */
class ActivityNotFoundException : RuntimeException {
    constructor() : super()
    constructor(name: String?) : super(name)
    constructor(name: String?, cause: Throwable?) : super(name, cause)
}

/** `android.content.ContentUris`. */
object ContentUris {
    @JvmStatic
    fun withAppendedId(contentUri: Uri, id: Long): Uri =
        Uri.parse(contentUri.toString().trimEnd('/') + "/" + id)

    @JvmStatic
    fun parseId(contentUri: Uri): Long =
        contentUri.lastPathSegment?.toLongOrNull() ?: -1L

    @JvmStatic
    fun appendId(builder: Uri.Builder, id: Long): Uri.Builder = builder.appendPath(id.toString())
}
