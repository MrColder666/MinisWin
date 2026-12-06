package com.openminis.desktop.system

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import com.openminis.app.logging.AppLogger
import com.openminis.desktop.platform.AppPaths
import org.json.JSONObject
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Toolkit
import java.io.File

/**
 * Where the main window was, and how big it may be (audit A P2-12).
 *
 * Two problems, one cause: the sizes in `Main.kt` were *constants*.
 *
 *  1. `DpSize(1180.dp, 820.dp)` and `580.dp × 780.dp` were assumed to fit. On a
 *     1366×768 laptop at 150 % scaling the usable desktop is 910×512 *logical*
 *     pixels, so the 桌面设置 window was taller than the screen and its bottom
 *     buttons (确定 / 测试通知) could not be reached at all.
 *  2. Nothing was remembered: every launch was 1180×820 again, wherever Windows
 *     decided to put it.
 *
 * ## Why "logical pixels" are dp here
 *
 * `GraphicsEnvironment.getMaximumWindowBounds()` reports **user-space** bounds:
 * on a HiDPI screen the AWT/Java2D layer has already divided by the display
 * scale, and Compose Desktop lays out dp in the same user space (its `Density`
 * is 1.0 unless the app overrides it). So the numbers below are directly
 * comparable to `DpSize` — no `density` conversion, which would double-apply the
 * 150 % and make the window *smaller* than intended.
 *
 * ## What is stored
 *
 * `%LOCALAPPDATA%\Minis\config\desktop.json`, one `window` object:
 *
 * ```json
 * { "window": { "x": 120, "y": 80, "w": 1180, "h": 820, "maximized": false } }
 * ```
 *
 * The file is read and written as a whole `JSONObject` so a future key can be
 * added without migrating anything.
 *
 * ## v0.9.2: the rectangle is clamped, not trusted and not dropped
 *
 * v0.9.1 only asked "does the saved position still touch a monitor?" and, when
 * it did not, ignored the position. That misses the rectangle that *partly*
 * overlaps the screen, which is the one users create: drag the window so 60 px
 * of it are past the left edge (or let a maximised frame's `-8` bounds be saved),
 * and the layout comes back with its leftmost column — the sidebar header, the
 * onboarding cards — sliced off at `x = 0`, with the rest of the window still
 * "on screen" so nothing complains.
 *
 * So [restore] now guarantees, for the size [clampSize] already reduced to fit
 * the work area, that the whole rectangle is inside that work area; [save] clamps
 * the same way before it writes, so a bad rectangle can never become the next
 * launch's input; and [ensureVisible] checks the frame AWT actually produced
 * once, on first show and after a re-show from the tray. A window dragged
 * off-screen therefore always comes back visible, at the size the user chose, one
 * edge in from where it was — not centred, not resized.
 */
object WindowGeometryStore {

    private const val TAG = "WindowGeometry"

    private const val FILE_NAME = "desktop.json"
    private const val KEY_WINDOW = "window"

    /** Smallest window that still shows the shell (dock included). */
    private val MIN_SIZE = DpSize(720.dp, 480.dp)

    /**
     * What to restore: a size that already fits this screen, a position when it
     * is still on a monitor, and whether the window was maximised.
     */
    data class Geometry(
        val size: DpSize,
        val position: WindowPosition?,
        val maximized: Boolean,
    )

    /** Last value this process wrote, so `save` can skip a no-op rewrite. */
    @Volatile
    private var lastWritten: String? = null

    // -- Screen -----------------------------------------------------------------

    /**
     * The usable desktop, in the same units as `DpSize` (see the class comment).
     *
     * Falls back to the whole screen, then to a modest 1024×700: a headless or
     * unusual session must still produce a window the user can see rather than a
     * `0×0` clamp.
     */
    fun maximumBounds(): Rectangle {
        runCatching {
            val bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
            if (bounds != null && bounds.width > 200 && bounds.height > 200) return bounds
        }.onFailure { AppLogger.warning(TAG, "maximumWindowBounds unavailable: ${it.message}") }
        runCatching {
            val screen = Toolkit.getDefaultToolkit().screenSize
            if (screen != null && screen.width > 200 && screen.height > 200) {
                // screenSize is in pixels; divide by the display scale so the
                // answer is in the same user space as maximumWindowBounds.
                val scale = displayScale()
                return Rectangle(0, 0, (screen.width / scale).toInt(), (screen.height / scale).toInt())
            }
        }.onFailure { AppLogger.warning(TAG, "screenSize unavailable: ${it.message}") }
        return Rectangle(0, 0, 1024, 700)
    }

    /** Display scale (1.0, 1.25, 1.5 …), used only for the pixel-based fallback. */
    private fun displayScale(): Float = runCatching {
        val gc = GraphicsEnvironment.getLocalGraphicsEnvironment()
            .defaultScreenDevice.defaultConfiguration
        // AffineTransform.getScaleX() is a double; keep the whole helper in Float.
        val scale = gc.defaultTransform.scaleX.toFloat()
        if (scale.isFinite() && scale > 0.1f) scale else 1f
    }.getOrDefault(1f)

    /**
     * [size] reduced so it fits [bounds] with [margin] to spare on each side.
     * Never smaller than [MIN_SIZE] — unless the screen itself is, in which case
     * the screen wins (a window bigger than the monitor is the bug being fixed).
     */
    fun clampSize(size: DpSize, bounds: Rectangle = maximumBounds(), margin: Int = 16): DpSize {
        val maxWidth = (bounds.width - margin * 2).coerceAtLeast(320)
        val maxHeight = (bounds.height - margin * 2).coerceAtLeast(240)
        val width = size.width.value.coerceAtMost(maxWidth.toFloat()).coerceAtLeast(
            MIN_SIZE.width.value.coerceAtMost(maxWidth.toFloat()),
        )
        val height = size.height.value.coerceAtMost(maxHeight.toFloat()).coerceAtLeast(
            MIN_SIZE.height.value.coerceAtMost(maxHeight.toFloat()),
        )
        return DpSize(width.dp, height.dp)
    }

    /**
     * True when [position] still lands on a monitor. A saved x/y from a screen
     * that is gone would otherwise put the window off-screen with no way back —
     * `rememberWindowState` trusts what it is given.
     *
     * v0.9.2: this is now **diagnostic only**. It used to be the *gate* — a
     * position that failed it was dropped and the OS placed the window — which
     * missed the case that actually happened on a real machine: a rectangle that
     * is only *partly* off-screen (a title bar at `y < 0` from a maximised
     * frame's `-8`, or `x = -45` from a drag) passed the probe at `x+40, y+12`
     * and was restored as-is, with the leftmost column of the UI sliced off at
     * `x = 0`. [clampPosition] fixes the rectangle itself, so every saved
     * position is now used *and* made visible instead of being thrown away.
     */
    fun isOnScreen(position: WindowPosition): Boolean = runCatching {
        val x = position.x.value
        val y = position.y.value
        if (!x.isFinite() || !y.isFinite()) return false
        val devices = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
        if (devices.isEmpty()) return true
        // A title-bar-sized point is enough: the user must be able to grab it.
        devices.any { device ->
            val bounds = device.defaultConfiguration.bounds
            val probe = Rectangle(x.toInt() + 40, y.toInt() + 12, 1, 1)
            bounds.intersects(probe) || bounds.contains(probe)
        }
    }.getOrDefault(true)

    /**
     * [position] moved so that the whole [size] rectangle is inside [bounds].
     *
     * The rule for a restored window (v0.9.2):
     *
     * ```
     * x ∈ [bounds.x, bounds.x + bounds.width  - visibleWidth ]   // never left of the work area
     * y ∈ [bounds.y, bounds.y + bounds.height - visibleHeight]   // never above it (y ≥ 0)
     * ```
     *
     * where `visible*` is the window's own size capped at the work area, so a
     * rectangle *larger* than the screen keeps its top-left corner on screen
     * instead of producing an inverted range. The **size is not changed here** —
     * [clampSize] has already shrunk anything oversized — and the position is
     * only moved, never scaled, so a window the user dragged mostly off the right
     * edge comes back at the right edge with the size they chose.
     *
     * Deliberately *not* "centre it": a window that was 20 px off-screen should
     * come back 20 px in, not jump to the middle of the monitor.
     */
    fun clampPosition(
        size: DpSize,
        position: WindowPosition,
        bounds: Rectangle = maximumBounds(),
    ): WindowPosition {
        val width = size.width.value
        val height = size.height.value
        val visibleWidth = width.coerceAtMost(bounds.width.toFloat())
        val visibleHeight = height.coerceAtMost(bounds.height.toFloat())
        val minX = bounds.x.toFloat()
        val minY = bounds.y.toFloat()
        val maxX = (bounds.x + bounds.width).toFloat() - visibleWidth
        val maxY = (bounds.y + bounds.height).toFloat() - visibleHeight
        val x = position.x.value.coerceIn(minX, maxX.coerceAtLeast(minX))
        val y = position.y.value.coerceIn(minY, maxY.coerceAtLeast(minY))
        return WindowPosition(x.dp, y.dp)
    }

    /**
     * The same clamp in AWT units, for a frame that is already on screen.
     *
     * `maximumWindowBounds` and AWT's `Frame.bounds` are both in Java2D user
     * space (the display scale is already applied to both), so they are directly
     * comparable — see the class comment.
     *
     * **Multi-monitor caveat (documented, not solved):** this uses the *primary*
     * work area, so on a two-monitor desk a window that legitimately lives on the
     * secondary screen would be pulled onto the primary if it does not overlap
     * the primary work area. That is why it is only applied when the rectangle is
     * *entirely* outside every screen (`intersectsNoScreen`) or when the caller
     * explicitly asks for it at startup — never on a routine move. Doing it right
     * needs per-device `GraphicsConfiguration` work areas plus the DPI of the
     * configuration under the window, which is out of scope for this fix; the
     * single-monitor case (every machine this was reported on) is exact.
     */
    fun clampRectangle(rectangle: Rectangle, bounds: Rectangle = maximumBounds()): Rectangle {
        val width = rectangle.width.coerceAtMost(bounds.width).coerceAtLeast(200)
        val height = rectangle.height.coerceAtMost(bounds.height).coerceAtLeast(160)
        val maxX = bounds.x + bounds.width - width
        val maxY = bounds.y + bounds.height - height
        val x = rectangle.x.coerceIn(bounds.x, maxX.coerceAtLeast(bounds.x))
        val y = rectangle.y.coerceIn(bounds.y, maxY.coerceAtLeast(bounds.y))
        return Rectangle(x, y, width, height)
    }

    /** True when [rectangle] shares no pixel with any screen device. */
    private fun intersectsNoScreen(rectangle: Rectangle): Boolean = runCatching {
        val devices = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
        if (devices.isEmpty()) return false
        devices.none { it.defaultConfiguration.bounds.intersects(rectangle) }
    }.getOrDefault(false)

    /**
     * Makes a **non-maximised** frame visible, exactly once, when it is not.
     *
     * The second half of the v0.9.2 fix. [restore] clamps what the app *asks*
     * for, but by then Compose has already applied it through `windowState` and
     * Windows may have adjusted it (a DPI change, a snap, a saved `-8`); this is
     * the check on what the frame *got*. It is called once on `windowOpened` and
     * again after a re-show from the tray, and it is deliberately a no-op in the
     * common case:
     *
     *  - never runs on a maximised frame (`MAXIMIZED_BOTH`) — resizing or moving
     *    one is exactly what un-maximises it, which is defect 1's mechanism
     *    (see `WindowController.forceRepaint`);
     *  - never moves a frame that is fully inside the work area;
     *  - never moves a frame that is on another monitor (`intersectsNoScreen`).
     *
     * @return true when the frame was moved (and the caller should log it).
     */
    fun ensureVisible(frame: java.awt.Frame, reason: String): Boolean = runCatching {
        if (!frame.isDisplayable) return false
        if ((frame.extendedState and java.awt.Frame.MAXIMIZED_BOTH) != 0) return false
        val bounds = maximumBounds()
        val current = frame.bounds
        val fits = bounds.contains(current)
        if (fits) return false
        if (!intersectsNoScreen(current) && !bounds.intersects(current)) return false
        val clamped = clampRectangle(current, bounds)
        if (clamped == current) return false
        frame.bounds = clamped
        AppLogger.info(
            TAG,
            "frame $current was outside the work area $bounds ($reason); clamped to $clamped",
        )
        true
    }.onFailure {
        AppLogger.warning(TAG, "could not verify the frame's position ($reason): ${it.message}")
    }.getOrDefault(false)


    // -- Persistence ------------------------------------------------------------

    private fun configFile(): File = AppPaths.config.resolve(FILE_NAME).toFile()

    /** The stored geometry, or [defaultSize] clamped to this screen. */
    fun restore(defaultSize: DpSize): Geometry {
        val bounds = maximumBounds()
        val fallback = Geometry(clampSize(defaultSize, bounds), position = null, maximized = false)
        return runCatching {
            val file = configFile()
            if (!file.isFile) return@runCatching fallback
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val window = root.optJSONObject(KEY_WINDOW) ?: return@runCatching fallback
            val width = window.optDouble("w", -1.0)
            val height = window.optDouble("h", -1.0)
            val size = if (width > 100 && height > 100) {
                clampSize(DpSize(width.toFloat().dp, height.toFloat().dp), bounds)
            } else {
                fallback.size
            }
            val x = window.optDouble("x", Double.NaN)
            val y = window.optDouble("y", Double.NaN)
            // v0.9.2: a saved position is *clamped*, never dropped. Dropping it
            // (the v0.9.1 behaviour) meant "the user's window position is
            // forgotten whenever the rectangle is off-screen", and the case that
            // actually broke — a rectangle that is only partly off-screen — was
            // not dropped at all: it was restored as-is and clipped at x = 0.
            val position = if (x.isFinite() && y.isFinite()) {
                val saved = WindowPosition(x.toFloat().dp, y.toFloat().dp)
                val clamped = clampPosition(size, saved, bounds)
                if (clamped.x.value != saved.x.value || clamped.y.value != saved.y.value) {
                    AppLogger.info(
                        TAG,
                        "stored window position (${x.toInt()}, ${y.toInt()}) was partly outside the work area " +
                            "($bounds); clamped to (${clamped.x.value.toInt()}, ${clamped.y.value.toInt()})",
                    )
                }
                clamped
            } else {
                null
            }

            Geometry(size, position, window.optBoolean("maximized", false)).also {
                AppLogger.info(TAG, "restored window ${size} at ${position ?: "default"} maximized=${it.maximized}")
            }
        }.onFailure {
            AppLogger.warning(TAG, "could not read $FILE_NAME: ${it.message}; using defaults")
        }.getOrDefault(fallback)
    }

    /**
     * Writes the geometry. Called from the window's own state (debounced), so it
     * runs while the user drags the window too — one small JSON write per drag
     * *end*, not per frame.
     */
    fun save(size: DpSize, position: WindowPosition?, maximized: Boolean) {
        runCatching {
            val window = JSONObject().put("maximized", maximized)
            // A maximised window's rectangle is Windows' business — Compose reports
            // the maximised bounds as `size`, which must not become the size the app
            // restores to. Keep the last *floating* rectangle instead, so 还原 (and
            // the next un-maximised launch) lands where the user had it.
            val stored = if (maximized) readWindowObject() else null
            if (!maximized) {
                // v0.9.2: clamp before persisting. Whatever put a rectangle
                // outside the work area — a drag, a DPI change, a snap, an
                // un-maximise that reported the maximised bounds — this file is
                // the only thing the next launch trusts, so a bad rectangle must
                // not reach it. Same rule as restore(): keep the size (shrunk to
                // the work area if it is larger than the screen), move the
                // position inside.
                val bounds = maximumBounds()
                val safeSize = clampSize(size, bounds)
                val safePosition = position?.let { clampPosition(safeSize, it, bounds) }
                window.put("w", safeSize.width.value.toDouble())
                window.put("h", safeSize.height.value.toDouble())
                if (safePosition != null) {
                    window.put("x", safePosition.x.value.toDouble())
                    window.put("y", safePosition.y.value.toDouble())
                }
            } else if (stored != null) {
                for (key in listOf("w", "h", "x", "y")) {
                    if (stored.has(key)) window.put(key, stored.optDouble(key))
                }
            }
            val payload = window.toString()
            if (payload == lastWritten) return
            val file = configFile()
            file.parentFile?.mkdirs()
            val root = readRoot() ?: JSONObject()
            root.put(KEY_WINDOW, window)
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
            lastWritten = payload
        }.onFailure {
            AppLogger.warning(TAG, "could not save window geometry: ${it.message}")
        }
    }

    private fun readRoot(): JSONObject? = runCatching {
        val file = configFile()
        if (!file.isFile) null else JSONObject(file.readText(Charsets.UTF_8))
    }.getOrNull()

    private fun readWindowObject(): JSONObject? = runCatching { readRoot()?.optJSONObject(KEY_WINDOW) }.getOrNull()

    /** `WindowPlacement` for a restored [maximized] flag. */
    fun placement(maximized: Boolean): WindowPlacement =
        if (maximized) WindowPlacement.Maximized else WindowPlacement.Floating
}
