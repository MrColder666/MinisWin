package com.openminis.desktop.system

import com.openminis.app.logging.AppLogger
import com.openminis.desktop.dock.DockController
import java.awt.Color
import java.awt.Graphics2D
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon.MessageType
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities

/**
 * The resident tray icon (decision #3) and its menu (decision #9).
 *
 * Menu, exactly as decided — 主窗口 / 新会话 / 终端 / 退出 — plus the one entry the
 * desktop needs and upstream cannot host (its settings screens are compiled
 * verbatim from the Android tree): **桌面设置**, which opens this package's own
 * settings window ([DesktopSettingsWindow]).
 *
 * Interaction:
 *  - **left click** → raise/focus the main window (single click; a
 *    `MouseListener` is used rather than the platform-flaky action event, and a
 *    double click is handled too so the icon feels right either way);
 *  - **right click** → the popup menu above (`TrayIcon.popupMenu`, which AWT
 *    shows natively);
 *  - 新会话 goes through the same route the app's own "new chat" uses
 *    (`Routes.chat("__new__<uuid>")`) so the window and the navigation graph stay
 *    the single source of truth;
 *  - 终端 opens the dock's terminal tab through `DockController` — the tray owns
 *    no state of its own, it drives the same surfaces the UI drives.
 *
 * Everything here is best-effort: a Windows session without a notification area
 * (`SystemTray.isSupported()` false, or a locked-down shell) must not stop the
 * app, so [ensureInstalled] reports failure and the window's close behaviour
 * falls back to "exit" (see [WindowController.onCloseRequested]).
 */
object TrayIcon {

    private const val TAG = "TrayIcon"

    @Volatile
    private var trayIcon: java.awt.TrayIcon? = null

    @Volatile
    private var lastError: String? = null

    /** Remembered so a lost icon can be re-added without the caller's closure. */
    @Volatile
    private var exitAction: (() -> Unit)? = null

    /**
     * True only when AWT still *holds* the icon.
     *
     * v0.8.6 (audit A P1-9): this used to be `trayIcon != null`, which stayed true
     * after Explorer restarted and dropped every notification-area icon. The field
     * says "we added it once"; Windows can take it away without telling us.
     */
    val isInstalled: Boolean get() = trayIcon?.let { isPresent(it) } ?: false

    /** Is [icon] one of the icons the notification area currently reports? */
    private fun isPresent(icon: java.awt.TrayIcon): Boolean =
        runCatching { SystemTray.getSystemTray().trayIcons.any { it === icon } }.getOrDefault(false)

    val isSupported: Boolean get() = runCatching { SystemTray.isSupported() }.getOrDefault(false)

    fun statusText(): String = when {
        isInstalled -> "已驻留托盘（点击图标打开主窗口）"
        trayIcon != null -> "图标已丢失（Explorer 可能重启过），下次最小化时会重新添加"
        !isSupported -> "本机没有系统托盘（${lastError ?: "SystemTray.isSupported() = false"}）"
        else -> "未安装：${lastError ?: "尚未初始化"}"
    }

    /**
     * Create the tray icon once. Must be called after the AWT toolkit exists
     * (i.e. once the Compose window is up) — [WindowController.attach] does that.
     */
    fun ensureInstalled(exit: () -> Unit) {
        exitAction = exit
        if (trayIcon != null) return
        if (!isSupported) {
            lastError = "SystemTray unsupported"
            AppLogger.warning(TAG, "system tray unsupported; close will exit instead of hiding")
            return
        }
        onEdt { addIcon() }
    }

    /**
     * Verify the icon is *really* in the notification area and repair it if not.
     * **Blocking** (it may have to wait for the EDT) and safe from any thread.
     *
     * This is what [WindowController.hideToTray] calls before hiding: an Explorer
     * restart empties `SystemTray`, and hiding without a way back would leave a
     * running process the user cannot reach (audit A P1-9).
     *
     * @return true when an icon is present afterwards. false means "do not hide".
     */
    fun ensurePresent(): Boolean {
        val current = trayIcon
        if (current != null && isPresent(current)) return true
        if (current != null) {
            AppLogger.warning(
                TAG,
                "托盘图标已不在通知区域（Explorer 重启？）——重新添加",
            )
            // Drop the stale instance: AWT refuses to add the same object twice.
            trayIcon = null
            runCatching { SystemTray.getSystemTray().remove(current) }
        }
        if (!isSupported) {
            lastError = "SystemTray unsupported"
            AppLogger.warning(TAG, "cannot hide to tray: no system tray on this session")
            return false
        }
        return installAndVerify()
    }

    /** Runs [addIcon] and waits for it when called off the EDT; reports real presence. */
    private fun installAndVerify(): Boolean {
        val body = Runnable { addIcon() }
        val ok = runCatching {
            if (SwingUtilities.isEventDispatchThread()) {
                body.run()
            } else {
                // Bounded: a wedged EDT must not hang the close handler forever.
                SwingUtilities.invokeAndWait(body)
            }
            true
        }.onFailure {
            lastError = it.message ?: it::class.java.simpleName
            AppLogger.warning(TAG, "tray re-install failed: ${it.message}")
        }.getOrDefault(false)
        if (!ok) return false
        val icon = trayIcon ?: return false
        return isPresent(icon)
    }

    /** The one place an icon is created and added. EDT only. */
    private fun addIcon() {
        if (trayIcon != null && isPresent(trayIcon!!)) return
        val exit = exitAction ?: { WindowController.exit() }
        runCatching {
            val size = runCatching { SystemTray.getSystemTray().trayIconSize }.getOrNull() ?: java.awt.Dimension(16, 16)
            val image = iconImage(maxOf(size.width, size.height))
            val icon = java.awt.TrayIcon(image, "Minis", buildMenu(exit))
            icon.isImageAutoSize = true
            icon.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(event: MouseEvent) {
                    if (SwingUtilities.isLeftMouseButton(event)) {
                        WindowController.show()
                    }
                }
            })
            // Double click also raises on Windows (and is the only event
            // some tray shells deliver).
            icon.addActionListener { WindowController.show() }
            SystemTray.getSystemTray().add(icon)
            trayIcon = icon
            lastError = null
            AppLogger.info(TAG, "tray icon installed (${size.width}x${size.height})")
        }.onFailure {
            trayIcon = null
            lastError = it.message ?: it::class.java.simpleName
            AppLogger.warning(TAG, "tray icon not installed: ${it.message}")
        }
    }

    fun uninstall() {
        val icon = trayIcon ?: return
        trayIcon = null
        runCatching { SystemTray.getSystemTray().remove(icon) }
    }

    /**
     * AWT balloon: fallback #2 of the notification chain. Returns false when
     * there is no tray icon to attach it to, so [Notifier] can fall through to
     * the in-app banner.
     */
    fun showBalloon(title: String, body: String, kind: Notifier.Kind): Boolean {
        // A *present* icon only: AWT accepts displayMessage() on an icon Explorer
        // has dropped and shows nothing, which would look like a delivered notice.
        val icon = trayIcon?.takeIf { isPresent(it) } ?: return false
        return runCatching {
            val messageType = when (kind) {
                Notifier.Kind.FAILURE -> MessageType.ERROR
                Notifier.Kind.USER_ASK -> MessageType.WARNING
                else -> MessageType.INFO
            }
            icon.displayMessage(title.take(64), body.take(255), messageType)
            true
        }.onFailure {
            AppLogger.info(TAG, "balloon failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun buildMenu(exit: () -> Unit): PopupMenu {
        val menu = PopupMenu()
        menu.add(menuItem("主窗口") { WindowController.show() })
        menu.add(menuItem("新会话") {
            WindowController.show()
            WindowController.newSession()
        })
        menu.add(menuItem("终端") {
            WindowController.show()
            // The dock owns the shell session and the tab; the tray only asks.
            runCatching { DockController.openTerminal() }.onFailure {
                AppLogger.warning(TAG, "terminal from tray failed: ${it.message}")
            }
        })
        menu.addSeparator()
        menu.add(menuItem("桌面设置") { DesktopSettingsWindow.open() })
        menu.addSeparator()
        menu.add(menuItem("退出") { exit() })
        return menu
    }

    private fun menuItem(label: String, action: () -> Unit): MenuItem =
        MenuItem(label).apply {
            addActionListener { runCatching { action() }.onFailure { AppLogger.warning(TAG, "$label: ${it.message}") } }
        }

    // -- Icons -----------------------------------------------------------------

    /** Nearest bundled size, then scaled; a drawn icon when the resource is missing. */
    private fun iconImage(targetPx: Int): BufferedImage {
        val sizes = listOf(16, 32, 64)
        val best = sizes.minByOrNull { kotlin.math.abs(it - targetPx) } ?: 32
        val base = bundledIcon(best) ?: drawnIcon(best)
        if (base.width == targetPx) return base
        return runCatching {
            val scaled = BufferedImage(targetPx, targetPx, BufferedImage.TYPE_INT_ARGB)
            val g = scaled.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(base, 0, 0, targetPx, targetPx, null)
            g.dispose()
            scaled
        }.getOrDefault(base)
    }

    /**
     * The same mark `make-tray-icon.py` draws, in ~30 lines of Java: a dark
     * rounded plate with a light speech bubble and an accent dot. Only used when
     * the bundled PNGs under `resources/system` are missing, so the tray icon can
     * never be blank.
     */
    private fun drawnIcon(size: Int): BufferedImage {
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g: Graphics2D = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0x10, 0x14, 0x19)
        g.fillRoundRect(0, 0, size, size, (size * 0.44f).toInt(), (size * 0.44f).toInt())
        g.color = Color(0xF5, 0xF7, 0xFA)
        g.fillRoundRect(
            (size * 0.18f).toInt(), (size * 0.22f).toInt(),
            (size * 0.64f).toInt(), (size * 0.44f).toInt(),
            (size * 0.26f).toInt(), (size * 0.26f).toInt(),
        )
        g.fillPolygon(
            intArrayOf((size * 0.30f).toInt(), (size * 0.26f).toInt(), (size * 0.48f).toInt()),
            intArrayOf((size * 0.62f).toInt(), (size * 0.80f).toInt(), (size * 0.62f).toInt()),
            3,
        )
        g.color = Color(0x2F, 0x6B, 0xFF)
        val r = (size * 0.11f).toInt()
        g.fillOval(size / 2 - r, (size * 0.44f).toInt() - r, r * 2, r * 2)
        g.dispose()
        return image
    }

    /** The committed PNG for [size], or null when the build has no resources. */
    private fun bundledIcon(size: Int): BufferedImage? = runCatching {
        val stream: java.io.InputStream? = javaClass.getResourceAsStream("/system/minis-tray-" + size + ".png")
        if (stream == null) {
            null
        } else {
            stream.use { ImageIO.read(it) }
        }
    }.getOrNull()

    private fun onEdt(block: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeLater(block)
    }

    /** For 桌面设置: the icon file the tray is using (diagnostics). */
    fun iconHint(): String {
        val dir = AppIdentity.supportDir()
        val png = File(dir, "minis-tray-32.png")
        return if (png.isFile) png.absolutePath else "bundled resource /system/minis-tray-32.png"
    }

    /** Kept for tests / diagnostics: AWT refuses `add` twice with the same icon. */
    internal fun resetForTest() {
        uninstall()
        lastError = null
    }
}
