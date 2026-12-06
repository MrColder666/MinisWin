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
 * added without migrating anything. A saved rectangle that no longer touches a
 * monitor (the second screen was unplugged, the resolution changed) is ignored
 * as a *position* — the size is kept, the placement falls back to the OS.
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
            val position = if (x.isFinite() && y.isFinite()) {
                WindowPosition(x.toFloat().dp, y.toFloat().dp).takeIf { isOnScreen(it) }
                    ?: run {
                        AppLogger.info(TAG, "stored window position (${x.toInt()}, ${y.toInt()}) is off-screen; ignoring it")
                        null
                    }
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
                window.put("w", size.width.value.toDouble())
                window.put("h", size.height.value.toDouble())
                if (position != null) {
                    window.put("x", position.x.value.toDouble())
                    window.put("y", position.y.value.toDouble())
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
