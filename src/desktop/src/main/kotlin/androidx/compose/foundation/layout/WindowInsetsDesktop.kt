package androidx.compose.foundation.layout

import androidx.compose.ui.unit.Density

/**
 * `WindowInsets.isImeVisible` is an Android-only extension in Compose Foundation
 * (`androidx.compose.foundation.layout.isImeVisible` imports it). Compose Desktop has
 * no software keyboard: the window is resized instead, so the IME never covers the
 * content and the flag is always false.
 */
val WindowInsets.Companion.isImeVisible: Boolean
    get() = false

/** The desktop counterpart of `WindowInsets.ime`'s bottom, kept for symmetry. */
fun WindowInsets.imeBottom(density: Density): Int = 0
