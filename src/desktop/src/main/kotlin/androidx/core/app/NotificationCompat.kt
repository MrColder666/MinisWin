package androidx.core.app

import android.app.Notification
import android.content.Context

/**
 * `androidx.core.app.NotificationCompat` on the desktop.
 *
 * There is no notification centre on Windows, so nothing is ever posted. The
 * whole builder surface exists because notification code paths sit on the
 * *completion* path of long-running work (agent turn finished, backup done,
 * "the agent has a question") and must keep compiling and running to the end:
 * building a notification is what tells those paths the work is over.
 *
 * [Builder.build] returns a bare `android.app.Notification`. Every callback a
 * caller attached — content intent, actions, remote input — is retained on the
 * [NotificationCompat.Action] / builder objects so a future tray implementation
 * can read them back.
 */
class NotificationCompat private constructor() {

    /**
     * Android's `Notification.Style`. Nothing is rendered, so styles carry
     * nothing but the text the caller set; they are kept for parity and so a
     * future tray renderer can read them.
     */
    open class Style {
        var builder: Builder? = null
    }

    class BigTextStyle : Style() {
        var bigText: CharSequence? = null
        fun bigText(text: CharSequence?): BigTextStyle = apply { bigText = text }
    }

    class BigPictureStyle : Style() {
        var bigPicture: Any? = null
        fun bigPicture(picture: Any?): BigPictureStyle = apply { bigPicture = picture }
    }

    class InboxStyle : Style() {
        val lines = mutableListOf<CharSequence>()
        fun addLine(line: CharSequence?): InboxStyle = apply { line?.let { lines += it } }
    }

    /** `NotificationCompat.Action` — an action button. */
    class Action(
        val icon: Int,
        val title: CharSequence?,
        val actionIntent: Any?,
    ) {
        var inputs: List<RemoteInput> = emptyList()
        var allowsGeneratedReplies: Boolean = false
        var needsAuthentication: Boolean = false

        class Builder(
            private val icon: Int,
            private val title: CharSequence?,
            private val intent: Any?,
        ) {
            private val remoteInputs = mutableListOf<RemoteInput>()
            private var allowGenReplies = false
            private var authRequired = false

            fun addRemoteInput(remoteInput: RemoteInput?): Builder = apply {
                remoteInput?.let { remoteInputs += it }
            }

            fun setAllowGeneratedReplies(allow: Boolean): Builder =
                apply { allowGenReplies = allow }

            fun setAuthenticationRequired(required: Boolean): Builder =
                apply { authRequired = required }

            fun build(): Action = Action(icon, title, intent).also {
                it.inputs = remoteInputs.toList()
                it.allowsGeneratedReplies = allowGenReplies
                it.needsAuthentication = authRequired
            }
        }
    }

    class Builder(val channelId: String?) {

        private var context: Context? = null

        var titleText: CharSequence? = null
        var bodyText: CharSequence? = null
        var subTitleText: CharSequence? = null
        var iconRes: Int = 0
        var styleSpec: Style? = null
        var openIntent: Any? = null
        var dismissIntent: Any? = null
        var fullScreenIntentSpec: Any? = null
        var cancelsOnTap: Boolean = false
        var isOngoing: Boolean = false
        var alertsOnce: Boolean = false
        var isSilent: Boolean = false
        var priorityLevel: Int = PRIORITY_DEFAULT
        var categoryName: String? = null
        var visibilityLevel: Int = VISIBILITY_PRIVATE
        var timestampMs: Long = 0L
        var showsWhen: Boolean = false
        var chronometer: Boolean = false
        var chronometerDown: Boolean = false
        var timeoutMillis: Long = 0L
        var groupKey: String? = null
        var isGroupSummary: Boolean = false
        var defaultFlags: Int = 0
        var fgsBehavior: Int = FOREGROUND_SERVICE_DEFAULT
        var maxProgress: Int = 0
        var currentProgress: Int = 0
        var isIndeterminate: Boolean = false
        var tintColor: Int = 0
        var isColorized: Boolean = false
        var badgeNumber: Int = 0
        var publicCopy: Notification? = null
        val actions = mutableListOf<Action>()

        constructor(context: Context, channelId: String) : this(channelId) {
            this.context = context
        }

        /** Pre-channels constructor (API < 26); upstream uses the two-arg form. */
        constructor(context: Context) : this(null as String?) {
            this.context = context
        }

        fun setSmallIcon(icon: Int): Builder = apply { iconRes = icon }
        fun setSmallIcon(icon: Int, level: Int): Builder = apply { iconRes = icon }
        fun setContentTitle(title: CharSequence?): Builder = apply { titleText = title }
        fun setContentText(text: CharSequence?): Builder = apply { bodyText = text }
        fun setSubText(text: CharSequence?): Builder = apply { subTitleText = text }
        fun setStyle(style: Style?): Builder = apply { styleSpec = style }
        fun setContentIntent(intent: Any?): Builder = apply { openIntent = intent }
        fun setDeleteIntent(intent: Any?): Builder = apply { dismissIntent = intent }
        fun setFullScreenIntent(intent: Any?, highPriority: Boolean): Builder =
            apply { fullScreenIntentSpec = intent }
        fun setAutoCancel(autoCancel: Boolean): Builder = apply { cancelsOnTap = autoCancel }
        fun setOngoing(ongoing: Boolean): Builder = apply { isOngoing = ongoing }
        fun setOnlyAlertOnce(onlyAlertOnce: Boolean): Builder =
            apply { alertsOnce = onlyAlertOnce }
        fun setSilent(silent: Boolean): Builder = apply { isSilent = silent }
        fun setPriority(priority: Int): Builder = apply { priorityLevel = priority }
        fun setCategory(category: String?): Builder = apply { categoryName = category }
        fun setVisibility(visibility: Int): Builder = apply { visibilityLevel = visibility }
        fun setWhen(whenMs: Long): Builder = apply { timestampMs = whenMs }
        fun setShowWhen(show: Boolean): Builder = apply { showsWhen = show }
        fun setUsesChronometer(usesChronometer: Boolean): Builder =
            apply { chronometer = usesChronometer }
        fun setChronometerCountDown(countDown: Boolean): Builder =
            apply { chronometerDown = countDown }
        fun setTimeoutAfter(durationMs: Long): Builder = apply { timeoutMillis = durationMs }
        fun setGroup(group: String?): Builder = apply { groupKey = group }
        fun setGroupSummary(groupSummary: Boolean): Builder = apply { isGroupSummary = groupSummary }
        fun setDefaults(defaults: Int): Builder = apply { defaultFlags = defaults }
        fun setForegroundServiceBehavior(behavior: Int): Builder =
            apply { fgsBehavior = behavior }
        fun setProgress(max: Int, progress: Int, indeterminate: Boolean): Builder = apply {
            maxProgress = max
            currentProgress = progress
            isIndeterminate = indeterminate
        }
        fun setColor(argb: Int): Builder = apply { tintColor = argb }
        fun setColorized(colorized: Boolean): Builder = apply { isColorized = colorized }
        fun setNumber(number: Int): Builder = apply { badgeNumber = number }
        fun setPublicVersion(version: Notification?): Builder = apply { publicCopy = version }
        fun setLargeIcon(icon: Any?): Builder = this
        fun setTicker(tickerText: CharSequence?): Builder = this
        fun setLocalOnly(localOnly: Boolean): Builder = this
        fun setSound(sound: Any?): Builder = this
        fun setVibrate(pattern: LongArray?): Builder = this
        fun setLights(argb: Int, onMs: Int, offMs: Int): Builder = this
        fun setShortcutId(shortcutId: String?): Builder = this
        fun setSortKey(sortKey: String?): Builder = this
        fun setBadgeIconType(icon: Int): Builder = this
        fun setExtras(extras: android.os.Bundle?): Builder = this
        fun addExtras(extras: android.os.Bundle?): Builder = this
        fun setCustomContentView(contentView: Any?): Builder = this
        fun setCustomBigContentView(contentView: Any?): Builder = this
        fun setAllowSystemGeneratedContextualActions(allow: Boolean): Builder = this

        fun addAction(icon: Int, title: CharSequence?, intent: Any?): Builder = apply {
            actions += Action(icon, title, intent)
        }

        fun addAction(action: Action?): Builder = apply { action?.let { actions += it } }

        /** Bare notification: there is no tray state to carry. */
        fun build(): Notification = newNotification()

        companion object {
            /**
             * Instantiated reflectively so this shim does not pin the desktop
             * `android.app.Notification` shim to a particular constructor.
             */
            private fun newNotification(): Notification =
                (Notification::class.java.getDeclaredConstructor().newInstance() as? Notification)
                    ?: throw IllegalStateException(
                        "android.app.Notification needs a no-arg constructor on the desktop",
                    )
        }
    }

    companion object {
        const val PRIORITY_MIN = -2
        const val PRIORITY_LOW = -1
        const val PRIORITY_DEFAULT = 0
        const val PRIORITY_HIGH = 1
        const val PRIORITY_MAX = 2

        const val VISIBILITY_SECRET = -1
        const val VISIBILITY_PRIVATE = 0
        const val VISIBILITY_PUBLIC = 1

        const val DEFAULT_ALL = -1
        const val DEFAULT_SOUND = 1
        const val DEFAULT_VIBRATE = 2
        const val DEFAULT_LIGHTS = 4

        const val FOREGROUND_SERVICE_DEFAULT = 0
        const val FOREGROUND_SERVICE_IMMEDIATE = 1
        const val FOREGROUND_SERVICE_DEFERRED = 2

        const val BADGE_ICON_NONE = 0
        const val BADGE_ICON_SMALL = 1
        const val BADGE_ICON_LARGE = 2

        const val GROUP_ALERT_ALL = 0
        const val GROUP_ALERT_SUMMARY = 1
        const val GROUP_ALERT_CHILDREN = 2

        const val CATEGORY_CALL = "call"
        const val CATEGORY_NAVIGATION = "navigation"
        const val CATEGORY_MESSAGE = "msg"
        const val CATEGORY_EMAIL = "email"
        const val CATEGORY_EVENT = "event"
        const val CATEGORY_PROMO = "promo"
        const val CATEGORY_ALARM = "alarm"
        const val CATEGORY_PROGRESS = "progress"
        const val CATEGORY_SOCIAL = "social"
        const val CATEGORY_ERROR = "err"
        const val CATEGORY_TRANSPORT = "transport"
        const val CATEGORY_SYSTEM = "sys"
        const val CATEGORY_SERVICE = "service"
        const val CATEGORY_RECOMMENDATION = "recommendation"
        const val CATEGORY_STATUS = "status"
        const val CATEGORY_REMINDER = "reminder"
        const val CATEGORY_WORKOUT = "workout"
        const val CATEGORY_STOPWATCH = "stopwatch"
        const val CATEGORY_MISSED_CALL = "missed_call"
    }
}
