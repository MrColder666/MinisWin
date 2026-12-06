package androidx.core.app

import android.app.DesktopNotificationCenter
import android.app.Notification
import android.content.Context
import android.util.Log

/**
 * `androidx.core.app.NotificationManagerCompat` on the desktop.
 *
 * Until v0.8.7 this dropped everything besides a debug line: `areNotificationsEnabled()`
 * answered `true` and `notify()` only logged, so every upstream notifier that goes
 * through *this* class (the `ConfigConfirmNotifier`, parts of the user-ask
 * notifier, the "task finished" posts) believed it had notified the user when
 * nothing had appeared anywhere — the audit's "lies in both directions" case
 * (audit C P2-17).
 *
 * Now the two methods do what their names say:
 *
 *  - **post** → [DesktopNotificationCenter.post], the same in-process hub
 *    `android.app.NotificationManager` publishes to. `Notifier` subscribes to it
 *    (`DesktopNotificationCenter.addItemListener`) and turns each item into a
 *    WinRT toast → tray balloon → in-app banner, with the click argument that
 *    reopens the right conversation;
 *  - **cancel** → [DesktopNotificationCenter.dismiss], so a notifier that
 *    withdraws its own post (a question answered, a job that stopped waiting)
 *    clears it here too instead of leaving a stale item in the centre;
 *  - **areNotificationsEnabled** stays `true` because notifications really are
 *    delivered on this platform (the chain above). It is no longer a claim about
 *    a system tray that does not exist.
 *
 * Channels are still Android-only: upstream creates them so its own ids line up
 * (`minis_user_ask`, `minis_config_confirm`, `minis_task_completed`), and
 * `Notifier.classify` reads the id off the [Notification] itself.
 */
class NotificationManagerCompat private constructor(private val context: Context) {

    /** Every post lands in the desktop notification centre. */
    fun notify(id: Int, notification: Notification?) = notify(null, id, notification)

    fun notify(tag: String?, id: Int, notification: Notification?) {
        if (notification == null) {
            // Upstream can pass a null when it built no content; nothing to show,
            // but say so rather than pretend a notification was posted.
            Log.w(TAG, "notify(tag=$tag, id=$id) called with a null notification; nothing posted")
            return
        }
        runCatching { DesktopNotificationCenter.post(tag, id, notification) }
            .onFailure { Log.w(TAG, "notify(tag=$tag, id=$id) could not be delivered: ${it.message}") }
    }

    fun cancel(id: Int) = DesktopNotificationCenter.dismiss(null, id)

    fun cancel(tag: String?, id: Int) = DesktopNotificationCenter.dismiss(tag, id)

    fun cancelAll() = DesktopNotificationCenter.clear()

    /**
     * True: this platform posts notifications (see the class comment). The
     * decision "should I show something right now?" belongs to
     * `DesktopSettings`/`ForegroundState`, which `Notifier` applies.
     */
    fun areNotificationsEnabled(): Boolean = true

    /** Android channel objects have no desktop meaning; the id travels with the post. */
    fun getNotificationChannel(channelId: String?): Any? = null

    fun createNotificationChannel(channel: Any?) {
        // Channels are an Android concept; the delivery chain does not need one.
    }

    fun getImportance(): Int = IMPORTANCE_DEFAULT

    companion object {
        private const val TAG = "NotificationManagerCompat"

        const val IMPORTANCE_UNSPECIFIED = -1000
        const val IMPORTANCE_NONE = 0
        const val IMPORTANCE_MIN = 1
        const val IMPORTANCE_LOW = 2
        const val IMPORTANCE_DEFAULT = 3
        const val IMPORTANCE_HIGH = 4
        const val IMPORTANCE_MAX = 5

        @JvmStatic
        fun from(context: Context): NotificationManagerCompat = NotificationManagerCompat(context)

        /** Diagnostics for 桌面设置: what the desktop notification centre holds. */
        @JvmStatic
        fun describe(): String = "通知中心条目=" + DesktopNotificationCenter.current.size
    }
}
