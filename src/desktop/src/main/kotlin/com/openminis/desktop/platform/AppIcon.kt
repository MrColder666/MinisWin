package com.openminis.desktop.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.decodeToImageBitmap

/**
 * The app icon for the window and the taskbar.
 *
 * Compose Desktop otherwise falls back to the default Kotlin logo, which is why
 * the installed app used to show that colourful triangle instead of Minis. The
 * same PNG is what jpackage puts into the .exe/.msi, so the window icon and the
 * file icon match.
 *
 * Decoded with `decodeToImageBitmap` (the multiplatform entry point that exists
 * in this Compose version) instead of an `ImageIO`/Skia converter: the desktop
 * `BufferedImage` extensions are not part of every Compose release, and this
 * path also accepts any PNG bytes we may want to hand it later.
 */
object AppIcon {
    fun load(): ImageBitmap? = runCatching {
        AppIcon::class.java.getResourceAsStream("/icons/minis.png")?.use { stream ->
            stream.readBytes().decodeToImageBitmap()
        }
    }.getOrNull()
}
