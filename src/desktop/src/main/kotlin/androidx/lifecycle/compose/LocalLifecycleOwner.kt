package androidx.lifecycle.compose

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.lifecycle.LifecycleOwner
import androidx.compose.ui.platform.LocalLifecycleOwner as UiLocalLifecycleOwner

/**
 * `androidx.lifecycle.compose.LocalLifecycleOwner` — the location the newer upstream
 * imports use (older code imports the `androidx.compose.ui.platform` spelling, which is
 * shimmed too). Both resolve to the same desktop owner.
 */
val LocalLifecycleOwner: ProvidableCompositionLocal<LifecycleOwner> = UiLocalLifecycleOwner
