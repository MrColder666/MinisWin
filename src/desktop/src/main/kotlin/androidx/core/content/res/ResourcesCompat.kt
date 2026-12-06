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

    /**
     * audit C P2-20: this used to return `null`, so every caller fell back to its
     * "no icon" branch — Settings → Appearance turned the app-icon tiles into
     * transparent 1×1 bitmaps. The desktop resource table now answers with a real
     * drawable (the packaged artwork for the launcher mipmaps, a visible
     * placeholder for an unmapped id).
     */
    @JvmStatic
    fun getDrawable(res: Any?, id: Int, theme: Any?): Any? =
        com.openminis.desktop.platform.DesktopResourceValues.drawable(id)

    @JvmStatic
    fun getDrawable(res: Any?, id: Int, theme: Any?, lowLevelFallback: Boolean): Any? =
        com.openminis.desktop.platform.DesktopResourceValues.drawable(id)

    @JvmStatic
    fun getColor(res: Any?, id: Int, theme: Any?): Int =
        com.openminis.desktop.platform.DesktopResourceValues.color(id)

    @JvmStatic
    fun getColorStateList(res: Any?, id: Int, theme: Any?): Any? = null

    @JvmStatic
    fun getFont(res: Any?, id: Int): Any? = null
}
