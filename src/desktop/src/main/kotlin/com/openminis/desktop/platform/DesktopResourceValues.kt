package com.openminis.desktop.platform

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.openminis.app.R
import com.openminis.app.logging.AppLogger
import java.awt.image.BufferedImage
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO

/**
 * The handful of resources the compiled desktop code actually asks for
 * (audit C P2-20).
 *
 * `android.content.res.Resources` on the desktop used to answer "nothing" to all
 * four resource kinds — `getColor` → opaque black, `getDimension` → 0,
 * `getDrawable` → null, `androidx.compose.ui.res.painterResource` → a
 * *transparent* painter. On a dark theme that is indistinguishable from "no
 * icon", which is how Settings → Appearance showed three empty app-icon tiles and
 * why any `painterResource`-drawn icon disappeared.
 *
 * What is mapped here is exactly what the ported sources reference — the ids were
 * collected with
 * `rg 'R\.(drawable|color|dimen|mipmap)\.' src/android/app/src/main/java` and
 * cross-checked against the ids the generated `com.openminis.app.R` declares
 * (`R.drawable.*` 22 ids, `R.mipmap.*` 3 ids, no `R.color.*` and no `R.dimen.*`
 * are compiled at all).
 *
 * Three answers, in this order:
 *
 *  1. **A real value** where one exists: the three launcher mipmaps are the app's
 *     own PNG (`/icons/minis.png`, the same artwork jpackage puts in the .exe);
 *     the tool / notification drawables map to the Material icon that is the
 *     Compose twin of that drawable (the same vocabulary
 *     `ChatToolFormatting.toolIconFor` uses).
 *  2. **A visible placeholder** for everything else — a filled grey square rather
 *     than a transparent one, so a gap is *visible* instead of looking like an
 *     empty space that the user cannot tell from a rendering bug.
 *  3. **A log line the first time each unmapped id is asked for**, which is how
 *     the next one gets mapped.
 */
object DesktopResourceValues {

    private const val TAG = "DesktopResources"

    /** Mid grey: readable on both the light and the dark theme. */
    private val PLACEHOLDER_COLOR = Color(0xFF9E9E9E)

    /** ARGB for the placeholder, for the `android.graphics` side of the port. */
    private const val PLACEHOLDER_ARGB = 0xFF9E9E9E.toInt()

    private val reported = ConcurrentHashMap<Int, Boolean>()

    // -- Colours ----------------------------------------------------------------

    /**
     * `Resources.getColor`.
     *
     * The generated `R` has no `color` block — the port keeps colours as literals
     * in `ChatToolFormatting.toolAccentColor` and friends — so every id is
     * unmapped in practice. Returning a placeholder instead of black matters:
     * black on a dark surface is invisible, i.e. the same bug as returning
     * nothing.
     */
    fun color(resId: Int): Int {
        mappedColor(resId)?.let { return it }
        reportOnce(resId, "colour")
        return PLACEHOLDER_ARGB
    }

    private fun mappedColor(resId: Int): Int? = when (resId) {
        // The port's own accents, kept resolvable for any caller that asks for
        // "the tool colour" through the resource API.
        R.drawable.ic_tool_terminal -> 0xFF34C759.toInt()
        R.drawable.ic_tool_description -> 0xFF32ADE6.toInt()
        R.drawable.ic_tool_note_add -> 0xFF007AFF.toInt()
        R.drawable.ic_tool_edit_note -> 0xFFFF9500.toInt()
        R.drawable.ic_tool_globe -> 0xFF007AFF.toInt()
        R.drawable.ic_tool_image -> 0xFFAF52DE.toInt()
        R.drawable.ic_tool_psychology -> 0xFFFF2D55.toInt()
        R.drawable.ic_tool_search -> 0xFF32ADE6.toInt()
        R.drawable.ic_tool_groups -> 0xFF8E44FF.toInt()
        else -> null
    }

    // -- Dimensions -------------------------------------------------------------

    /**
     * `Resources.getDimension` (px at 1.0 density — the desktop's dp == px).
     *
     * `R.dimen` is not compiled into the port at all, so the map below is empty by
     * construction; the fallback is a *sane* 0f rather than an invented 16 dp,
     * because a dimension this code passes to `Modifier.padding`/`height` must not
     * grow the layout out of nowhere. Callers that need "unknown" to be visible
     * are the drawable/painter paths, and those return a placeholder.
     */
    fun dimension(resId: Int): Float {
        mappedDimension(resId)?.let { return it }
        reportOnce(resId, "dimension")
        return 0f
    }

    /** No `R.dimen` id is compiled into the port, so nothing is mapped (see above). */
    private fun mappedDimension(resId: Int): Float? = null

    // -- Drawables (android.graphics) -------------------------------------------

    /** `Resources.getDrawable` / `ResourcesCompat.getDrawable`. */
    fun drawable(resId: Int): Drawable {
        mappedImage(resId)?.let { return BitmapDrawable(Bitmap.wrap(it)) }
        // A classic-View consumer (an ImageView in the overlay controller) cannot
        // take a Compose ImageVector, so a mapped id becomes a solid tile in its
        // accent colour — visible, and the same colour the Compose twin uses.
        if (vector(resId) != null) return BitmapDrawable(Bitmap.wrap(solidImage(48, 48, mappedColor(resId) ?: PLACEHOLDER_ARGB)))
        reportOnce(resId, "drawable")
        return BitmapDrawable(Bitmap.wrap(placeholderImage(48, 48)))
    }

    /**
     * A real image for the ids that have one on disk. The launcher mipmaps are the
     * app icon; the settings screen rasterises them into its three tiles.
     */
    private fun mappedImage(resId: Int): BufferedImage? = when (resId) {
        R.mipmap.ic_launcher,
        R.mipmap.ic_launcher_classic_light,
        R.mipmap.ic_launcher_classic_dark,
        -> appIconImage()
        else -> null
    }

    private val appIconCache = ConcurrentHashMap<String, BufferedImage>()

    private fun appIconImage(): BufferedImage? = appIconCache.computeIfAbsent("minis") {
        runCatching {
            val bytes = DesktopResourceValues::class.java.getResourceAsStream("/icons/minis.png")
                ?.use { it.readBytes() } ?: return@computeIfAbsent placeholderImage(192, 192)
            ImageIO.read(bytes.inputStream()) ?: placeholderImage(192, 192)
        }.onFailure { AppLogger.warning(TAG, "could not read /icons/minis.png: ${it.message}") }
            .getOrDefault(placeholderImage(192, 192))
    }

    // -- Compose painters -------------------------------------------------------

    /**
     * `androidx.compose.ui.res.painterResource`.
     *
     * Returns a real painter for the mapped ids and a **visible** placeholder for
     * the rest (a transparent painter was the bug: the icon area looked empty and
     * nothing said why).
     */
    @androidx.compose.runtime.Composable
    fun painter(resId: Int): Painter {
        mappedImage(resId)?.let { image ->
            return rememberBitmapPainter(resId, image)
        }
        val vector = vector(resId)
        if (vector != null) return rememberVectorPainter(vector)
        reportOnce(resId, "painter")
        return rememberPlaceholderPainter(resId)
    }

    @androidx.compose.runtime.Composable
    private fun rememberBitmapPainter(resId: Int, image: BufferedImage): Painter =
        androidx.compose.runtime.remember(resId) {
            BitmapPainter(image.toComposeImageBitmap())
        }

    @androidx.compose.runtime.Composable
    private fun rememberPlaceholderPainter(resId: Int): Painter =
        androidx.compose.runtime.remember(resId) { ColorPainter(PLACEHOLDER_COLOR) }

    /** The Material icon that stands in for one of the ported drawables. */
    fun vector(resId: Int): ImageVector? = when (resId) {
        R.drawable.ic_tool_terminal -> Icons.Filled.Terminal
        R.drawable.ic_tool_description -> Icons.Filled.Description
        R.drawable.ic_tool_note_add -> Icons.Filled.Description
        R.drawable.ic_tool_edit_note -> Icons.Filled.Description
        R.drawable.ic_tool_globe -> Icons.Filled.Language
        R.drawable.ic_tool_image -> Icons.Filled.Image
        R.drawable.ic_tool_psychology -> Icons.Filled.Psychology
        R.drawable.ic_tool_search -> Icons.Filled.Search
        R.drawable.ic_tool_groups -> Icons.Filled.Groups
        R.drawable.ic_tool_build -> Icons.Filled.Build
        R.drawable.ic_notification_question -> Icons.Filled.Notifications
        R.drawable.ic_notification_completed -> Icons.Filled.Notifications
        R.drawable.ic_notification_hourglass -> Icons.Filled.Notifications
        R.drawable.ic_notification_scheduled -> Icons.Filled.Notifications
        R.drawable.ic_launcher_monochrome -> Icons.Outlined.Folder
        R.drawable.ic_dialog_info -> Icons.Filled.Notifications
        R.drawable.ic_lock_lock,
        R.drawable.ic_lock_idle_alarm,
        -> Icons.Filled.Warning
        R.drawable.stat_sys_warning -> Icons.Filled.Warning
        R.drawable.ic_menu_close_clear_cancel -> Icons.Filled.Warning
        else -> null
    }

    // -- Helpers ---------------------------------------------------------------

    private fun placeholderImage(width: Int, height: Int): BufferedImage =
        solidImage(width, height, PLACEHOLDER_ARGB)

    private fun solidImage(width: Int, height: Int, argb: Int): BufferedImage {
        val image = BufferedImage(width.coerceAtLeast(1), height.coerceAtLeast(1), BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        try {
            g.color = java.awt.Color(argb, true)
            g.fillRect(0, 0, image.width, image.height)
        } finally {
            g.dispose()
        }
        return image
    }

    private fun reportOnce(resId: Int, kind: String) {
        if (reported.putIfAbsent(resId, true) != null) return
        AppLogger.debug(
            TAG,
            "unmapped $kind id 0x${resId.toString(16)} -> visible placeholder (map it in DesktopResourceValues)",
        )
    }

    /** `ImageBitmap` for the launcher mipmaps (used by the appearance preview). */
    fun imageBitmap(resId: Int): ImageBitmap? = mappedImage(resId)?.toComposeImageBitmap()

    /** `Bitmap` — the `android.graphics` twin, for callers that want one directly. */
    fun bitmap(resId: Int): Bitmap? = mappedImage(resId)?.let { Bitmap.wrap(it) }
}
