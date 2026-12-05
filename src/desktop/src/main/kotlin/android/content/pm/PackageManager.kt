package android.content.pm

/** `PackageManager` on the desktop: enough for version and feature probes. */
open class PackageManager {
    class NameNotFoundException(message: String) : Exception(message)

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
