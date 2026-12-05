package android.hardware.display

import android.content.Context
import android.view.Display

/**
 * `android.hardware.display.*`: the AWT screen is the single display, and creating a
 * virtual display (used on Android for screen capture) is not supported — the desktop
 * capture path does not go through it.
 */
open class DisplayManager {

    interface DisplayListener {
        fun onDisplayAdded(displayId: Int) {}
        fun onDisplayRemoved(displayId: Int) {}
        fun onDisplayChanged(displayId: Int) {}
    }

    open fun getDisplay(displayId: Int): Display? =
        if (displayId == Display.DEFAULT_DISPLAY) Display() else null

    open fun getDisplays(): Array<Display> = arrayOf(Display())

    open fun registerDisplayListener(listener: DisplayListener?, handler: android.os.Handler?) {}
    open fun unregisterDisplayListener(listener: DisplayListener?) {}
    open fun createVirtualDisplay(name: String?, width: Int, height: Int, densityDpi: Int, surface: Any?, flags: Int): VirtualDisplay? = null

    companion object {
        const val DISPLAY_CATEGORY_PRESENTATION = "android.hardware.display.category.PRESENTATION"
        const val VIRTUAL_DISPLAY_FLAG_PUBLIC = 1
        const val VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR = 16
    }
}

/** `VirtualDisplay` — never created on Windows. */
open class VirtualDisplay {
    open fun getDisplay(): Display = Display()
    open fun getSurface(): Any? = null
    open fun setSurface(surface: Any?) {}
    open fun resize(width: Int, height: Int, densityDpi: Int) {}
    open fun release() {}
}
