package com.openminis.desktop.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toImageBitmap
import javax.imageio.ImageIO

/**
 * The app icon for the window and the taskbar.
 *
 * Compose Desktop otherwise falls back to the default Kotlin logo, which is why
 * the installed app used to show that colourful triangle instead of Minis. The
 * same PNG is what jpackage puts into the .exe/.msi, so the window icon and the
 * file icon match.
 */
object AppIcon {
    fun load(): ImageBitmap? = runCatching {
        AppIcon::class.java.getResourceAsStream("/icons/minis.png")?.use { stream ->
            ImageIO.read(stream)?.toImageBitmap()
        }
    }.getOrNull()
}
