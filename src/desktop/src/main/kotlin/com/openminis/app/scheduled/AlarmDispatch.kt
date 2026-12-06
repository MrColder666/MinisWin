package com.openminis.app.scheduled

import android.content.Context
import android.content.ManifestReceivers
import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Scheduled-task bootstrap for the Windows build — the three pieces Android gets for
 * free from `AndroidManifest.xml` and `Application.onCreate`.
 *
 * Upstream declares `ScheduledTaskAlarmReceiver` in the manifest, so the platform
 * instantiates it and calls `onReceive` when `AlarmManager` fires. The desktop has no
 * manifest: nothing was registered, `AlarmManager`'s executor called
 * `PendingIntent.send()`, that called `Context.startActivity` (a logging no-op), and
 * the alarm evaporated. Nothing rescheduled the stored tasks at startup either, so a
 * task created in one run was simply gone after a restart.
 *
 * [install] puts the receiver in the platform registry ([ManifestReceivers]) and
 * [start] arms the persisted tasks and the in-process timer, both off the main thread
 * the way `Application.onCreate`-side work is expected to behave.
 */
object AlarmDispatch {

    private const val TAG = "AlarmDispatch"

    @Volatile
    private var installed = false

    /** One background thread: startup must never wait for the task store. */
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "minis-scheduled-boot").apply { isDaemon = true }
    }

    private val _status = MutableStateFlow(
        "定时任务尚未启动（应用还在初始化）。Windows 版不会在 Minis 关闭后触发：没有系统级闹钟服务。",
    )

    /** Human-readable state of the scheduler; the desktop settings page shows it. */
    val status: StateFlow<String> = _status.asStateFlow()

    /** The receivers this build knows how to deliver (diagnostics). */
    fun registeredActions(): Set<String> = ManifestReceivers.registeredActions()

    /** Manifest-equivalent registration. Idempotent; safe to call from any thread. */
    fun install() {
        if (installed) return
        synchronized(this) {
            if (installed) return
            installed = true
            ManifestReceivers.register(ScheduledTaskManager.ACTION_FIRE, ScheduledTaskAlarmReceiver::class.java)
            AppLogger.info(
                TAG,
                "alarm dispatch registered: ${ScheduledTaskManager.ACTION_FIRE} -> " +
                    ScheduledTaskAlarmReceiver::class.java.simpleName,
            )
        }
    }

    /**
     * `Application.onCreate`'s scheduled-task half: re-arm every persisted task and
     * start the in-process timer that fires them on time while the app is open.
     */
    fun start(context: Context) {
        install()
        val appContext = context.applicationContext
        worker.execute {
            val armed = runCatching {
                val manager = ScheduledTaskManager(appContext)
                manager.rescheduleAll()
                manager.list().count { it.enabled }
            }.onFailure {
                AppLogger.error(TAG, "rescheduleAll failed: ${it.message}")
            }.getOrDefault(0)

            val timer = runCatching {
                ScheduledInAppTimer.start(appContext)
                true
            }.onFailure {
                AppLogger.error(TAG, "in-process timer failed to start: ${it.message}")
            }.getOrDefault(false)

            // Be explicit about the limit: this is the honest difference from Android.
            _status.value = buildString {
                append("已重新登记 $armed 个启用的定时任务")
                append(if (timer) "，进程内定时器已启动" else "，进程内定时器未启动（见日志）")
                append("。Windows 版没有系统级闹钟服务：任务只在 Minis 运行时触发，退出 Minis 后不会触发。")
            }
            AppLogger.info(
                TAG,
                "scheduled tasks: re-registered $armed enabled task(s), in-app timer=$timer; " +
                    "they fire only while Minis is running (no OS alarm service on Windows)",
            )
        }
    }
}
