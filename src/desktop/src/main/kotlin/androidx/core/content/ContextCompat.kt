package androidx.core.content

import android.content.Context
import android.content.Intent

/**
 * `androidx.core.content.ContextCompat` on the desktop.
 *
 * Runtime permissions do not exist here, so [checkSelfPermission] reports
 * GRANTED (0) for everything — the same answer the desktop
 * `android.content.Context` shim gives. Starting a foreground service and
 * registering a receiver have no desktop meaning and are silent no-ops.
 *
 * Types the desktop framework layer does not (yet) model — `Drawable`,
 * `BroadcastReceiver`, `IntentFilter` — are erased to `Any` so this shim never
 * pins the framework-shim owner to a particular shape; every upstream call site
 * either null-checks or ignores the value.
 */
object ContextCompat {

    /** `ContextCompat.RECEIVER_EXPORTED` / `RECEIVER_NOT_EXPORTED` flags. */
    const val RECEIVER_EXPORTED = 0x2
    const val RECEIVER_NOT_EXPORTED = 0x4

    /** `android.content.pm.PackageManager.PERMISSION_GRANTED`. */
    private const val PERMISSION_GRANTED = 0

    /**
     * Same answer as `Context.checkSelfPermission` — including when there is no
     * Context to ask, which is why the fallback consults the platform policy
     * instead of returning GRANTED (audit C P2-18).
     */
    @JvmStatic
    fun checkSelfPermission(context: Context?, permission: String): Int =
        context?.checkSelfPermission(permission)
            ?: com.openminis.desktop.platform.PlatformCapabilities.permissionState(permission)

    @JvmStatic
    fun getColor(context: Context, id: Int): Int =
        runCatching { context.getColor(id) }.getOrDefault(0xFF000000.toInt())

    /** Same table as `Resources.getDrawable` (audit C P2-20): a real drawable or a visible placeholder. */
    @JvmStatic
    fun getDrawable(context: Context, id: Int): Any? =
        com.openminis.desktop.platform.DesktopResourceValues.drawable(id)

    @JvmStatic
    fun startForegroundService(context: Context, intent: Intent) {
        // No services on the desktop.
    }

    @JvmStatic
    fun startActivity(context: Context, intent: Intent) {
        runCatching { context.startActivity(intent) }
    }

    /** Mirrors the generic overload Android added in API 23; always null here. */
    @JvmStatic
    fun <T> getSystemService(context: Context, serviceClass: Class<T>): T? = null

    @JvmStatic
    fun registerReceiver(
        context: Context?,
        receiver: Any?,
        filter: Any,
        flags: Int,
    ): Intent? = null

    @JvmStatic
    fun registerReceiver(context: Context?, receiver: Any?, filter: Any): Intent? = null
}
