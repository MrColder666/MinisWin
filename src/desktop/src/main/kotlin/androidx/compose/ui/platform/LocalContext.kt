package androidx.compose.ui.platform

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * `LocalContext` on the desktop: the process-wide desktop Context. Upstream
 * screens read it for preferences, resources and file paths.
 */
val LocalContext = staticCompositionLocalOf<Context> {
    com.openminis.desktop.platform.AppContext
}

/** `LocalConfiguration` equivalent — a fixed configuration with the app locale. */
val LocalConfiguration = staticCompositionLocalOf { android.content.res.Configuration() }
