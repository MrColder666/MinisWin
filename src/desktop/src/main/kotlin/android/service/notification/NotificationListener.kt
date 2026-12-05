package android.service.notification

import android.app.Notification

/**
 * `android.service.notification.*`: upstream polls the notification shade through a
 * listener service it registers. Windows has no such shade for other apps, so the
 * listener reports no active notifications and no connection.
 */
/** The service class upstream extends; nothing binds it on Windows. */
abstract class NotificationListenerService {

    abstract class ListenerService : NotificationListenerService()

    open fun onListenerConnected() {}
    open fun onListenerDisconnected() {}
    open fun onNotificationPosted(sbn: StatusBarNotification?) {}
    open fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) {}
    open fun onNotificationRemoved(sbn: StatusBarNotification?) {}
    open fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {}
    open fun requestRebind() {}
    open fun cancelAllNotifications() {}
    open fun cancelNotification(key: String?) {}

    companion object {
        const val REASON_CLICK = 1
        const val REASON_CANCEL = 2
        const val REASON_CANCEL_ALL = 3
        const val REASON_LISTENER_CANCEL = 4
        const val REASON_LISTENER_CANCEL_ALL = 5
    }

    class RankingMap {
        fun getOrderedKeys(): Array<String> = emptyArray()
        fun getRanking(key: String?, outRanking: Any?): Boolean = false
    }
}

/** `StatusBarNotification`: one posted notification. */
class StatusBarNotification(
    val packageName: String = "com.openminis.app",
    val id: Int = 0,
    val tag: String? = null,
    val notification: Notification? = null,
    val postTime: Long = 0L,
) {
    fun getPackageName(): String = packageName
    fun getId(): Int = id
    fun getTag(): String? = tag
    fun getNotification(): Notification? = notification
    fun getPostTime(): Long = postTime
    fun getKey(): String = "$packageName|$id|$tag|"
    fun isOngoing(): Boolean = false
    fun isClearable(): Boolean = true
}
