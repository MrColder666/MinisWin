package android.content.res

import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.Locale

/**
 * `Resources` / `Configuration` / `AssetManager` on the desktop.
 *
 * Strings come from the generated `com.openminis.app.R.strings` table (the port
 * keeps upstream's resource ids and their values), plurals from `R.plurals`, and
 * colours are the ARGB literals the same table stores. `assets/` is read from the
 * installed application directory, which is where the packaging step puts it.
 */
open class Resources(private val context: Context? = null) {

    open val configuration: Configuration = Configuration()

    open val displayMetrics: DisplayMetrics = DisplayMetrics()

    /** Resolved through the app's string tables (Settings → Appearance → Language). */
    open fun getString(resId: Int): String = com.openminis.app.i18n.Strings.text(resId)

    open fun getString(resId: Int, vararg formatArgs: Any?): String =
        runCatching { String.format(getString(resId), *formatArgs) }.getOrDefault(getString(resId))

    open fun getText(resId: Int): CharSequence = getString(resId)

    /** `plurals` collapse to their id's default string: the port keeps one form. */
    open fun getQuantityString(resId: Int, quantity: Int): String =
        com.openminis.app.R.strings[resId] ?: ""

    open fun getQuantityString(resId: Int, quantity: Int, vararg formatArgs: Any?): String =
        runCatching { String.format(getQuantityString(resId, quantity), *formatArgs) }
            .getOrDefault(getQuantityString(resId, quantity))

    open fun getStringArray(resId: Int): Array<String> =
        com.openminis.app.R.strings[resId]?.split('|')?.toTypedArray() ?: emptyArray()

    open fun getIntArray(resId: Int): IntArray = IntArray(0)

    /**
     * Colours come from `DesktopResourceValues` (audit C P2-20).
     *
     * The generated table carries strings only, and this used to return opaque
     * black for every id — invisible on a dark surface, i.e. the same user-visible
     * bug as returning nothing. Mapped ids get their real value; an unmapped one
     * gets a mid-grey placeholder and one log line.
     */
    open fun getColor(resId: Int): Int = com.openminis.desktop.platform.DesktopResourceValues.color(resId)

    open fun getColor(resId: Int, theme: Theme?): Int = getColor(resId)

    open fun getColorStateList(resId: Int): android.content.res.ColorStateList = ColorStateList(getColor(resId))

    /** See `DesktopResourceValues.dimension`: no `R.dimen` id is compiled here. */
    open fun getDimension(resId: Int): Float = com.openminis.desktop.platform.DesktopResourceValues.dimension(resId)

    open fun getDimensionPixelSize(resId: Int): Int = getDimension(resId).toInt()

    open fun getDimensionPixelOffset(resId: Int): Int = getDimension(resId).toInt()

    /**
     * A real drawable for the ids that have one, a visible placeholder otherwise
     * (audit C P2-20). `null` was the reason the appearance preview tiles were
     * empty: the caller falls back to a 1×1 transparent bitmap.
     */
    open fun getDrawable(resId: Int): android.graphics.drawable.Drawable? =
        com.openminis.desktop.platform.DesktopResourceValues.drawable(resId)

    open fun getBoolean(resId: Int): Boolean = false

    open fun getInteger(resId: Int): Int = 0

    open fun getIdentifier(name: String, defType: String?, defPackage: String?): Int = 0

    open fun getResourceName(resId: Int): String = "res/$resId"

    open fun getResourceEntryName(resId: Int): String = resId.toString()

    open fun openRawResource(resId: Int): InputStream = throw NotFoundException("raw resource $resId")

    open fun openRawResourceFd(resId: Int): Any? = null

    open fun getAssets(): AssetManager = AssetManager(context)

    class NotFoundException(message: String?) : RuntimeException(message)

    /** `Resources.Theme` — attribute lookups have no resource table to read. */
    open class Theme {
        open fun resolveAttribute(attr: Int, outValue: android.util.TypedValue, resolveRefs: Boolean): Boolean = false
        open fun obtainStyledAttributes(attrs: IntArray): TypedArray = TypedArray()
    }

    open class TypedArray {
        fun getString(index: Int): String? = null
        fun getColor(index: Int, defValue: Int): Int = defValue
        fun getDimension(index: Int, defValue: Float): Float = defValue
        fun recycle() {}
    }
}

class ColorStateList(val defaultColor: Int) {
    fun getColorForState(state: IntArray?, defaultColor: Int): Int = defaultColor
}

class DisplayMetrics {
    var density: Float = 1f
    var densityDpi: Int = 96
    var scaledDensity: Float = 1f
    var widthPixels: Int = 0
    var heightPixels: Int = 0
    var xdpi: Float = 96f
    var ydpi: Float = 96f
}

/**
 * `android.content.res.Configuration`. A Windows window is a keyboard device with a
 * resizable surface, so the keyboard fields report what upstream's layout code
 * branches on for a hardware-keyboard tablet.
 */
open class Configuration {

    constructor()

    constructor(other: Configuration) : this() {
        setTo(other)
    }

    @get:JvmName("jvmLocale")
    @set:JvmName("jvmSetLocale")
    var locale: Locale = Locale.getDefault()
    var layoutDirection: Int = 0

    @get:JvmName("jvmLocales")
    var locales: android.os.LocaleList = android.os.LocaleList.getDefault()
        private set

    fun setLocales(list: android.os.LocaleList) {
        locales = list
    }

    fun setLayoutDirection(locale: java.util.Locale?) {
        layoutDirection = if (locale != null && !java.awt.ComponentOrientation.getOrientation(locale).isLeftToRight) {
            1
        } else {
            0
        }
    }
    var orientation: Int = ORIENTATION_LANDSCAPE
    var screenWidthDp: Int = 1280
    var screenHeightDp: Int = 800
    var smallestScreenWidthDp: Int = 800
    var densityDpi: Int = 96
    var fontScale: Float = 1f
    var keyboard: Int = KEYBOARD_QWERTY
    var hardKeyboardHidden: Int = HARDKEYBOARDHIDDEN_NO
    var keyboardHidden: Int = KEYBOARDHIDDEN_NO
    var navigation: Int = NAVIGATION_NONAV
    var navigationHidden: Int = NAVIGATIONHIDDEN_NO
    var touchscreen: Int = TOUCHSCREEN_FINGER
    var uiMode: Int = UI_MODE_TYPE_DESK
    var screenLayout: Int = SCREENLAYOUT_SIZE_XLARGE

    fun setTo(other: Configuration) {
        locale = other.locale
        setLocales(other.locales)
        orientation = other.orientation
        screenWidthDp = other.screenWidthDp
        screenHeightDp = other.screenHeightDp
        densityDpi = other.densityDpi
        fontScale = other.fontScale
    }

    fun setLocale(locale: Locale?) {
        this.locale = locale ?: Locale.getDefault()
        this.locales = android.os.LocaleList(this.locale)
    }

    fun updateFrom(other: Configuration) = setTo(other)

    override fun toString(): String =
        "Configuration(locale=$locale, ${screenWidthDp}x${screenHeightDp}dp, orientation=$orientation)"

    companion object {
        const val ORIENTATION_UNDEFINED = 0
        const val ORIENTATION_PORTRAIT = 1
        const val ORIENTATION_LANDSCAPE = 2
        const val ORIENTATION_SQUARE = 3

        const val KEYBOARD_UNDEFINED = 0
        const val KEYBOARD_NOKEYS = 1
        const val KEYBOARD_QWERTY = 2
        const val KEYBOARD_12KEY = 3

        const val KEYBOARDHIDDEN_UNDEFINED = 0
        const val KEYBOARDHIDDEN_NO = 1
        const val KEYBOARDHIDDEN_YES = 2

        const val HARDKEYBOARDHIDDEN_UNDEFINED = 0
        const val HARDKEYBOARDHIDDEN_NO = 1
        const val HARDKEYBOARDHIDDEN_YES = 2

        const val NAVIGATION_UNDEFINED = 0
        const val NAVIGATION_NONAV = 1
        const val NAVIGATION_DPAD = 2
        const val NAVIGATION_TRACKBALL = 3
        const val NAVIGATION_WHEEL = 4

        const val NAVIGATIONHIDDEN_UNDEFINED = 0
        const val NAVIGATIONHIDDEN_NO = 1
        const val NAVIGATIONHIDDEN_YES = 2

        const val TOUCHSCREEN_UNDEFINED = 0
        const val TOUCHSCREEN_NOTOUCH = 1
        const val TOUCHSCREEN_STYLUS = 2
        const val TOUCHSCREEN_FINGER = 3

        const val UI_MODE_TYPE_UNDEFINED = 0
        const val UI_MODE_TYPE_NORMAL = 1
        const val UI_MODE_TYPE_DESK = 2
        const val UI_MODE_TYPE_CAR = 3
        const val UI_MODE_TYPE_TELEVISION = 4
        const val UI_MODE_NIGHT_NO = 0x10
        const val UI_MODE_NIGHT_YES = 0x20

        const val SCREENLAYOUT_SIZE_UNDEFINED = 0
        const val SCREENLAYOUT_SIZE_SMALL = 1
        const val SCREENLAYOUT_SIZE_NORMAL = 2
        const val SCREENLAYOUT_SIZE_LARGE = 3
        const val SCREENLAYOUT_SIZE_XLARGE = 4
    }
}

/**
 * `AssetManager`: the packaged `assets/` tree next to the running application.
 * `com.openminis.desktop.platform.AppPaths` records where that is; until it does,
 * the working directory is used, which is what a Compose Desktop dev run has.
 */
open class AssetManager(private val context: Context? = null) {

    private fun root(): File =
        listOf(
            File(android.content.Context.root().toFile(), "assets"),
            File(context?.filesDir?.parentFile ?: File("."), "assets"),
            File("assets"),
            File("../assets"),
        ).firstOrNull { it.isDirectory } ?: File(android.content.Context.root().toFile(), "assets")

    open fun open(path: String): InputStream {
        val file = File(root(), path)
        if (!file.exists()) throw java.io.FileNotFoundException("asset $path")
        return file.inputStream()
    }

    open fun open(path: String, accessMode: Int): InputStream = open(path)

    open fun list(path: String): Array<String> = File(root(), path).list() ?: emptyArray()

    open fun close() {}
}
