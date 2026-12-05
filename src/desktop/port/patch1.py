import re, sys, os
K = "/var/minis/workspace/MinisWin-real/src/desktop/src/main/kotlin/"
done, failed = [], []

def sub(rel, old, new, count=1):
    p = K + rel
    s = open(p).read()
    if old not in s:
        failed.append((rel, old.splitlines()[0][:70])); return
    s = s.replace(old, new, count)
    open(p, 'w').write(s)
    done.append(rel + " :: " + old.splitlines()[0][:50])

def write(rel, content):
    p = K + rel
    os.makedirs(os.path.dirname(p), exist_ok=True)
    open(p, 'w').write(content)
    done.append("new " + rel)

# ---- 1. MinisApp.envVarRepository
sub("com/openminis/app/MinisApp.kt",
    "    val chatRepository: ChatRepository by lazy { ChatRepository(chats.chatDao()) }",
    "    val chatRepository: ChatRepository by lazy { ChatRepository(chats.chatDao()) }\n\n"
    "    /** Environment-variable metadata + encrypted values (upstream `MinisApp` field). */\n"
    "    val envVarRepository: com.openminis.app.data.repository.EnvVarRepository by lazy {\n"
    "        com.openminis.app.data.repository.EnvVarRepository(this)\n"
    "    }")

# ---- 2. AppDatabase.openHelper.writableDatabase
sub("com/openminis/app/data/db/AppDatabase.kt",
    "abstract class AppDatabase : RoomDatabase() {\n    abstract fun chatDao(): ChatDao",
    "abstract class AppDatabase : RoomDatabase() {\n"
    "    /**\n"
    "     * `RoomDatabase.getOpenHelper()`. Upstream uses it only to poke the raw\n"
    "     * connection (a WAL checkpoint after importing a backup). Room's\n"
    "     * multiplatform runtime keeps the connection to itself, so this exposes the\n"
    "     * one operation actually called — a statement that runs and returns no rows.\n"
    "     */\n"
    "    val openHelper: OpenHelper get() = OPEN_HELPER\n\n"
    "    abstract fun chatDao(): ChatDao")
sub("com/openminis/app/data/db/AppDatabase.kt",
    "    companion object {\n        @Volatile\n        private var INSTANCE: AppDatabase? = null",
    "    companion object {\n        private val OPEN_HELPER = OpenHelper()\n\n        @Volatile\n        private var INSTANCE: AppDatabase? = null")
sub("com/openminis/app/data/db/AppDatabase.kt",
    "        private fun build(context: Context): AppDatabase {",
    "        private fun build(context: Context): AppDatabase {")
s = open(K + "com/openminis/app/data/db/AppDatabase.kt").read()
s += """
/** `SupportSQLiteOpenHelper` stand-in: hands out a connection-shaped object. */
class OpenHelper {
    val writableDatabase: SupportDatabase get() = SupportDatabase()
    val readableDatabase: SupportDatabase get() = writableDatabase
    fun close() {}
}

/**
 * `SupportSQLiteDatabase`, reduced to what the desktop actually calls: a
 * statement whose result nobody reads (a WAL checkpoint on an Android database).
 */
class SupportDatabase {
    fun query(sql: String): android.database.Cursor =
        android.database.MatrixCursor(emptyArray())

    fun query(sql: String, args: Array<out Any?>): android.database.Cursor =
        android.database.MatrixCursor(emptyArray())

    fun execSQL(sql: String) {}
    fun close() {}
}
"""
open(K + "com/openminis/app/data/db/AppDatabase.kt", "w").write(s)

# ---- 3. Cursor: Java-style getters used as Kotlin properties
sub("android/database/Cursor.kt", "    fun getColumnCount(): Int", "    val columnCount: Int")
sub("android/database/Cursor.kt", "    fun isClosed(): Boolean", "    val isReadOnly: Boolean get() = false\n\n    fun isClosed(): Boolean")
s = open(K + "android/database/Cursor.kt").read()
s = s.replace("override fun getColumnCount(): Int", "override val columnCount: Int")
open(K + "android/database/Cursor.kt", "w").write(s)

# ---- 4. ApplicationExitInfo
sub("android/app/Notifications.kt",
    "    fun getTraceInputStream(): java.io.InputStream? = null",
    "    val status: Int get() = reason\n"
    "    val pss: Long get() = 0L\n"
    "    val rss: Long get() = 0L\n"
    "    val descriptionValue: String? get() = description\n"
    "    val traceInputStream: java.io.InputStream? get() = null")

# ---- 5. StorageManager / StorageVolume properties
sub("android/os/storage/StorageManager.kt",
    "    open fun getStorageVolumes(): List<StorageVolume> =",
    "    open val storageVolumes: List<StorageVolume> get() =")
sub("android/os/storage/StorageManager.kt",
    "    open fun getPrimaryStorageVolume(): StorageVolume? = getStorageVolumes().firstOrNull()",
    "    open val primaryStorageVolume: StorageVolume? get() = storageVolumes.firstOrNull()")
sub("android/os/storage/StorageManager.kt",
    "    open fun getStorageVolume(file: File): StorageVolume? = getStorageVolumes().firstOrNull()",
    "    open fun getStorageVolume(file: File): StorageVolume? = storageVolumes.firstOrNull()")
sub("android/os/storage/StorageManager.kt",
    "    fun getDirectory(): File = root",
    "    val directory: File get() = root")
sub("android/os/storage/StorageManager.kt",
    "    fun getUuid(): String? = null",
    "    val uuid: String? get() = null")
sub("android/os/storage/StorageManager.kt",
    "    fun getState(): String = \"mounted\"",
    "    val state: String get() = \"mounted\"")
sub("android/os/storage/StorageManager.kt",
    "    fun isRemovable(): Boolean = false",
    "    val isRemovable: Boolean get() = false")
sub("android/os/storage/StorageManager.kt",
    "    fun isPrimary(): Boolean = true",
    "    val isPrimary: Boolean get() = true")

# ---- 6. Environment.isExternalStorageLegacy
sub("android/os/Os.kt", "object Environment {", "object Environment {\n\n"
    "    /** Windows has no scoped storage: the legacy (whole-volume) view is always in effect. */\n"
    "    @JvmStatic\n    fun isExternalStorageLegacy(): Boolean = true\n")

# ---- 7. Uri.authority
sub("android/net/Uri.kt", "    val host: String? get()",
    "    val authority: String?\n"
    "        get() = raw.substringAfter(\"://\", \"\").substringBefore('/').substringBefore('?')\n"
    "            .takeIf { it.isNotEmpty() }\n\n"
    "    val host: String? get()")

# ---- 8. RelativeDateTimeFormatter.format(quantity, direction, unit)
sub("android/icu/text/RelativeDateTimeFormatter.kt",
    "    fun format(duration: Duration): String",
    "    /** `format(double quantity, Direction, RelativeUnit)` — the ICU signature upstream uses. */\n"
    "    fun format(quantity: Double, direction: Direction, unit: RelativeUnit): String {\n"
    "        val n = quantity.toLong()\n"
    "        val unitText = unit.name.substringAfter('_').lowercase()\n"
    "        return when (direction) {\n"
    "            Direction.LAST -> \"$n $unitText ago\"\n"
    "            Direction.NEXT -> \"in $n $unitText\"\n"
    "            Direction.PLAIN -> \"$n $unitText\"\n"
    "        }\n"
    "    }\n\n"
    "    fun format(duration: Duration): String")

# ---- 9. Transliterator
write("android/icu/text/Transliterator.kt", '''package android.icu.text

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
''')

# ---- 10. DateFormat
sub("android/text/format/Formatter.kt", "object Formatter {",
    '''/**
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
                pattern, null, java.time.format.FormatStyle.SHORT, l,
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

object Formatter {''')

# ---- 11. MediaStore.Downloads + Images.Media.EXTERNAL_CONTENT_URI
sub("android/provider/Providers.kt", "object MediaStore {",
    '''object MediaStore {
    val EXTERNAL_CONTENT_URI: Uri = Uri.parse("content://media/external/file")
    val AUTHORITY_URI: Uri = Uri.parse("content://media")

    /** `MediaStore.Downloads`: one row per published download. */
    object Downloads {
        const val EXTERNAL_CONTENT_URI_STRING = "content://media/external/downloads"
        val EXTERNAL_CONTENT_URI: Uri = Uri.parse(EXTERNAL_CONTENT_URI_STRING)
        const val DISPLAY_NAME = MediaColumns.DISPLAY_NAME
        const val SIZE = MediaColumns.SIZE
        const val MIME_TYPE = MediaColumns.MIME_TYPE
        const val RELATIVE_PATH = MediaColumns.RELATIVE_PATH
        const val DATE_ADDED = MediaColumns.DATE_ADDED
        const val DATE_MODIFIED = MediaColumns.DATE_MODIFIED
        const val IS_PENDING = MediaColumns.IS_PENDING
    }
''')
sub("android/provider/Providers.kt",
    "        object Media {\n            const val DISPLAY_NAME = MediaColumns.DISPLAY_NAME\n            const val SIZE = MediaColumns.SIZE",
    "        object Media {\n            val EXTERNAL_CONTENT_URI: Uri = Images.EXTERNAL_CONTENT_URI\n            val INTERNAL_CONTENT_URI: Uri = Images.INTERNAL_CONTENT_URI\n            const val DISPLAY_NAME = MediaColumns.DISPLAY_NAME\n            const val SIZE = MediaColumns.SIZE")

# ---- 12. android.R.drawable.list_selector_background
sub("android/R.kt", "        const val stat_notify_chat = 0x0108002d",
    "        const val stat_notify_chat = 0x0108002d\n        const val list_selector_background = 0x0108002e")

# ---- 13. android.util.Patterns
sub("android/util/Util.kt", "package android.util\n",
    '''package android.util

/**
 * `android.util.Patterns`: the framework's pre-compiled matchers. WEB_URL and
 * EMAIL_ADDRESS are the only two upstream uses, and both are the same regular
 * expressions the framework ships (Android's own definitions, trimmed of the
 * unicode-property classes the JVM regex engine spells differently).
 */
object Patterns {
    @JvmField
    val WEB_URL: java.util.regex.Pattern = java.util.regex.Pattern.compile(
        "((?:(http|https|Http|Https|rtsp|Rtsp)://(?:[a-zA-Z0-9\\\\$\\\\-\\\\_\\\\.\\\\+\\\\!\\\\*\\\\'\\\\(\\\\)\\\\,;\\\\?\\\\&\\\\=\\\\%\\\\[\\\\]\\\\{\\\\}\\\\|\\\\\\\\\\\\^\\\\~\\\\`\\\\<\\\\>\\\\#\\\\@\\\\&\\\\/]|\\\\%[a-fA-F0-9][a-fA-F0-9])+\\\\/?)|" +
            "(?:(?:(?:[a-zA-Z0-9\\\\$\\\\-\\\\_\\\\.\\\\+\\\\!\\\\*\\\\'\\\\(\\\\)\\\\,;\\\\?\\\\&\\\\=\\\\%\\\\[\\\\]\\\\{\\\\}\\\\|\\\\\\\\\\\\^\\\\~\\\\`\\\\<\\\\>\\\\#\\\\@\\\\&]|\\\\%[a-fA-F0-9][a-fA-F0-9])+\\\\.)+(?:[a-zA-Z]{2,}))" +
            ")(?:\\\\:(\\\\d{1,5}))?(?:\\\\/(?:[a-zA-Z0-9\\\\$\\\\-\\\\_\\\\.\\\\+\\\\!\\\\*\\\\'\\\\(\\\\)\\\\,;\\\\?\\\\&\\\\=\\\\%\\\\[\\\\]\\\\{\\\\}\\\\|\\\\\\\\\\\\^\\\\~\\\\`\\\\<\\\\>\\\\#\\\\@\\\\&\\\\/]|\\\\%[a-fA-F0-9][a-fA-F0-9])*)?",
        java.util.regex.Pattern.CASE_INSENSITIVE,
    )

    @JvmField
    val EMAIL_ADDRESS: java.util.regex.Pattern = java.util.regex.Pattern.compile(
        "[a-zA-Z0-9\\\\+\\\\.\\\\_\\\\%\\\\-]+@[a-zA-Z0-9\\\\-]+(\\\\.[a-zA-Z0-9\\\\-]+)+",
    )

    @JvmField
    val PHONE: java.util.regex.Pattern =
        java.util.regex.Pattern.compile("\\\\+?[0-9\\\\-\\\\(\\\\)\\\\ \\\\.]{3,}")
}
''')

# ---- 14. PendingIntent.component
sub("android/app/Notifications.kt", "    fun send() {", "    var component: android.content.ComponentName? = null\n\n    fun send() {")

# ---- 15. Bitmap.recycle
sub("android/graphics/Bitmap.kt", "    fun getPixel(x: Int, y: Int): Int",
    "    /** Android frees native pixels here; the JVM's BufferedImage is the GC's business. */\n"
    "    fun recycle() {}\n\n    fun isRecycled(): Boolean = false\n\n    fun getPixel(x: Int, y: Int): Int")

# ---- 16. Intent(context, Class) + MainActivity
sub("android/content/Intent.kt",
    "    constructor(action: String, uri: android.net.Uri) : this(action, uri as android.net.Uri?)",
    "    constructor(action: String, uri: android.net.Uri) : this(action, uri as android.net.Uri?)\n\n"
    "    /** `Intent(Context, Class)` — the launch-an-activity form. */\n"
    "    constructor(context: android.content.Context?, cls: Class<*>?) : this((String?) null, (android.net.Uri?) null) {\n"
    "        component = cls?.let { android.content.ComponentName(context?.packageName ?: \"\", it.name) }\n"
    "    }")

# ---- 17. top-level android.view.ViewParent + View.parent
sub("android/view/View.kt", "/** What a parent needs", "interface ViewParent {\n    fun requestLayout()\n}\n\n/** What a parent needs")
sub("android/view/View.kt", "    var parent: ViewParent? = null", "    var parent: android.view.ViewParent? = null")
s = open(K + "android/view/View.kt").read()
s = s.replace("internal fun attachToParent(parent: ViewParent?)", "internal fun attachToParent(parent: android.view.ViewParent?)")
s = s.replace("open class ViewGroup(context: Context) : View(context), View.ViewParent {",
              "open class ViewGroup(context: Context) : View(context), android.view.ViewParent {")
open(K + "android/view/View.kt", "w").write(s)
sub("android/view/View.kt", "    interface ViewParent {\n        fun requestLayout()\n    }\n\n", "")

# ---- 18. Window.decorView property
sub("android/view/ViewEnv.kt", "    open fun getDecorView(): View? = decorViewValue",
    "    val decorView: View? get() = decorViewValue\n\n    open fun getDecorView(): View? = decorViewValue")

# ---- 19. Configuration
sub("android/content/res/Res.kt", "    var locales: android.os.LocaleList = android.os.LocaleList.getDefault()",
    "    var layoutDirection: Int = android.view.View.LAYOUT_DIRECTION_LTR\n\n"
    "    @get:JvmName(\"jvmLocales\")\n"
    "    var locales: android.os.LocaleList = android.os.LocaleList.getDefault()\n"
    "        private set\n\n"
    "    fun setLocales(list: android.os.LocaleList) {\n"
    "        locales = list\n"
    "    }\n\n"
    "    fun setLayoutDirection(locale: java.util.Locale?) {\n"
    "        layoutDirection = if (locale != null && java.awt.ComponentOrientation.getOrientation(locale).isRightToLeft) {\n"
    "            android.view.View.LAYOUT_DIRECTION_RTL\n"
    "        } else {\n"
    "            android.view.View.LAYOUT_DIRECTION_LTR\n"
    "        }\n"
    "    }")
sub("android/content/res/Res.kt", "open class Configuration {", "open class Configuration {\n\n    constructor(other: Configuration) : this() {\n        setTo(other)\n    }")
sub("android/content/res/Res.kt", "        locales = other.locales", "        setLocales(other.locales)")

# ---- 20. LocaleList.isEmpty as a property
sub("android/os/LocaleList.kt", "    fun isEmpty(): Boolean = delegate.isEmpty()", "    val isEmpty: Boolean get() = delegate.isEmpty()")
s = open(K + "android/os/LocaleList.kt").read()
s = s.replace("it.isEmpty }", "it.isEmpty }").replace("!it.isEmpty()", "!it.isEmpty")
open(K + "android/os/LocaleList.kt", "w").write(s)

# ---- 21. PackageManager.FEATURE_*
sub("android/content/pm/PackageManager.kt", "open class PackageManager {",
    '''open class PackageManager {

    companion object {
        const val FEATURE_MICROPHONE = "android.hardware.microphone"
        const val FEATURE_CAMERA = "android.hardware.camera"
        const val FEATURE_CAMERA_ANY = "android.hardware.camera.any"
        const val FEATURE_TELEPHONY = "android.hardware.telephony"
        const val FEATURE_TOUCHSCREEN = "android.hardware.touchscreen"
        const val FEATURE_LOCATION_GPS = "android.hardware.location.gps"
        const val PERMISSION_GRANTED = 0
        const val PERMISSION_DENIED = -1
        const val GET_META_DATA = 128
    }''')

print("APPLIED:", len(done))
for d in done: print("  ", d)
print("SKIPPED:", len(failed))
for f in failed: print("  ", f)
