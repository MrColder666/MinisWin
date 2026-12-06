package com.openminis.desktop.platform

import android.Manifest
import android.content.pm.PackageManager
import com.openminis.app.logging.AppLogger
import java.util.concurrent.ConcurrentHashMap

/**
 * What this platform can actually do, stated once (audit C P2-18).
 *
 * Three probes used to answer from opposite lies:
 *
 * | probe | old answer | why it was wrong |
 * |---|---|---|
 * | `Context.checkSelfPermission` | always `GRANTED` | every "is the mic/camera/location available?" question said yes, so the caller took its *success* branch and then failed somewhere unrelated — or silently did nothing |
 * | `PackageManager.hasSystemFeature` | always `false` | the opposite lie: the *absence* branch always won, so nothing could ever be explained |
 * | `Settings.canScheduleExactAlarms` | always `true` | claimed a capability whose contract (fire while the app is closed) this platform cannot meet |
 *
 * The rule here is: answer what is true, and **attach the reason** so the caller
 * lands on its "unsupported on this platform" branch with something to say. A
 * permission is GRANTED only when the desktop genuinely implements the
 * capability behind it:
 *
 *  - `POST_NOTIFICATIONS` — yes: `Notifier` posts real WinRT toasts / tray
 *    balloons / in-app banners.
 *  - storage permissions — yes: the app reads and writes the real filesystem
 *    (`%LOCALAPPDATA%\Minis`), no runtime grant exists on Windows.
 *  - microphone, camera, contacts, calendar, location, media libraries, phone,
 *    SMS, Bluetooth, body sensors — **no**: none of those subsystems is ported.
 *    Answering `DENIED` routes the caller to its own "permission not granted"
 *    handling, which is exactly what a user would see on Android, instead of a
 *    fake success followed by a confusing failure.
 *
 * An *unknown* permission answers GRANTED (logged once at debug): a permission
 * nobody classified is not evidence of an absent capability, and inventing a
 * denial would break working paths. `hasSystemFeature` does the mirror: an
 * unknown feature answers `false` (Android's own conservative default) and is
 * logged once, so an unmapped probe shows up in the log rather than as a
 * mystery.
 *
 * Diagnostics: `describe()` is the line 桌面设置 shows.
 */
object PlatformCapabilities {

    private const val TAG = "PlatformCapabilities"

    /** One capability, with the sentence a user can be shown. */
    data class Capability(val available: Boolean, val reason: String)

    // -- Permissions ------------------------------------------------------------

    private val permissions: Map<String, Capability> = buildMap {
        fun yes(permission: String, reason: String) {
            put(permission, Capability(true, reason))
        }

        fun no(permission: String, reason: String) {
            put(permission, Capability(false, reason))
        }

        // Delivered for real on this platform.
        yes(Manifest.permission.POST_NOTIFICATIONS, "桌面版通过 WinRT toast / 托盘气泡 / 应用内横幅投递通知")
        yes(Manifest.permission.READ_EXTERNAL_STORAGE, "桌面版直接读写真实文件系统，没有运行时存储授权")
        yes(Manifest.permission.WRITE_EXTERNAL_STORAGE, "桌面版直接读写真实文件系统，没有运行时存储授权")
        yes(Manifest.permission.MANAGE_EXTERNAL_STORAGE, "桌面版直接读写真实文件系统，没有运行时存储授权")
        yes(Manifest.permission.FOREGROUND_SERVICE, "桌面版没有前台服务授权门槛")
        yes(Manifest.permission.WAKE_LOCK, "桌面版没有唤醒锁门槛；系统自己决定休眠")
        yes(Manifest.permission.VIBRATE, "桌面版没有振动硬件，但振动调用是空操作而不是错误")
        yes(Manifest.permission.SYSTEM_ALERT_WINDOW, "桌面版没有悬浮窗授权概念（见 Settings.canDrawOverlays）")

        // Not ported: no microphone/camera access implementation exists.
        no(Manifest.permission.RECORD_AUDIO, "桌面版没有语音识别实现，录音权限无法授予，语音入口保持隐藏")
        no(Manifest.permission.CAMERA, "桌面版没有相机采集实现，拍照入口不可用")

        // Personal-data tools exist as offload CLIs on Android only. The
        // permissions below are spelled as strings because the desktop
        // `android.Manifest` shim does not declare every Android constant; the
        // values are the platform's own ABI strings, not app code.
        no(Manifest.permission.READ_CONTACTS, "桌面版没有通讯录数据源")
        no(Manifest.permission.WRITE_CONTACTS, "桌面版没有通讯录数据源")
        no(Manifest.permission.READ_CALENDAR, "桌面版没有系统日历数据源")
        no(Manifest.permission.WRITE_CALENDAR, "桌面版没有系统日历数据源")
        no(Manifest.permission.ACCESS_FINE_LOCATION, "桌面版没有定位服务实现")
        no(Manifest.permission.ACCESS_COARSE_LOCATION, "桌面版没有定位服务实现")
        no(Manifest.permission.ACCESS_BACKGROUND_LOCATION, "桌面版没有定位服务实现")
        no("android.permission.READ_MEDIA_IMAGES", "桌面版没有系统媒体库；文件通过 Windows 文件对话框访问")
        no("android.permission.READ_MEDIA_VIDEO", "桌面版没有系统媒体库；文件通过 Windows 文件对话框访问")
        no("android.permission.READ_MEDIA_AUDIO", "桌面版没有系统媒体库；文件通过 Windows 文件对话框访问")
        no("android.permission.BODY_SENSORS", "桌面版没有健康数据源")
        no("android.permission.ACTIVITY_RECOGNITION", "桌面版没有活动识别数据源")
        no("android.permission.CALL_PHONE", "桌面版没有电话功能")
        no("android.permission.READ_PHONE_STATE", "桌面版没有电话功能")
        no("android.permission.READ_PHONE_NUMBERS", "桌面版没有电话功能")
        no("android.permission.SEND_SMS", "桌面版没有短信功能")
        no("android.permission.RECEIVE_SMS", "桌面版没有短信功能")
        no("android.permission.READ_SMS", "桌面版没有短信功能")
        no(Manifest.permission.BLUETOOTH_CONNECT, "桌面版没有蓝牙实现")
        no(Manifest.permission.BLUETOOTH_SCAN, "桌面版没有蓝牙实现")
        no("android.permission.BLUETOOTH_ADVERTISE", "桌面版没有蓝牙实现")
        no("android.permission.NEARBY_WIFI_DEVICES", "桌面版没有邻近设备实现")
    }

    /** Permissions already classified at runtime, so an unknown one is logged once. */
    private val unknownPermissions = ConcurrentHashMap<String, Boolean>()
    private val unknownFeatures = ConcurrentHashMap<String, Boolean>()

    /** The capability record for [permission], classifying an unknown one on first use. */
    fun permission(permission: String): Capability = permissions[permission] ?: run {
        if (unknownPermissions.putIfAbsent(permission, true) == null) {
            AppLogger.debug(
                TAG,
                "unclassified permission '$permission' -> GRANTED (no desktop capability is known to be missing)",
            )
        }
        Capability(true, "未分类的权限：桌面版不假定它缺失")
    }

    /** `PackageManager.PERMISSION_GRANTED` / `PERMISSION_DENIED` for [permission]. */
    fun permissionState(permission: String): Int =
        if (permission(permission).available) PackageManager.PERMISSION_GRANTED
        else PackageManager.PERMISSION_DENIED

    /** True when the desktop really implements what [permission] guards. */
    fun isPermissionAvailable(permission: String): Boolean = permission(permission).available

    /** The sentence to show when [permission] is not available, or null when it is. */
    fun permissionReason(permission: String): String? = permission(permission).let {
        if (it.available) null else it.reason
    }

    /** True when **every** permission in [list] is unavailable here (drives the short-circuit). */
    fun noneAvailable(permissions: List<String>): Boolean =
        permissions.isNotEmpty() && permissions.none { isPermissionAvailable(it) }

    // -- Features ---------------------------------------------------------------

    private val features: Map<String, Capability> = buildMap {
        put(
            PackageManager.FEATURE_MICROPHONE,
            Capability(false, "桌面版没有语音识别实现，语音输入入口因此保持隐藏"),
        )
        put(PackageManager.FEATURE_CAMERA, Capability(false, "桌面版没有相机采集实现"))
        put(PackageManager.FEATURE_CAMERA_ANY, Capability(false, "桌面版没有相机采集实现"))
        put(PackageManager.FEATURE_TELEPHONY, Capability(false, "桌面版没有电话功能"))
        put(PackageManager.FEATURE_TOUCHSCREEN, Capability(false, "桌面版用鼠标和键盘，没有触摸屏"))
        put(PackageManager.FEATURE_LOCATION_GPS, Capability(false, "桌面版没有 GPS"))
    }

    /** `PackageManager.hasSystemFeature` — false only where that is the truth. */
    fun hasFeature(feature: String): Boolean = features[feature]?.available ?: run {
        if (unknownFeatures.putIfAbsent(feature, true) == null) {
            AppLogger.debug(TAG, "unclassified system feature '$feature' -> false (Android's default)")
        }
        false
    }

    fun featureReason(feature: String): String = features[feature]?.reason ?: "桌面版未实现该特性"

    // -- Exact alarms -----------------------------------------------------------

    /**
     * Exact alarms: **false** (audit C P2-18).
     *
     * `AlarmManager` here is a `ScheduledThreadPoolExecutor`, so timers do fire
     * punctually — while the process runs. Android's exact-alarm contract, and
     * everything upstream asks this question for, is "fire at this wall-clock
     * time even if the app is not running". Nothing on this platform can honour
     * that once the window is closed, so the honest answer is `false`: callers
     * take their inexact/"needs the app open" branch instead of promising the
     * user an alarm that silently will not ring.
     */
    const val EXACT_ALARMS_AVAILABLE: Boolean = false

    const val EXACT_ALARMS_REASON: String =
        "桌面版的定时任务只在 Minis 运行时有效；关掉应用后无法按精确时间唤醒"

    /** One diagnostic line for 桌面设置. */
    fun describe(): String = buildString {
        val unavailable = permissions.values.count { !it.available }
        append("权限：已分类 ${permissions.size} 项，其中 $unavailable 项在桌面版不可用")
        append(" · 精确闹钟：").append(if (EXACT_ALARMS_AVAILABLE) "可用" else "不可用")
    }
}
