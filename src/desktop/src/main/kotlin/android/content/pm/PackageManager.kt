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
    }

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

    open fun hasSystemFeature(feature: String): Boolean = false
    open fun getLaunchIntentForPackage(packageName: String): android.content.Intent? = null
    open fun getApplicationLabel(info: Any?): CharSequence = "Minis"

    companion object {
        const val PERMISSION_GRANTED = 0
        const val PERMISSION_DENIED = -1
        const val GET_META_DATA = 128
        const val GET_SIGNATURES = 64
    }
}
