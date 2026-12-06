package android.content.pm

/** `PackageManager` on the desktop: enough for version and feature probes. */
open class PackageManager {
    class NameNotFoundException(message: String) : Exception(message)

    /** `ResolveInfo`: only the service info the speech probe inspects. */
    class ResolveInfo {
        var serviceInfo: Any? = null
    }

    class PackageInfo {
        var versionName: String? = null
        var versionCode: Long = 0
        var packageName: String = "com.openminis.app"

        /** API 28+ alias for [versionCode]; upstream reads whichever applies. */
        val longVersionCode: Long get() = versionCode
    }

    /** Manifest metadata (`<meta-data>`); the desktop build has none. */
    class ApplicationInfo {
        var metaData: android.os.Bundle? = null
        /** The app's private directory — EncryptedPrefsFactory looks for shared_prefs there. */
        var dataDir: String = android.content.Context.root().toString()
        var packageName: String = "com.openminis.app"
        var enabled: Boolean = true
    }

    /** API 33+ flag wrapper for the archive probe. */
    class PackageInfoFlags private constructor(val value: Long) {
        companion object {
            @JvmStatic
            fun of(mask: Long): PackageInfoFlags = PackageInfoFlags(mask)
        }
    }

    open fun getApplicationInfo(packageName: String, flags: Int): ApplicationInfo = ApplicationInfo().apply {
        this.packageName = packageName
    }

    /**
     * Upstream inspects a downloaded APK to refuse a mismatched package. On
     * Windows the update is an MSI, so there is no archive to read: the caller
     * gets null and installs the download as-is.
     */
    open fun getPackageArchiveInfo(archiveFilePath: String, flags: Int): PackageInfo? = null

    open fun getPackageArchiveInfo(archiveFilePath: String, flags: PackageInfoFlags): PackageInfo? = null

    /** The Windows app icon lives in the .exe, not in a package; the launcher has it. */
    open fun getApplicationIcon(packageName: String): android.graphics.drawable.Drawable =
        android.graphics.drawable.Drawable()

    /** Sideloading has no per-app toggle on Windows. */
    open fun canRequestPackageInstalls(): Boolean = true

    /** No launcher component to enable/disable on the desktop. */
    open fun setComponentEnabledSetting(componentName: android.content.ComponentName?, newState: Int, flags: Int) = Unit

    open fun getPackageInfo(packageName: String, flags: Int): PackageInfo = PackageInfo().apply {
        this.packageName = packageName
        versionName = "0.2.0"
        versionCode = 1
    }

    /**
     * No package on Windows registers an intent filter for a recognition service, so the
     * query is always empty — which is exactly what the engine's availability probe needs
     * to conclude "no platform recogniser, use the provider engine".
     */
    open fun queryIntentServices(
        intent: android.content.Intent,
        flags: Int,
    ): MutableList<ResolveInfo> = mutableListOf()

    /**
     * `hasSystemFeature` (audit C P2-18): `false` only where that is the truth.
     *
     * It used to be a flat `false`, which is the mirror image of
     * `checkSelfPermission`'s flat `true`: the *absence* branch always won, so
     * nothing could ever be explained. `PlatformCapabilities` now owns the table
     * (microphone / camera / telephony / touchscreen / GPS are genuinely absent
     * — with a reason each), and an unclassified feature is logged once.
     */
    open fun hasSystemFeature(feature: String): Boolean =
        com.openminis.desktop.platform.PlatformCapabilities.hasFeature(feature)
    open fun getLaunchIntentForPackage(packageName: String): android.content.Intent? = null
    open fun getApplicationLabel(info: Any?): CharSequence = "Minis"

    companion object {
        const val PERMISSION_GRANTED = 0
        const val PERMISSION_DENIED = -1

        /** Component enabled-state values (AppIconRepository flips the launcher alias). */
        const val COMPONENT_ENABLED_STATE_DEFAULT = 0
        const val COMPONENT_ENABLED_STATE_ENABLED = 1
        const val COMPONENT_ENABLED_STATE_DISABLED = 2
        const val COMPONENT_ENABLED_STATE_DISABLED_USER = 3
        const val COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED = 4

        const val DONT_KILL_APP = 0x00000001
        const val SYNC = 0x00000000
        const val GET_ACTIVITIES = 0x00000001
        const val MATCH_DEFAULT_ONLY = 0x00010000

        /** Android 13 typed-flag alias used by the archive probe. */
        val GET_META_DATA_FLAGS = PackageInfoFlags.of(GET_META_DATA.toLong())

        const val GET_META_DATA = 128
        const val GET_SIGNATURES = 64
        const val FEATURE_MICROPHONE = "android.hardware.microphone"
        const val FEATURE_CAMERA = "android.hardware.camera"
        const val FEATURE_CAMERA_ANY = "android.hardware.camera.any"
        const val FEATURE_TELEPHONY = "android.hardware.telephony"
        const val FEATURE_TOUCHSCREEN = "android.hardware.touchscreen"
        const val FEATURE_LOCATION_GPS = "android.hardware.location.gps"
    }
}
