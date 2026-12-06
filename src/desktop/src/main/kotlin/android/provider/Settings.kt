package android.provider

import android.content.ContentResolver
import android.content.Context
import java.io.File
import java.util.Properties

/**
 * `android.provider.Settings` on the desktop.
 *
 * Windows has no Settings.Secure/Global/System provider, so the three tables live
 * in one properties file under `%LOCALAPPDATA%\Minis\settings.properties`. Reads of
 * keys nothing ever wrote return null / the caller's default, which is exactly what
 * ported Android code sees on a device where the setting is unset — so the
 * `?:` fallbacks upstream already has keep working.
 *
 * The `ACTION_*` strings are kept verbatim: upstream builds an `Intent` from them
 * and [Context.startActivity] is a no-op on the desktop, so their value only needs
 * to be stable, not resolvable.
 */
object Settings {

    const val ACTION_SETTINGS = "android.settings.SETTINGS"
    const val ACTION_APPLICATION_SETTINGS = "android.settings.APPLICATION_SETTINGS"
    const val ACTION_APPLICATION_DETAILS_SETTINGS = "android.settings.APPLICATION_DETAILS_SETTINGS"
    const val ACTION_MANAGE_APPLICATIONS_SETTINGS = "android.settings.MANAGE_APPLICATIONS_SETTINGS"
    const val ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION =
        "android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION"
    const val ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION =
        "android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"
    const val ACTION_MANAGE_OVERLAY_PERMISSION = "android.settings.action.MANAGE_OVERLAY_PERMISSION"
    const val ACTION_MANAGE_UNKNOWN_APP_SOURCES = "android.settings.MANAGE_UNKNOWN_APP_SOURCES"
    const val ACTION_ACCESSIBILITY_SETTINGS = "android.settings.ACCESSIBILITY_SETTINGS"
    const val ACTION_NOTIFICATION_LISTENER_SETTINGS = "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"
    const val ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS =
        "android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS"
    const val ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS = "android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"
    const val ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS = "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"
    const val ACTION_PRIVACY_SETTINGS = "android.settings.PRIVACY_SETTINGS"
    const val ACTION_APP_NOTIFICATION_SETTINGS = "android.settings.APP_NOTIFICATION_SETTINGS"
    const val ACTION_DISPLAY_SETTINGS = "android.settings.DISPLAY_SETTINGS"
    const val ACTION_SOUND_SETTINGS = "android.settings.SOUND_SETTINGS"
    const val ACTION_LOCALE_SETTINGS = "android.settings.LOCALE_SETTINGS"
    const val ACTION_WIFI_SETTINGS = "android.settings.WIFI_SETTINGS"
    const val ACTION_DATA_USAGE_SETTINGS = "android.settings.DATA_USAGE_SETTINGS"
    const val ACTION_INPUT_METHOD_SETTINGS = "android.settings.INPUT_METHOD_SETTINGS"
    const val ACTION_VOICE_INPUT_SETTINGS = "android.settings.VOICE_INPUT_SETTINGS"
    const val ACTION_USAGE_ACCESS_SETTINGS = "android.settings.USAGE_ACCESS_SETTINGS"

    const val EXTRA_PACKAGE_NAME = "android.provider.extra.PACKAGE_NAME"
    const val EXTRA_APP_PACKAGE = "android.provider.extra.APP_PACKAGE"
    const val EXTRA_CHANNEL_ID = "android.provider.extra.CHANNEL_ID"

    /** Draw-over-other-apps is meaningless on Windows; report it as granted. */
    @JvmStatic
    fun canDrawOverlays(context: Context): Boolean = true

    /**
     * Exact alarms (audit C P2-18): **false**.
     *
     * The desktop's `AlarmManager` is an in-process executor: it fires on time
     * while Minis runs and not at all once the window is closed. Claiming `true`
     * promised upstream's callers — and through them the user — an alarm that
     * would silently never ring. Callers now take their "no exact alarm" branch,
     * and 桌面设置 says why.
     */
    @JvmStatic
    fun canScheduleExactAlarms(): Boolean {
        runCatching {
            com.openminis.app.logging.AppLogger.info(
                "Settings",
                "canScheduleExactAlarms -> false: " +
                    com.openminis.desktop.platform.PlatformCapabilities.EXACT_ALARMS_REASON,
            )
        }
        return com.openminis.desktop.platform.PlatformCapabilities.EXACT_ALARMS_AVAILABLE
    }

    // ---- storage -----------------------------------------------------------

    private val store: Properties by lazy { load() }
    private val lock = Any()

    private fun load(): Properties {
        val props = Properties()
        runCatching {
            val file = File(Context.root().toFile(), "settings.properties")
            if (file.exists()) file.inputStream().use { props.load(it) }
        }
        return props
    }

    private fun save() {
        runCatching {
            val file = File(Context.root().toFile(), "settings.properties")
            file.parentFile?.mkdirs()
            synchronized(lock) { file.outputStream().use { store.store(it, "Minis desktop settings shim") } }
        }
    }

    internal fun read(table: String, key: String): String? =
        synchronized(lock) { store.getProperty("$table/$key") }

    internal fun write(table: String, key: String, value: String) {
        synchronized(lock) { store.setProperty("$table/$key", value) }
        save()
    }

    internal fun erase(table: String, key: String) {
        synchronized(lock) { store.remove("$table/$key") }
        save()
    }

    /** Shared body of the three tables. */
    abstract class NameValueTable(private val table: String) {

        fun getString(resolver: ContentResolver?, name: String): String? = read(table, name)

        fun getString(resolver: ContentResolver?, name: String, def: String): String =
            read(table, name) ?: def

        fun getInt(resolver: ContentResolver?, name: String, def: Int): Int =
            read(table, name)?.trim()?.toIntOrNull() ?: def

        fun getInt(resolver: ContentResolver?, name: String): Int = getInt(resolver, name, 0)

        fun getLong(resolver: ContentResolver?, name: String, def: Long): Long =
            read(table, name)?.trim()?.toLongOrNull() ?: def

        fun getLong(resolver: ContentResolver?, name: String): Long = getLong(resolver, name, 0L)

        fun getFloat(resolver: ContentResolver?, name: String, def: Float): Float =
            read(table, name)?.trim()?.toFloatOrNull() ?: def

        fun getFloat(resolver: ContentResolver?, name: String): Float = getFloat(resolver, name, 0f)

        fun putString(resolver: ContentResolver?, name: String, value: String?): Boolean {
            if (value == null) erase(table, name) else write(table, name, value)
            return true
        }

        fun putInt(resolver: ContentResolver?, name: String, value: Int): Boolean {
            write(table, name, value.toString())
            return true
        }

        fun putLong(resolver: ContentResolver?, name: String, value: Long): Boolean {
            write(table, name, value.toString())
            return true
        }

        fun putFloat(resolver: ContentResolver?, name: String, value: Float): Boolean {
            write(table, name, value.toString())
            return true
        }
    }

    /** Keys the app reads for identity, accessibility and input-method wiring. */
    object Secure : NameValueTable("secure") {
        const val ANDROID_ID = "android_id"
        const val ENABLED_ACCESSIBILITY_SERVICES = "enabled_accessibility_services"
        const val ACCESSIBILITY_ENABLED = "accessibility_enabled"
        const val VOICE_RECOGNITION_SERVICE = "voice_recognition_service"
        const val DEFAULT_INPUT_METHOD = "default_input_method"
        const val ENABLED_INPUT_METHODS = "enabled_input_methods"
        const val DEFAULT_ASSISTANT = "assistant"
        const val TOUCH_EXPLORATION_ENABLED = "touch_exploration_enabled"
        const val DEVICE_PROVISIONED = "device_provisioned"
    }

    object Global : NameValueTable("global") {
        const val DEVICE_NAME = "device_name"
        const val HTTP_PROXY = "http_proxy"
        const val ANIMATOR_DURATION_SCALE = "animator_duration_scale"
        const val TRANSITION_ANIMATION_SCALE = "transition_animation_scale"
        const val WINDOW_ANIMATION_SCALE = "window_animation_scale"
        const val AUTO_TIME = "auto_time"
        const val AUTO_TIME_ZONE = "auto_time_zone"
        const val ADB_ENABLED = "adb_enabled"
        const val DEVELOPMENT_SETTINGS_ENABLED = "development_settings_enabled"
        const val STAY_ON_WHILE_PLUGGED_IN = "stay_on_while_plugged_in"
        const val AIRPLANE_MODE_ON = "airplane_mode_on"
    }

    object System : NameValueTable("system") {
        const val SCREEN_BRIGHTNESS = "screen_brightness"
        const val SCREEN_BRIGHTNESS_MODE = "screen_brightness_mode"
        const val SCREEN_OFF_TIMEOUT = "screen_off_timeout"
        const val ACCELEROMETER_ROTATION = "accelerometer_rotation"
        const val TIME_12_24 = "time_12_24"
        const val FONT_SCALE = "font_scale"
        const val SOUND_EFFECTS_ENABLED = "sound_effects_enabled"
        const val VIBRATE_ON = "vibrate_on"
    }
}
