package androidx.core.content.res

/**
 * `androidx.core.content.res.ResourcesCompat` on the desktop.
 *
 * There is no `Resources` object graph here (see
 * `androidx.compose.ui.res.stringResource`, which reads the generated `R`
 * tables directly), so [getDrawable] returns null and every caller falls back
 * to its "no icon" branch.
 */
object ResourcesCompat {

    @JvmStatic
    fun getDrawable(res: Any?, id: Int, theme: Any?): Any? = null

    @JvmStatic
    fun getDrawable(res: Any?, id: Int, theme: Any?, lowLevelFallback: Boolean): Any? = null

    @JvmStatic
    fun getColor(res: Any?, id: Int, theme: Any?): Int = 0xFF000000.toInt()

    @JvmStatic
    fun getColorStateList(res: Any?, id: Int, theme: Any?): Any? = null

    @JvmStatic
    fun getFont(res: Any?, id: Int): Any? = null
}
