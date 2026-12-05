package androidx.core.view

/**
 * `androidx.core.view.WindowCompat` / `WindowInsetsCompat` /
 * `WindowInsetsControllerCompat` on the desktop.
 *
 * Windows has no status bar to tint, no insets to consume and no system bars to
 * hide, so every call here is a no-op. The parameters are typed `Any?` because
 * the desktop framework shim owns `android.view.Window` / `android.view.View`
 * and this layer must not constrain their shape: callers pass a real `Window`,
 * a `decorView`, a Compose `LocalView`, and sometimes a null-able of each.
 */
object WindowCompat {

    @JvmStatic
    fun setDecorFitsSystemWindows(window: Any?, decorFitsSystemWindows: Boolean) {
        // Windows has no decor-fitting concept.
    }

    @JvmStatic
    fun getInsetsController(window: Any?, view: Any?): WindowInsetsControllerCompat =
        WindowInsetsControllerCompat(window, view)

    @JvmStatic
    fun setDecorFitsSystemWindows(window: Any?, view: Any?, decorFitsSystemWindows: Boolean) {
        // Legacy (API < 30) signature, same no-op.
    }
}

/** `androidx.core.view.WindowInsetsCompat` — inset type masks only. */
class WindowInsetsCompat private constructor() {

    object Type {
        @JvmStatic
        fun statusBars(): Int = 1

        @JvmStatic
        fun navigationBars(): Int = 2

        @JvmStatic
        fun captionBar(): Int = 4

        @JvmStatic
        fun systemBars(): Int = statusBars() or navigationBars() or captionBar()

        @JvmStatic
        fun ime(): Int = 8

        @JvmStatic
        fun systemGestures(): Int = 16

        @JvmStatic
        fun mandatorySystemGestures(): Int = 32

        @JvmStatic
        fun displayCutout(): Int = 64

        @JvmStatic
        fun tappableElement(): Int = 128
    }
}

/**
 * `androidx.core.view.WindowInsetsControllerCompat`.
 *
 * The appearance flags are plain fields, so a caller that flips
 * `isAppearanceLightStatusBars` and restores it on dispose behaves correctly
 * even though nothing reads the value.
 */
class WindowInsetsControllerCompat(window: Any?, view: Any?) {

    var isAppearanceLightStatusBars: Boolean = false
    var isAppearanceLightNavigationBars: Boolean = false
    var systemBarsBehavior: Int = BEHAVIOR_DEFAULT

    fun hide(types: Int) {
        // No system bars to hide.
    }

    fun show(types: Int) {
        // No system bars to show.
    }

    companion object {
        const val BEHAVIOR_DEFAULT = 1
        const val BEHAVIOR_SHOW_BARS_BY_TOUCH = 0
        const val BEHAVIOR_SHOW_BARS_BY_SWIPE = 1
        const val BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE = 2
    }
}
