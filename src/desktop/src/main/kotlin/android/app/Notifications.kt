package android.app

import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * `android.app.Notification` / `NotificationChannel` / `NotificationManager` on the
 * desktop.
 *
 * Windows notifications require a packaged MSIX identity and a WinRT callout, which
 * this build does not have, so posting a notification records it in
 * [DesktopNotificationCenter] (the tray the window shows) and drops it otherwise.
 * Channels are stored so `createNotificationChannel` + `getNotificationChannel`
 * round-trips the way the scheduled-task code expects.
 */
class Notification {

    var extras: Bundle = Bundle()
    var channelId: String? = null
    var `when`: Long = System.currentTimeMillis()
    var contentIntent: PendingIntent? = null
    var contentTitle: CharSequence? = null
    var contentText: CharSequence? = null
    var smallIcon: Int = 0
    var autoCancel: Boolean = false
    var ongoing: Boolean = false
    var priority: Int = PRIORITY_DEFAULT
    var category: String? = null
    var number: Int = 0

    var title: CharSequence? get() = contentTitle; set(value) { contentTitle = value }
    var text: CharSequence? get() = contentText; set(value) { contentText = value }

    /** Only [Builder.BigTextStyle] exists upstream; the style carries its text here. */
    open class Style {
        internal var bigText: CharSequence? = null
    }

    class BigTextStyle : Style() {
        fun bigText(text: CharSequence?): BigTextStyle = apply { bigText = text }
        fun setBigContentTitle(title: CharSequence?): BigTextStyle = this
        fun setSummaryText(summary: CharSequence?): BigTextStyle = this
    }

    class InboxStyle : Style() {
        fun addLine(line: CharSequence?): InboxStyle = this
        fun setBigContentTitle(title: CharSequence?): InboxStyle = this
        fun setSummaryText(summary: CharSequence?): InboxStyle = this
    }

    class Action(icon: Int, title: CharSequence?, intent: PendingIntent?)

    class Builder {
        private val notification = Notification()

        constructor(context: Context) {
            notification.channelId = null
            notification.`when` = System.currentTimeMillis()
        }

        constructor(context: Context, channelId: String) {
            notification.channelId = channelId
            notification.`when` = System.currentTimeMillis()
        }

        fun setSmallIcon(icon: Int): Builder = apply { notification.smallIcon = icon }
        fun setSmallIcon(icon: Int, level: Int): Builder = apply { notification.smallIcon = icon }
        fun setContentTitle(title: CharSequence?): Builder = apply { notification.contentTitle = title }
        fun setContentText(text: CharSequence?): Builder = apply { notification.contentText = text }
        fun setSubText(text: CharSequence?): Builder = this
        fun setContentIntent(intent: PendingIntent?): Builder = apply { notification.contentIntent = intent }
        fun setDeleteIntent(intent: PendingIntent?): Builder = this
        fun setAutoCancel(cancel: Boolean): Builder = apply { notification.autoCancel = cancel }
        fun setOngoing(ongoing: Boolean): Builder = apply { notification.ongoing = ongoing }
        fun setOnlyAlertOnce(alertOnce: Boolean): Builder = this
        fun setPriority(priority: Int): Builder = apply { notification.priority = priority }
        fun setCategory(category: String?): Builder = apply { notification.category = category }
        fun setNumber(number: Int): Builder = apply { notification.number = number }
        fun setWhen(atMillis: Long): Builder = apply { notification.`when` = atMillis }
        fun setShowWhen(show: Boolean): Builder = this
        fun setColor(argb: Int): Builder = this
        fun setDefaults(defaults: Int): Builder = this
        fun setSilent(silent: Boolean): Builder = this
        fun setSound(sound: android.net.Uri?): Builder = this
        fun setVibrate(pattern: LongArray?): Builder = this
        fun setLights(argb: Int, onMs: Int, offMs: Int): Builder = this
        fun setVisibility(visibility: Int): Builder = this
        fun setProgress(max: Int, progress: Int, indeterminate: Boolean): Builder = this
        fun setTicker(ticker: CharSequence?): Builder = this
        fun setStyle(style: Style?): Builder = this
        fun addAction(icon: Int, title: CharSequence?, intent: PendingIntent?): Builder = this
        fun setGroup(group: String?): Builder = this
        fun setShortcutId(id: String?): Builder = this
        fun setForegroundServiceBehavior(behavior: Int): Builder = this

        fun build(): Notification = notification
    }

    companion object {
        const val PRIORITY_MIN = -2
        const val PRIORITY_LOW = -1
        const val PRIORITY_DEFAULT = 0
        const val PRIORITY_HIGH = 1
        const val PRIORITY_MAX = 2

        const val CATEGORY_MESSAGE = "msg"
        const val CATEGORY_ALARM = "alarm"
        const val CATEGORY_REMINDER = "reminder"
        const val CATEGORY_EVENT = "event"
        const val CATEGORY_PROGRESS = "progress"
        const val CATEGORY_SERVICE = "service"
        const val CATEGORY_STATUS = "status"

        const val VISIBILITY_PUBLIC = 1
        const val VISIBILITY_PRIVATE = 0
        const val VISIBILITY_SECRET = -1

        const val DEFAULT_ALL = -1
        const val DEFAULT_SOUND = 1
        const val DEFAULT_VIBRATE = 2
        const val DEFAULT_LIGHTS = 4

        const val FLAG_AUTO_CANCEL = 0x00000010
        const val FLAG_ONGOING_EVENT = 0x00000002

        const val EXTRA_TITLE = "android.title"
        const val EXTRA_TEXT = "android.text"
        const val EXTRA_BIG_TEXT = "android.bigText"
        const val EXTRA_PROGRESS = "android.progress"
    }
}

/** `android.app.NotificationChannel` — persisted in the manager's map only. */
class NotificationChannel(
    /** Public in the framework (read via getId()); read as `channel.id` here. */
    val id: String,
    private val name: CharSequence,
    private val importance: Int,
) {

    @get:JvmName("jvmDescription")
    @set:JvmName("jvmSetDescription")
    var description: String? = null
    @get:JvmName("jvmGroup")
    @set:JvmName("jvmSetGroup")
    var group: String? = null
    @get:JvmName("jvmEnableVibration")
    @set:JvmName("jvmSetEnableVibration")
    var enableVibration: Boolean = true
    @get:JvmName("jvmEnableLights")
    @set:JvmName("jvmSetEnableLights")
    var enableLights: Boolean = true
    var shouldVibrate: Boolean = true
    @get:JvmName("jvmSound")
    @set:JvmName("jvmSetSound")
    var sound: android.net.Uri? = null
    @get:JvmName("jvmVibrationPattern")
    @set:JvmName("jvmSetVibrationPattern")
    var vibrationPattern: LongArray? = null
    @get:JvmName("jvmShowBadge")
    @set:JvmName("jvmSetShowBadge")
    var showBadge: Boolean = true
    @get:JvmName("jvmBypassDnd")
    @set:JvmName("jvmSetBypassDnd")
    var bypassDnd: Boolean = false


    fun setDescription(description: String?) { this.description = description }
    fun setShowBadge(showBadge: Boolean) { this.showBadge = showBadge }
    fun enableVibration(vibrate: Boolean) { enableVibration = vibrate }
    fun enableLights(lights: Boolean) { enableLights = lights }
    fun setSound(sound: android.net.Uri?, audioAttributes: Any?) { this.sound = sound }
    fun setGroup(group: String?) { this.group = group }

    override fun toString(): String = "NotificationChannel($id, $name, $importance)"
}

/** `android.app.NotificationManager`. */
open class NotificationManager {

    private val channels = LinkedHashMap<String, NotificationChannel>()
    private val posted = LinkedHashMap<String, Notification>()

    open var notificationsEnabled: Boolean = true

    open fun notify(id: Int, notification: Notification) = notify(null, id, notification)

    open fun notify(tag: String?, id: Int, notification: Notification) {
        posted["${tag ?: ""}#$id"] = notification
        DesktopNotificationCenter.post(tag, id, notification)
    }

    open fun cancel(id: Int) = cancel(null, id)

    open fun cancel(tag: String?, id: Int) {
        posted.remove("${tag ?: ""}#$id")
    }

    open fun cancelAll() { posted.clear() }

    open fun createNotificationChannel(channel: NotificationChannel) {
        channels[channel.id] = channel
    }

    open fun createNotificationChannels(channels: List<NotificationChannel>) {
        channels.forEach { createNotificationChannel(it) }
    }

    open fun deleteNotificationChannel(channelId: String) { channels.remove(channelId) }

    open fun getNotificationChannel(channelId: String): NotificationChannel? = channels[channelId]

    open fun getNotificationChannels(): List<NotificationChannel> = channels.values.toList()

    open fun areNotificationsEnabled(): Boolean = notificationsEnabled

    open fun getActiveNotifications(): Array<Notification> = posted.values.toTypedArray()

    companion object {
        const val IMPORTANCE_UNSPECIFIED = -1000
        const val IMPORTANCE_NONE = 0
        const val IMPORTANCE_MIN = 1
        const val IMPORTANCE_LOW = 2
        const val IMPORTANCE_DEFAULT = 3
        const val IMPORTANCE_HIGH = 4
        const val IMPORTANCE_MAX = 5

        const val ACTION_NOTIFICATION_SETTINGS = "android.settings.APP_NOTIFICATION_SETTINGS"
        const val ACTION_APP_NOTIFICATION_SETTINGS = "android.settings.APP_NOTIFICATION_SETTINGS"
        const val ACTION_CHANNEL_NOTIFICATION_SETTINGS =
            "android.settings.CHANNEL_NOTIFICATION_SETTINGS"
    }
}

/**
 * The in-window tray. Notifications posted through [NotificationManager] land here;
 * the desktop shell renders them and can dismiss them back through [dismiss].
 */
object DesktopNotificationCenter {

    /**
     * [channelId], [category] and [sessionId] are what the desktop notifier needs
     * to route a post to the right Windows toast: upstream's three channels have
     * fixed ids (`minis_user_ask`, `minis_config_confirm`,
     * `minis_task_completed`) and both chat-scoped notifiers carry the
     * conversation in the content intent's `minis://session/<id>` data, so a
     * click lands in the right chat without any extra plumbing at the call site.
     */
    data class Item(
        val tag: String?,
        val id: Int,
        val title: CharSequence?,
        val text: CharSequence?,
        val channelId: String? = null,
        val category: String? = null,
        val sessionId: String? = null,
    )

    private val listeners = mutableListOf<(List<Item>) -> Unit>()
    private val itemListeners = mutableListOf<(Item) -> Unit>()
    private val items = LinkedHashMap<String, Item>()

    val current: List<Item> get() = synchronized(items) { items.values.toList() }

    fun post(tag: String?, id: Int, notification: Notification) {
        val item = Item(
            tag = tag,
            id = id,
            title = notification.contentTitle,
            text = notification.contentText,
            channelId = notification.channelId,
            category = notification.category,
            sessionId = sessionIdOf(notification),
        )
        val snapshot = synchronized(items) {
            items["${tag ?: ""}#$id"] = item
            items.values.toList()
        }
        println("[notification] ${item.title ?: ""} — ${item.text ?: ""}")
        listeners.toList().forEach { runCatching { it(snapshot) } }
        itemListeners.toList().forEach { runCatching { it(item) } }
    }

    fun dismiss(tag: String?, id: Int) {
        synchronized(items) { items.remove("${tag ?: ""}#$id") }
    }

    fun clear() { synchronized(items) { items.clear() } }

    fun addListener(listener: (List<Item>) -> Unit) {
        listeners += listener
        runCatching { listener(current) }
    }

    fun removeListener(listener: (List<Item>) -> Unit) { listeners -= listener }

    /** Per-post callback (title, body, channel, session) — see [Item]. */
    fun addItemListener(listener: (Item) -> Unit) {
        itemListeners += listener
    }

    fun removeItemListener(listener: (Item) -> Unit) {
        itemListeners -= listener
    }

    /**
     * `minis://session/<id>` out of the notification's content intent, which is
     * how upstream's notifiers name the conversation they are about.
     */
    private fun sessionIdOf(notification: Notification): String? {
        val intent = notification.contentIntent?.sourceIntent ?: return null
        val data = intent.data?.toString()
        if (!data.isNullOrBlank() && data.startsWith("minis://session/")) {
            val id = data.removePrefix("minis://session/").substringBefore('/').substringBefore('?')
            if (id.isNotBlank()) return id
        }
        return intent.getExtras()?.getString("sessionId")?.takeIf { it.isNotBlank() }
    }
}

/**
 * `android.app.PendingIntent`: a captured intent plus the flags it was created
 * with. Nothing delivers it — there is no foreign process to deliver it from — but
 * [send] replays the intent onto the same Context, which is what the in-process
 * alarm and notification code does on a device.
 */
class PendingIntent private constructor(
    private val context: Context,
    private val intent: Intent?,
    private val kind: Int,
    private val requestCode: Int,
    private val flags: Int,
) {

    /**
     * The intent this was built from. Used by [DesktopNotificationCenter] to
     * recover the `minis://session/<id>` data a notification is about (the
     * desktop has no foreign process to deliver the intent to, but the
     * conversation id carried in it is exactly what a toast click needs).
     */
    val sourceIntent: Intent? get() = intent

    var component: android.content.ComponentName? = null

    /**
     * Delivers the intent the way the platform would — by [kind].
     *
     * v0.8.3 sent every pending intent into `Context.startActivity`, which is a
     * logging no-op on the desktop, so an `AlarmManager` alarm for a scheduled task
     * reached nothing at all. Now:
     *
     *  - [TYPE_BROADCAST] → [android.content.ManifestReceivers] (the receiver the
     *    intent names, or the ones registered for its action) *and* the in-process
     *    receivers behind [android.content.Context.sendBroadcast];
     *  - [TYPE_SERVICE] → the named `Service` subclass's `onStartCommand`, on a worker
     *    thread (the desktop has no service lifecycle, but the class is ours and
     *    upstream's `onStartCommand` is where the work is);
     *  - [TYPE_ACTIVITY] → `Context.startActivity` (a navigation request).
     */
    fun send() {
        val i = intent ?: return
        when (kind) {
            TYPE_BROADCAST -> {
                val manifest = android.content.ManifestReceivers.deliver(context, i)
                // Registered receivers see it too: on Android a broadcast goes to both.
                runCatching { context.sendBroadcast(i) }
                    .onFailure { android.util.Log.w("PendingIntent", "broadcast failed: ${it.message}") }
                if (!manifest && i.action != null) {
                    android.util.Log.w(
                        "PendingIntent",
                        "broadcast action=${i.action} had no manifest receiver — nothing ran",
                    )
                }
            }
            TYPE_SERVICE -> startService(i)
            else -> runCatching { context.startActivity(i) }
        }
    }

    /**
     * Starts the `Service` subclass the intent names by calling its own
     * `onStartCommand` (there is no service process to bind to on Windows). A class
     * that is not a `Service`, or cannot be constructed, is reported — never silently
     * ignored.
     */
    private fun startService(i: Intent) {
        val className = i.component?.className
        if (className == null) {
            android.util.Log.w("PendingIntent", "service intent has no component: ${i.action}")
            return
        }
        SERVICE_POOL.execute {
            try {
                val cls = Class.forName(className)
                val instance = cls.getDeclaredConstructor().newInstance()
                if (instance is android.app.Service) {
                    instance.onCreate()
                    instance.onStartCommand(i, 0, nextStartId())
                } else {
                    android.util.Log.w("PendingIntent", "$className is not a Service — nothing started")
                }
            } catch (t: Throwable) {
                android.util.Log.e("PendingIntent", "cannot start service $className: ${t.message}", t)
            }
        }
    }

    fun send(code: Int) = send()
    fun send(code: Int, data: Intent?) = data?.let { runCatching { context.startActivity(it) } } ?: Unit
    fun cancel() {}
    fun getCreatorPackage(): String? = context.packageName
    fun isImmutable(): Boolean = flags and FLAG_IMMUTABLE != 0
    fun getIntentSender(): Any = this

    companion object {
        const val FLAG_ONE_SHOT = 0x40000000
        const val FLAG_NO_CREATE = 0x20000000
        const val FLAG_CANCEL_CURRENT = 0x10000000
        const val FLAG_UPDATE_CURRENT = 0x08000000
        const val FLAG_IMMUTABLE = 0x04000000
        const val FLAG_MUTABLE = 0x02000000

        const val TYPE_ACTIVITY = 0
        const val TYPE_BROADCAST = 1
        const val TYPE_SERVICE = 2

        @JvmStatic
        fun getActivity(context: Context, requestCode: Int, intent: Intent, flags: Int): PendingIntent =
            PendingIntent(context, intent, TYPE_ACTIVITY, requestCode, flags)

        @JvmStatic
        fun getBroadcast(context: Context, requestCode: Int, intent: Intent, flags: Int): PendingIntent =
            PendingIntent(context, intent, TYPE_BROADCAST, requestCode, flags)

        @JvmStatic
        fun getService(context: Context, requestCode: Int, intent: Intent, flags: Int): PendingIntent =
            PendingIntent(context, intent, TYPE_SERVICE, requestCode, flags)

        @JvmStatic
        fun getForegroundService(context: Context, requestCode: Int, intent: Intent, flags: Int): PendingIntent =
            PendingIntent(context, intent, TYPE_SERVICE, requestCode, flags)

        private val SERVICE_POOL = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "minis-pending-service").apply { isDaemon = true }
        }

        private val startIds = java.util.concurrent.atomic.AtomicInteger(1)

        private fun nextStartId(): Int = startIds.getAndIncrement()
    }
}

/**
 * `android.app.AlarmManager`, implemented with a scheduled executor so upstream's
 * in-process scheduled tasks still fire while the window is open. `setRepeating`
 * keeps its interval; exact-alarm exemptions trivially hold because nothing is
 * batched.
 */
open class AlarmManager(private val context: Context? = null) {

    private val scheduler: java.util.concurrent.ScheduledThreadPoolExecutor by lazy {
        java.util.concurrent.ScheduledThreadPoolExecutor(1).apply {
            removeOnCancelPolicy = true
            threadFactory = java.util.concurrent.ThreadFactory { r ->
                Thread(r, "minis-alarm").apply { isDaemon = true }
            }
        }
    }

    private val scheduled = HashMap<PendingIntent, java.util.concurrent.Future<*>>()

    open fun set(type: Int, triggerAtMillis: Long, operation: PendingIntent?) {
        schedule(operation, (triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(0), 0L)
    }

    open fun setExact(type: Int, triggerAtMillis: Long, operation: PendingIntent?) = set(type, triggerAtMillis, operation)

    open fun setExactAndAllowWhileIdle(type: Int, triggerAtMillis: Long, operation: PendingIntent?) =
        set(type, triggerAtMillis, operation)

    open fun setAndAllowWhileIdle(type: Int, triggerAtMillis: Long, operation: PendingIntent?) =
        set(type, triggerAtMillis, operation)

    open fun setWindow(type: Int, windowStartMillis: Long, windowLengthMillis: Long, operation: PendingIntent?) =
        set(type, windowStartMillis, operation)

    open fun setInexactRepeating(type: Int, triggerAtMillis: Long, intervalMillis: Long, operation: PendingIntent?) {
        schedule(operation, (triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(0), intervalMillis)
    }

    open fun setRepeating(type: Int, triggerAtMillis: Long, intervalMillis: Long, operation: PendingIntent?) =
        setInexactRepeating(type, triggerAtMillis, intervalMillis, operation)

    open fun cancel(operation: PendingIntent?) {
        if (operation == null) return
        scheduled.remove(operation)?.cancel(false)
    }

    open fun canScheduleExactAlarms(): Boolean = true
    open fun getNextAlarmClock(): AlarmClockInfo? = null

    private fun schedule(operation: PendingIntent?, delayMillis: Long, intervalMillis: Long) {
        if (operation == null) return
        scheduled.remove(operation)?.cancel(false)
        val future = if (intervalMillis > 0) {
            scheduler.scheduleWithFixedDelay(
                { runCatching { operation.send() } },
                delayMillis,
                intervalMillis,
                java.util.concurrent.TimeUnit.MILLISECONDS,
            )
        } else {
            scheduler.schedule({ runCatching { operation.send() } }, delayMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        scheduled[operation] = future
    }

    class AlarmClockInfo(val triggerTime: Long, val showIntent: PendingIntent?)

    companion object {
        const val RTC_WAKEUP = 0
        const val RTC = 1
        const val ELAPSED_REALTIME_WAKEUP = 2
        const val ELAPSED_REALTIME = 3
        const val INTERVAL_FIFTEEN_MINUTES = 900_000L
        const val INTERVAL_HALF_HOUR = 1_800_000L
        const val INTERVAL_HOUR = 3_600_000L
        const val INTERVAL_HALF_DAY = 43_200_000L
        const val INTERVAL_DAY = 86_400_000L
        const val ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
    }
}

/** `android.app.LocaleManager` (API 33): per-app locales. */
open class LocaleManager {

    open var applicationLocales: android.os.LocaleList
        get() = appLocales
        set(value) {
            appLocales = value
            android.os.LocaleList.setDefault(value)
        }

    private var appLocales: android.os.LocaleList = android.os.LocaleList.getEmptyLocaleList()

}

/**
 * `android.app.ActivityManager`. Memory figures are real (derived from the JVM);
 * process lists and exit reasons are empty, because the app is the only process.
 */
open class ActivityManager {

    class MemoryInfo {
        var availMem: Long = 0
        var totalMem: Long = 0
        var threshold: Long = 0
        var lowMemory: Boolean = false
        var adbEnabled: Boolean = false
    }

    class RunningAppProcessInfo {
        var pid: Int = 0
        var processName: String = ""
        var uid: Int = 0
        var importance: Int = 0

        /** Upstream compares `info.importance` against these nested constants. */
        companion object {
            const val IMPORTANCE_FOREGROUND = 100
            const val IMPORTANCE_FOREGROUND_SERVICE = 125
            const val IMPORTANCE_VISIBLE = 200
            const val IMPORTANCE_SERVICE = 300
            const val IMPORTANCE_CACHED = 400
        }
    }

    open var largeMemoryClass: Int = 512

    open fun getMemoryInfo(outInfo: MemoryInfo) {
        val runtime = Runtime.getRuntime()
        outInfo.totalMem = runtime.maxMemory()
        outInfo.availMem = runtime.freeMemory()
        outInfo.threshold = (runtime.maxMemory() / 16)
        outInfo.lowMemory = false
    }

    open fun isLowRamDevice(): Boolean = false
    /**
     * `ActivityManager.getMemoryClass()`, read as a property (`am?.memoryClass`) by
     * EnvironmentBanner. A `val` and a `getX()` function cannot coexist here — both
     * would be `getMemoryClass()` on the JVM — so the property is the only spelling.
     */
    open val memoryClass: Int get() = 512

    open fun getRunningAppProcesses(): List<RunningAppProcessInfo> = emptyList()


    open fun getHistoricalProcessExitReasons(
        packageName: String?,
        pid: Int,
        maxNum: Int,
    ): List<ApplicationExitInfo> = emptyList()

    open fun killBackgroundProcesses(packageName: String?) {}

    companion object {
        const val IMPORTANCE_FOREGROUND = 100
        const val IMPORTANCE_FOREGROUND_SERVICE = 125
        const val IMPORTANCE_VISIBLE = 200
        const val IMPORTANCE_SERVICE = 300
        const val IMPORTANCE_CACHED = 400

        /**
         * Upstream calls this statically (`ActivityManager.getMyMemoryState(info)`),
         * so it lives on the companion; a static and an instance method of the same
         * name cannot coexist in one JVM class.
         */
        @JvmStatic
        fun getMyMemoryState(outState: RunningAppProcessInfo) {
            outState.pid = android.os.Process.myPid()
            outState.processName = "com.openminis.app"
            outState.importance = IMPORTANCE_FOREGROUND
        }
    }
}

/** `android.app.ApplicationExitInfo` — never produced on the desktop. */
class ApplicationExitInfo {
    var reason: Int = REASON_UNKNOWN
    var timestamp: Long = 0
    var importance: Int = 0
    var pid: Int = 0
    var processName: String? = null
    @get:JvmName("jvmDescription")
    @set:JvmName("jvmSetDescription")
    var description: String? = null

    val status: Int get() = reason
    val pss: Long get() = 0L
    val rss: Long get() = 0L
    val descriptionValue: String? get() = description
    val traceInputStream: java.io.InputStream? get() = null

    companion object {
        const val REASON_UNKNOWN = 0
        const val REASON_EXIT_SELF = 1
        const val REASON_SIGNALED = 2
        const val REASON_LOW_MEMORY = 3
        const val REASON_CRASH = 4
        const val REASON_CRASH_NATIVE = 5
        const val REASON_ANR = 6
        const val REASON_INITIALIZATION_FAILURE = 7
        const val REASON_PERMISSION_CHANGE = 8
        const val REASON_EXCESSIVE_RESOURCE_USAGE = 9
        const val REASON_USER_REQUESTED = 10
        const val REASON_USER_STOPPED = 11
        const val REASON_DEPENDENCY_DIED = 12
        const val REASON_OTHER = 13
        const val REASON_FREEZER = 14
    }
}
