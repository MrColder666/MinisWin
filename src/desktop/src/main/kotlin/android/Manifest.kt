package android

/**
 * `android.Manifest.permission`: the permission names upstream asks for. On Windows the
 * corresponding capabilities are either always available (files, clipboard) or absent
 * (telephony), and `Context.checkSelfPermission` answers accordingly — so the constants
 * only need to be the canonical strings.
 */
object Manifest {

    object permission {
        const val INTERNET = "android.permission.INTERNET"
        const val ACCESS_NETWORK_STATE = "android.permission.ACCESS_NETWORK_STATE"
        const val ACCESS_WIFI_STATE = "android.permission.ACCESS_WIFI_STATE"
        const val CHANGE_NETWORK_STATE = "android.permission.CHANGE_NETWORK_STATE"

        const val READ_EXTERNAL_STORAGE = "android.permission.READ_EXTERNAL_STORAGE"
        const val WRITE_EXTERNAL_STORAGE = "android.permission.WRITE_EXTERNAL_STORAGE"
        const val MANAGE_EXTERNAL_STORAGE = "android.permission.MANAGE_EXTERNAL_STORAGE"
        const val MANAGE_DOCUMENTS = "android.permission.MANAGE_DOCUMENTS"

        const val RECORD_AUDIO = "android.permission.RECORD_AUDIO"
        const val MODIFY_AUDIO_SETTINGS = "android.permission.MODIFY_AUDIO_SETTINGS"
        const val CAMERA = "android.permission.CAMERA"

        const val ACCESS_FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
        const val ACCESS_COARSE_LOCATION = "android.permission.ACCESS_COARSE_LOCATION"
        const val ACCESS_BACKGROUND_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION"

        const val READ_CONTACTS = "android.permission.READ_CONTACTS"
        const val WRITE_CONTACTS = "android.permission.WRITE_CONTACTS"
        const val READ_CALENDAR = "android.permission.READ_CALENDAR"
        const val WRITE_CALENDAR = "android.permission.WRITE_CALENDAR"

        const val POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
        const val SYSTEM_ALERT_WINDOW = "android.permission.SYSTEM_ALERT_WINDOW"
        const val FOREGROUND_SERVICE = "android.permission.FOREGROUND_SERVICE"
        const val FOREGROUND_SERVICE_MICROPHONE = "android.permission.FOREGROUND_SERVICE_MICROPHONE"
        const val FOREGROUND_SERVICE_DATA_SYNC = "android.permission.FOREGROUND_SERVICE_DATA_SYNC"
        const val WAKE_LOCK = "android.permission.WAKE_LOCK"
        const val REQUEST_IGNORE_BATTERY_OPTIMIZATIONS = "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"
        const val SCHEDULE_EXACT_ALARM = "android.permission.SCHEDULE_EXACT_ALARM"
        const val USE_EXACT_ALARM = "android.permission.USE_EXACT_ALARM"
        const val VIBRATE = "android.permission.VIBRATE"
        const val QUERY_ALL_PACKAGES = "android.permission.QUERY_ALL_PACKAGES"
        const val REQUEST_INSTALL_PACKAGES = "android.permission.REQUEST_INSTALL_PACKAGES"
        const val INSTALL_SHORTCUT = "com.android.launcher.permission.INSTALL_SHORTCUT"
        const val BIND_ACCESSIBILITY_SERVICE = "android.permission.BIND_ACCESSIBILITY_SERVICE"
        const val BIND_NOTIFICATION_LISTENER_SERVICE =
            "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
        const val BLUETOOTH_CONNECT = "android.permission.BLUETOOTH_CONNECT"
        const val BLUETOOTH_SCAN = "android.permission.BLUETOOTH_SCAN"
    }

    object permission_group {
        const val STORAGE = "android.permission-group.STORAGE"
        const val MICROPHONE = "android.permission-group.MICROPHONE"
        const val LOCATION = "android.permission-group.LOCATION"
        const val CONTACTS = "android.permission-group.CONTACTS"
        const val CALENDAR = "android.permission-group.CALENDAR"
        const val CAMERA = "android.permission-group.CAMERA"
        const val NOTIFICATIONS = "android.permission-group.NOTIFICATIONS"
    }
}
