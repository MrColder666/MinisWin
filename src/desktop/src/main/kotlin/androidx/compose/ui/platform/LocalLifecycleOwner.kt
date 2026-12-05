package androidx.compose.ui.platform

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/**
 * `androidx.compose.ui.platform.LocalLifecycleOwner` — the Compose Multiplatform
 * artifact dropped it (it lives in `androidx.lifecycle.compose` there, under a
 * different package), while the ported Android screens import the old location.
 *
 * Desktop has exactly one owner for the whole window, permanently RESUMED, so the
 * local resolves to that singleton by default; a screen that needs a narrower
 * owner can still override it with `CompositionLocalProvider`.
 */
private object DesktopLifecycleOwner : LifecycleOwner {
    override val lifecycle: Lifecycle = LifecycleRegistry(this).apply {
        currentState = Lifecycle.State.RESUMED
    }
}

val LocalLifecycleOwner: ProvidableCompositionLocal<LifecycleOwner> =
    staticCompositionLocalOf<LifecycleOwner> { DesktopLifecycleOwner }
