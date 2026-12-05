package androidx.window.core.layout

/**
 * `androidx.window.core.layout.WindowSizeClass` on the desktop.
 *
 * Upstream never builds one — it receives it from
 * `currentWindowAdaptiveInfo().windowSizeClass` and only asks the breakpoint
 * predicates below, using the two dp constants. Those are the real values from
 * `androidx.window` (EXPANDED starts at 840dp wide, MEDIUM at 480dp tall), so
 * the split-view decision (`ChatSplitScaffold.shouldUseTwoPane`) stays correct
 * once the size class is fed real window dimensions.
 */
class WindowSizeClass internal constructor(
    val minWidthDp: Int,
    val minHeightDp: Int,
) {
    fun isWidthAtLeastBreakpoint(widthDpBreakpoint: Int): Boolean = minWidthDp >= widthDpBreakpoint

    fun isWidthAtLeastBreakpoint(widthDpBreakpoint: Float): Boolean =
        minWidthDp >= widthDpBreakpoint

    fun isHeightAtLeastBreakpoint(heightDpBreakpoint: Int): Boolean = minHeightDp >= heightDpBreakpoint

    fun isHeightAtLeastBreakpoint(heightDpBreakpoint: Float): Boolean =
        minHeightDp >= heightDpBreakpoint

    companion object {
        const val WIDTH_DP_MEDIUM_LOWER_BOUND = 600
        const val WIDTH_DP_EXPANDED_LOWER_BOUND = 840
        const val HEIGHT_DP_MEDIUM_LOWER_BOUND = 480
        const val HEIGHT_DP_EXPANDED_LOWER_BOUND = 900

        /** Computes a size class from the window's current dp size. */
        @JvmStatic
        fun compute(widthDp: Int, heightDp: Int): WindowSizeClass =
            WindowSizeClass(widthDp, heightDp)
    }
}
