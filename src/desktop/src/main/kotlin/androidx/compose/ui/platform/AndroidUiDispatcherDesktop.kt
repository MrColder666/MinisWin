package androidx.compose.ui.platform

import kotlin.coroutines.CoroutineContext

/**
 * `androidx.compose.ui.platform.AndroidUiDispatcher` is Android-only. Upstream
 * (DecorativeAnimation) builds its scope from `AndroidUiDispatcher.Main`, which is a
 * `CoroutineContext`; on the desktop the Swing dispatcher plays that role.
 */
object AndroidUiDispatcher {

    @JvmField
    val Main: CoroutineContext = kotlinx.coroutines.Dispatchers.Main
}
