package androidx.core.app

import android.app.Notification
import android.content.Context
import android.util.Log

/**
 * `androidx.core.app.NotificationManagerCompat` on the desktop.
 *
 * No system tray exists, so `notify` / `cancel` are no-ops and
 * [areNotificationsEnabled] answers `true` — that way the code paths that post
 * a "task finished" or "the agent needs an answer" notification run to
 * completion instead of taking their `disabled` branch. The in-app equivalents
 * (the ask card, the session list badge) are what the user actually sees.
 */
class NotificationManagerCompat private constructor(private val context: Context) {

    fun notify(id: Int, notification: Notification?) {
        log("notify", notification)
    }

    fun notify(tag: String?, id: Int, notification: Notification?) {
        log("notify($tag)", notification)
    }

    fun cancel(id: Int) {
        // Nothing was ever posted.
    }

    fun cancel(tag: String?, id: Int) {
        // Nothing was ever posted.
    }

    fun cancelAll() {
        // Nothing was ever posted.
    }

    fun areNotificationsEnabled(): Boolean = true

    fun getNotificationChannel(channelId: String?): Any? = null

    fun createNotificationChannel(channel: Any?) {
        // Channels are an Android concept; there is nothing to create.
    }

    fun getImportance(): Int = IMPORTANCE_DEFAULT

    private fun log(op: String, notification: Notification?) {
        if (notification != null) Log.d(TAG, "notifications are not surfaced on the desktop ($op)")
    }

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
    }
}
