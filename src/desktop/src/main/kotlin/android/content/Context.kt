package android.content

import java.io.File

/**
 * `android.content.Context` on the desktop.
 *
 * Upstream passes Context around for file paths, preferences and string
 * resources. The desktop build has no Activity, so this class carries the
 * process-wide state directly; [com.openminis.desktop.platform.DesktopContext]
 * is the single instance the app uses.
 */
open class Context {

    open val applicationContext: Context get() = this
    open val packageName: String = "com.openminis.app"
    open val packageManager: android.content.pm.PackageManager = android.content.pm.PackageManager()
    open val contentResolver: ContentResolver = ContentResolver()
    open val applicationInfo: android.content.pm.PackageManager.ApplicationInfo
        get() = android.content.pm.PackageManager.ApplicationInfo().apply {
            packageName = this@Context.packageName
            dataDir = android.content.Context.root().toString()
        }

    // Getters, not `val`s: the data root can move to %TEMP%\Minis during
    // startup (AppPaths.adoptFallbackRoot) and a directory captured here at
    // construction time would keep pointing at the unwritable one.
    open val filesDir: File get() = root().resolve("files").toFile()
    open val cacheDir: File get() = root().resolve("cache").toFile()
    // v0.9.0 (P2-3): the last two of this family that were still captured
    // `val`s — the same "root moved to %TEMP%, directory still points at the
    // unwritable one" defect the two above already had fixed.
    open val noBackupFilesDir: File get() = root().resolve("no_backup").toFile()
    open val externalCacheDir: File? get() = root().resolve("external_cache").toFile()

    /**
     * One `SharedPreferences` per name for the whole process, not per Context.
     *
     * Android has a single Application Context, so a listener registered on it
     * sees every write. The desktop has several Context objects ([applicationContext]
     * returns `MinisApp`, the UI reads `DesktopContext`), and a per-instance map
     * gave each of them its own copy of the same file: a write through one was
     * invisible to a listener on another, and whichever instance saved last
     * overwrote the rest. The appearance plumbing depends on the shared instance
     * (Settings → Appearance writes, the root composition listens), so the map
     * is process-wide, keyed by name — the same contract Android gives.
     */
    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences = synchronized(sharedPrefs) {
        sharedPrefs.getOrPut(name) { FileSharedPreferences(sharedPreferencesFile(name)) }
    }

    /**
     * The JSON file behind [getSharedPreferences]. Used by the crypto shim to narrow
     * the file ACL and to name the path in the "secrets are/aren't encrypted" log
     * (v0.8.6, audit C P1-4); nothing else may write it directly.
     */
    open fun sharedPreferencesFile(name: String): File = root().resolve("prefs/$name.json").toFile()

    open fun deleteSharedPreferences(name: String): Boolean =
        synchronized(sharedPrefs) { sharedPrefs.remove(name) != null }

    /** Reads through the app's string tables, so the chosen language applies here too. */
    open fun getString(resId: Int): String = com.openminis.app.i18n.Strings.text(resId)

    open fun getString(resId: Int, vararg formatArgs: Any?): String =
        runCatching { String.format(getString(resId), *formatArgs) }.getOrDefault(getString(resId))

    open fun getDatabasePath(name: String): File = root().resolve("db/$name").toFile().also { it.parentFile?.mkdirs() }
    open fun getDir(name: String, mode: Int): File = root().resolve("app_$name").toFile().also { it.mkdirs() }

    open fun deleteDatabase(name: String): Boolean = getDatabasePath(name).delete()
    open fun deleteFile(name: String): Boolean = filesDir.resolve(name).delete()
    open fun fileList(): Array<String> = filesDir.list() ?: emptyArray()

    open fun openFileInput(name: String) = filesDir.resolve(name).inputStream()
    open fun openFileOutput(name: String, mode: Int) = filesDir.resolve(name).outputStream()

    open fun startActivity(intent: Intent) {
        if (intent.action == null && intent.data == null) return
        // Nothing dispatches intents on Windows; log so a missing handler is visible.
        android.util.Log.d("Context", "startActivity(${intent.action ?: intent.data})")
    }

    open fun startActivities(intents: Array<Intent>) = intents.forEach { startActivity(it) }

    /**
     * `Context.checkSelfPermission` (audit C P2-18).
     *
     * It used to answer GRANTED for everything, which made every "may I use the
     * mic / camera / location?" question a fake success. The answer now comes
     * from `PlatformCapabilities`: GRANTED for the capabilities the desktop
     * really implements (notifications, filesystem), DENIED for the ones it does
     * not (microphone, camera, contacts, calendar, location, media libraries), so
     * a caller takes its own "not granted / unsupported here" branch. The reason
     * is logged the first time a permission is refused.
     */
    open fun checkSelfPermission(permission: String): Int {
        val state = com.openminis.desktop.platform.PlatformCapabilities.permissionState(permission)
        if (state != PERMISSION_GRANTED) {
            com.openminis.app.logging.AppLogger.info(
                "Context",
                "checkSelfPermission($permission) -> DENIED: " +
                    (com.openminis.desktop.platform.PlatformCapabilities.permissionReason(permission) ?: ""),
            )
        }
        return state
    }

    open fun checkCallingOrSelfPermission(permission: String): Int = PERMISSION_GRANTED

    open fun grantUriPermission(toPackage: String?, uri: android.net.Uri?, modeFlags: Int) {}

    open fun revokeUriPermission(uri: android.net.Uri?, modeFlags: Int) {}

    open fun createConfigurationContext(overrideConfiguration: android.content.res.Configuration): Context = this

    /**
     * Windows has no system services, so this hands out the desktop shims. The map is
     * per-process (not per-Context) because that is what "system service" means: one
     * clipboard, one alarm scheduler, one notification tray for the whole app.
     */
    open fun getSystemService(name: String): Any? = SystemServices.get(name)

    /** Kotlin-friendly typed form: `getSystemService(PowerManager::class.java)`. */
    /** Framework-typed form; Android annotates it non-null, and so does upstream. */
    @Suppress("UNCHECKED_CAST")
    open fun <T> getSystemService(serviceClass: Class<T>): T =
        (SystemServices.get(SystemServices.nameFor(serviceClass)) as? T)
            ?: runCatching { serviceClass.getDeclaredConstructor().newInstance() }.getOrNull()
            ?: throw IllegalStateException("no desktop system service for ${serviceClass.name}")

    open fun getColor(resId: Int): Int = resources.getColor(resId)

    open fun getDrawable(resId: Int): android.graphics.drawable.Drawable? = resources.getDrawable(resId)

    open fun getText(resId: Int): CharSequence = resources.getString(resId)

    open fun getExternalFilesDir(type: String?): File = android.os.Environment.getExternalFilesDir(this, type)

    open fun getExternalCacheDirs(): Array<File> = listOfNotNull(externalCacheDir).toTypedArray()

    open val resources: android.content.res.Resources get() = ResourcesHolder.of(this)

    open val assets: android.content.res.AssetManager get() = AssetHolder.of(this)

    open val theme: android.content.res.Resources.Theme get() = android.content.res.Resources.Theme()


    open fun sendBroadcast(intent: Intent) {
        BroadcastRegistry.deliver(this, intent)
    }

    open fun sendBroadcast(intent: Intent, receiverPermission: String?) = sendBroadcast(intent)

    open fun sendOrderedBroadcast(intent: Intent, receiverPermission: String?) = sendBroadcast(intent)

    /**
     * The seven-argument ordered broadcast the speech engine uses to ask the platform
     * for its supported languages. Nothing answers, so [resultReceiver] is never called
     * and the engine falls back to its own locale list.
     */
    open fun sendOrderedBroadcast(
        intent: Intent,
        receiverPermission: String?,
        resultReceiver: BroadcastReceiver?,
        scheduler: android.os.Handler?,
        initialCode: Int,
        initialData: String?,
        initialExtras: android.os.Bundle?,
    ) = sendBroadcast(intent)

    open fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? =
        BroadcastRegistry.register(receiver, filter)

    open fun registerReceiver(
        receiver: BroadcastReceiver?,
        filter: IntentFilter?,
        flags: Int,
    ): Intent? = BroadcastRegistry.register(receiver, filter)

    open fun unregisterReceiver(receiver: BroadcastReceiver?) = BroadcastRegistry.unregister(receiver)

    companion object {
        const val PERMISSION_GRANTED = 0
        const val PERMISSION_DENIED = -1

        const val ACCESSIBILITY_SERVICE = "accessibility"
        const val ACCOUNT_SERVICE = "account"
        const val ACTIVITY_SERVICE = "activity"
        const val ALARM_SERVICE = "alarm"
        const val AUDIO_SERVICE = "audio"
        const val BATTERY_SERVICE = "batterymanager"
        const val BLUETOOTH_SERVICE = "bluetooth"
        const val CAMERA_SERVICE = "camera"
        const val CLIPBOARD_SERVICE = "clipboard"
        const val CONNECTIVITY_SERVICE = "connectivity"
        const val DISPLAY_SERVICE = "display"
        const val DOWNLOAD_SERVICE = "download"
        const val INPUT_METHOD_SERVICE = "input_method"
        const val INPUT_SERVICE = "input"
        const val JOB_SCHEDULER_SERVICE = "jobscheduler"
        const val KEYGUARD_SERVICE = "keyguard"
        const val LAYOUT_INFLATER_SERVICE = "layout_inflater"
        const val LOCALE_SERVICE = "locale"
        const val LOCATION_SERVICE = "location"
        const val MEDIA_SESSION_SERVICE = "media_session"
        const val NOTIFICATION_SERVICE = "notification"
        const val NSD_SERVICE = "servicediscovery"
        const val POWER_SERVICE = "power"
        const val PRINT_SERVICE = "print"
        const val SENSOR_SERVICE = "sensor"
        const val STORAGE_SERVICE = "storage"
        const val TELEPHONY_SERVICE = "phone"
        const val TEXT_SERVICES_MANAGER_SERVICE = "textservices"
        const val UI_MODE_SERVICE = "uimode"
        const val USAGE_STATS_SERVICE = "usagestats"
        const val VIBRATOR_SERVICE = "vibrator"
        const val WALLPAPER_SERVICE = "wallpaper"
        const val WIFI_SERVICE = "wifi"
        const val WINDOW_SERVICE = "window"
        const val APPWIDGET_SERVICE = "appwidget"
        const val SPEECH_SERVICE = "speech"

        const val MODE_PRIVATE = 0
        const val MODE_APPEND = 1
        const val MODE_MULTI_PROCESS = 4
        const val MODE_WORLD_READABLE = 2
        const val MODE_WORLD_WRITEABLE = 1

        /** Process-wide preference stores, one per name (see [getSharedPreferences]). */
        private val sharedPrefs = HashMap<String, SharedPreferences>()

        /**
         * The app's data directory — delegated to [com.openminis.desktop.platform.AppPaths]
         * since v0.8.3. It used to recompute `%LOCALAPPDATA%\Minis` here, which meant a
         * startup that had to fall back to `%TEMP%\Minis` (unwritable roaming profile)
         * still had preferences, logs and databases pointing at the directory that had
         * just failed the probe.
         */
        fun root(): java.nio.file.Path =
            com.openminis.desktop.platform.AppPaths.root.also { runCatching { java.nio.file.Files.createDirectories(it) } }
    }
}

/**
 * The single instance of each shim "system service". Living in the companion of
 * [Context] keeps `getSystemService` cheap and, more importantly, keeps the clipboard
 * and the notification tray shared between every Context in the process — which is the
 * behaviour ported code depends on.
 */
internal object SystemServices {

    private val instances = java.util.concurrent.ConcurrentHashMap<String, Any>()

    fun get(name: String): Any? = when (name) {
        Context.CLIPBOARD_SERVICE -> instance(name) { android.content.ClipboardManager() }
        Context.ACTIVITY_SERVICE -> instance(name) { android.app.ActivityManager() }
        Context.ALARM_SERVICE -> instance(name) { android.app.AlarmManager() }
        Context.NOTIFICATION_SERVICE -> instance(name) { android.app.NotificationManager() }
        Context.POWER_SERVICE -> instance(name) { android.os.PowerManager() }
        Context.BATTERY_SERVICE -> instance(name) { android.os.BatteryManager() }
        Context.CONNECTIVITY_SERVICE -> instance(name) { android.net.ConnectivityManager() }
        Context.WIFI_SERVICE -> instance(name) { android.net.WifiManager() }
        Context.AUDIO_SERVICE -> instance(name) { android.media.AudioManager() }
        Context.INPUT_METHOD_SERVICE -> instance(name) { android.view.inputmethod.InputMethodManager() }
        Context.ACCESSIBILITY_SERVICE -> instance(name) { android.view.accessibility.AccessibilityManager() }
        Context.LOCALE_SERVICE -> instance(name) { android.app.LocaleManager() }
        Context.DISPLAY_SERVICE -> instance(name) { android.hardware.display.DisplayManager() }
        Context.INPUT_SERVICE -> instance(name) { android.hardware.input.InputManager() }
        Context.LOCATION_SERVICE -> instance(name) { android.location.LocationManager() }
        Context.WINDOW_SERVICE -> instance(name) { android.view.WindowManager() }
        Context.PRINT_SERVICE -> instance(name) { android.print.PrintManager() }
        Context.TELEPHONY_SERVICE -> instance(name) { android.telephony.TelephonyManager() }
        Context.STORAGE_SERVICE -> instance(name) { android.os.storage.StorageManager() }
        Context.USAGE_STATS_SERVICE -> null
        else -> null
    }

    fun nameFor(serviceClass: Class<*>): String = when (serviceClass.name) {
        "android.content.ClipboardManager" -> Context.CLIPBOARD_SERVICE
        "android.app.ActivityManager" -> Context.ACTIVITY_SERVICE
        "android.app.AlarmManager" -> Context.ALARM_SERVICE
        "android.app.NotificationManager" -> Context.NOTIFICATION_SERVICE
        "android.app.LocaleManager" -> Context.LOCALE_SERVICE
        "android.os.PowerManager" -> Context.POWER_SERVICE
        "android.os.BatteryManager" -> Context.BATTERY_SERVICE
        "android.net.ConnectivityManager" -> Context.CONNECTIVITY_SERVICE
        "android.media.AudioManager" -> Context.AUDIO_SERVICE
        "android.view.inputmethod.InputMethodManager" -> Context.INPUT_METHOD_SERVICE
        "android.view.accessibility.AccessibilityManager" -> Context.ACCESSIBILITY_SERVICE
        "android.hardware.display.DisplayManager" -> Context.DISPLAY_SERVICE
        "android.hardware.input.InputManager" -> Context.INPUT_SERVICE
        "android.location.LocationManager" -> Context.LOCATION_SERVICE
        "android.view.WindowManager" -> Context.WINDOW_SERVICE
        "android.print.PrintManager" -> Context.PRINT_SERVICE
        "android.telephony.TelephonyManager" -> Context.TELEPHONY_SERVICE
        "android.os.storage.StorageManager" -> Context.STORAGE_SERVICE
        else -> serviceClass.simpleName?.lowercase() ?: ""
    }

    private fun instance(name: String, create: () -> Any): Any =
        instances.computeIfAbsent(name) { create() }
}

private object ResourcesHolder {
    private val perContext = java.util.WeakHashMap<Context, android.content.res.Resources>()

    @Synchronized
    fun of(context: Context): android.content.res.Resources =
        perContext.getOrPut(context) { android.content.res.Resources(context) }
}

private object AssetHolder {
    private val perContext = java.util.WeakHashMap<Context, android.content.res.AssetManager>()

    @Synchronized
    fun of(context: Context): android.content.res.AssetManager =
        perContext.getOrPut(context) { android.content.res.AssetManager(context) }
}

/**
 * The in-process broadcast bus. Android has a system-wide one; on Windows the app is the
 * only process, so receivers registered through [Context.registerReceiver] are delivered
 * to synchronously on the calling thread — which is what an in-process receiver expects.
 */
internal object BroadcastRegistry {

    private data class Entry(val receiver: android.content.BroadcastReceiver, val filter: android.content.IntentFilter?)

    private val entries = mutableListOf<Entry>()

    @Synchronized
    fun register(receiver: android.content.BroadcastReceiver?, filter: android.content.IntentFilter?): Intent? {
        if (receiver != null) entries += Entry(receiver, filter)
        return null
    }

    @Synchronized
    fun unregister(receiver: android.content.BroadcastReceiver?) {
        if (receiver != null) entries.removeAll { it.receiver === receiver }
    }

    fun deliver(context: Context, intent: Intent) {
        val snapshot = synchronized(this) { entries.toList() }
        snapshot.forEach { entry ->
            val matches = entry.filter?.hasAction(intent.action) ?: true
            if (matches) runCatching { entry.receiver.onReceive(context.applicationContext, intent) }
        }
    }
}
