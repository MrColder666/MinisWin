package androidx.activity

/**
 * `androidx.activity.enableEdgeToEdge` / `androidx.activity.SystemBarStyle` on
 * the desktop.
 *
 * Edge-to-edge is a phone concept: a Windows window has a title bar drawn by the
 * OS and no status or navigation bar to colour. Both calls are no-ops, but
 * [SystemBarStyle] still exists because `MainActivity` builds one per theme
 * change and passes it to `enableEdgeToEdge`.
 */
class SystemBarStyle private constructor(
    val lightScrim: Int,
    val darkScrim: Int,
    val nightMode: Boolean?, // null = follow the system
    val detectDarkMode: ((Any?) -> Boolean)?,
) {
    companion object {
        @JvmStatic
        fun dark(scrim: Int): SystemBarStyle = SystemBarStyle(scrim, scrim, true, null)

        /** Light bars, with a dark scrim used behind them for icon contrast. */
        @JvmStatic
        fun light(scrim: Int, darkScrim: Int): SystemBarStyle =
            SystemBarStyle(scrim, darkScrim, false, null)

        @JvmStatic
        fun auto(
            lightScrim: Int,
            darkScrim: Int,
            detectDarkMode: (Any?) -> Boolean = { false },
        ): SystemBarStyle = SystemBarStyle(lightScrim, darkScrim, null, detectDarkMode)
    }
}

/** No-op: the desktop window's chrome is the OS's business. */
fun ComponentActivity.enableEdgeToEdge(
    statusBarStyle: SystemBarStyle = SystemBarStyle.auto(0, 0),
    navigationBarStyle: SystemBarStyle = SystemBarStyle.auto(0, 0),
) {
    // Nothing to draw under, and no bar colours to set.
}
