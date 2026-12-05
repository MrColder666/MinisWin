package coil.compose

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import coil.ImageLoader

/**
 * Coil 2's `coil.compose.LocalImageLoader`, kept as a nullable local.
 *
 * `ui/chat/share/ChatExportRenderer` provides a loader with hardware bitmaps off
 * for the offscreen export render:
 *
 *     CompositionLocalProvider(LocalImageLoader provides loader, …)
 *
 * When nothing is provided, the loader comes from
 * `LocalContext.current.imageLoader` — the application's `ImageLoaderFactory`, as
 * on Android. On Android this local is deprecated in favour of exactly that call;
 * here it stays the more specific override.
 */
val LocalImageLoader: ProvidableCompositionLocal<ImageLoader?> = staticCompositionLocalOf { null }
