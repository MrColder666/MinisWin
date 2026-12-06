package com.openminis.desktop.system

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.awt.Frame
import java.awt.Window

/**
 * "Is the user looking at Minis right now?" — decision #7 of
 * `docs/DESKTOP-SHELL.md`: a notification is only worth showing when the answer
 * is **no**.
 *
 * ### Why it is computed, not remembered
 * A cached boolean set from one window listener goes stale in the cases that
 * actually matter: a Compose `Dialog` takes focus from the main window (so a
 * naive `window.isFocused` says "away" while the user is staring at a modal),
 * the window is minimised, and the window is hidden to the tray. So the live
 * question is asked of AWT instead — *is any window of this JVM showing and
 * focused?* — which is true for the main window, for the desktop-settings
 * window, and for any dialog, and false for tray-hidden/minimised.
 *
 * [changes] publishes transitions (`true` = became the foreground) so [Notifier]
 * can flush the questions that arrived while the user was still reading them.
 * That is how an ask that appears in the foreground still gets a toast the
 * moment the user alt-tabs away.
 */
object ForegroundState {

    /** Test/diagnostic override; null = ask AWT. */
    @Volatile
    var forcedForeground: Boolean? = null

    private val _changes = MutableSharedFlow<Boolean>(extraBufferCapacity = 8, replay = 1)

    /** `true` when the app just became active, `false` when it stopped being active. */
    val changes: SharedFlow<Boolean> = _changes.asSharedFlow()

    private var last: Boolean? = null

    fun isForeground(): Boolean {
        forcedForeground?.let { return it }
        val windows = runCatching { Window.getWindows() }.getOrNull() ?: return false
        return windows.any { window ->
            runCatching {
                window.isShowing && !window.isIconified() && window.isFocused
            }.getOrDefault(false)
        }
    }

    fun isAway(): Boolean = !isForeground()

    /**
     * Called from the window's own listeners and from the notifier's periodic
     * re-check; emits only on a real transition. Cheap enough to call per event.
     */
    fun refresh() {
        val now = isForeground()
        synchronized(this) {
            if (last == now) return
            last = now
        }
        _changes.tryEmit(now)
    }

    private fun Window.isIconified(): Boolean =
        this is Frame && (extendedState and Frame.ICONIFIED) != 0

    /** One line for 桌面设置's diagnostics block. */
    fun describe(): String {
        val windows = runCatching { Window.getWindows().toList() }.getOrNull().orEmpty()
        val detail = windows.joinToString(", ") { w ->
            "${w.javaClass.simpleName}[showing=${w.isShowing}, focused=${w.isFocused}" +
                (if (w is Frame) ", state=${w.extendedState}" else "") + "]"
        }
        return (if (isForeground()) "前台" else "不在前台") + " · " + detail.ifBlank { "没有窗口" }
    }
}
