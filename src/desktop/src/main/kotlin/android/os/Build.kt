package android.os

/** `android.os.Build` on the desktop: a fixed, modern API level. */
object Build {

    /** No Android ABI on the desktop; empty so callers fall through to their default. */
    @JvmField
    val SUPPORTED_ABIS: Array<String> = emptyArray()

    const val MANUFACTURER = "Microsoft"
    const val BRAND = "Windows"
    const val MODEL = "Desktop"
    const val DEVICE = "windows"
    const val PRODUCT = "minis-desktop"
    const val FINGERPRINT = "minis/desktop/windows"
    /** `Build.DISPLAY` — read by the diagnostics banner. */
    const val DISPLAY = "minis-desktop-0.2.0"

    object VERSION {
        const val SDK_INT: Int = 35
        const val RELEASE: String = "15"
        const val CODENAME: String = "REL"
        const val INCREMENTAL: String = "1"
    }

    object VERSION_CODES {
        const val LOLLIPOP = 21
        const val M = 23
        const val N = 24
        const val O = 26
        const val P = 28
        const val Q = 29
        const val R = 30
        const val S = 31
        const val TIRAMISU = 33
        const val UPSIDE_DOWN_CAKE = 34
        const val VANILLA_ICE_CREAM = 35
    }
}
