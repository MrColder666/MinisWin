package com.openminis.desktop.system

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 桌面设置 — the desktop's own settings surface.
 *
 * The upstream settings screens are compiled verbatim out of the Android tree and
 * cannot be edited, so the Windows-shell decisions (#3 close-to-tray, #4 autostart,
 * #6/#7/#8 notifications) get their own window. It is opened from the tray menu
 * (桌面设置), from a toast activation (`minis:settings`) and it is a second
 * Compose `Window` declared by `Main.kt` inside the same `application { }` block —
 * the only way Compose Desktop allows a second top-level window.
 *
 * Every row is honest about state it cannot guarantee: autostart reads the
 * registry back after writing, the toast path shows the helper's own exit code
 * and message, and a dev run (no `Minis.exe`) says so instead of offering a
 * toggle that would do nothing.
 */
object DesktopSettingsWindow {

    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    fun open() {
        _visible.value = true
    }

    fun close() {
        _visible.value = false
    }

    fun toggle() {
        _visible.value = !_visible.value
    }
}

private data class DiagnosticSnapshot(
    val autostart: AutoStart.Status = AutoStart.Status(),
    val tray: String = "",
    val foreground: String = "",
    val aumid: String = "",
    val shortcut: String = "",
    val shortcutExists: Boolean = false,
    val toastScript: String = "",
    val powershell: Boolean = false,
    val wscript: Boolean = false,
    val toastDetail: String = "",
    val delivered: String = "",
)

@Composable
fun DesktopSettingsScreen() {
    val config by DesktopSettings.config.collectAsState()
    val notifierDiagnostics by Notifier.diagnostics.collectAsState()
    val schedulerStatus by com.openminis.app.scheduled.AlarmDispatch.status.collectAsState()
    val toastResult by ToastHelper.lastResult.collectAsState()
    val registration by ToastHelper.lastRegistration.collectAsState()

    val scope = rememberCoroutineScope()
    // Opens with whatever the startup prefetch already knows: the autostart
    // switch used to start at "已关闭" and flip a second later, because the
    // `reg query` behind it was issued here (Dispatchers.IO) from scratch.
    var snapshot by remember { mutableStateOf(DiagnosticSnapshot(autostart = AutoStart.cached() ?: AutoStart.Status())) }
    var busy by remember { mutableStateOf(false) }

    fun refresh() {
        AutoStart.prefetch()
        scope.launch {
            val next = withContext(Dispatchers.IO) {
                DiagnosticSnapshot(
                    autostart = AutoStart.status(),
                    tray = TrayIcon.statusText(),
                    foreground = ForegroundState.describe(),
                    aumid = AppIdentity.aumid(),
                    shortcut = AppIdentity.startMenuShortcut()?.absolutePath ?: "（找不到 APPDATA）",
                    shortcutExists = AppIdentity.startMenuShortcut()?.isFile == true,
                    toastScript = ToastHelper.toastScript()?.absolutePath ?: "（未解压）",
                    powershell = PowerShell.isAvailable(),
                    wscript = PowerShell.wscript != null,
                    toastDetail = ToastHelper.status(),
                )
            }
            snapshot = next
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("桌面设置", style = MaterialTheme.typography.titleLarge)
            Text(
                "这些是 Windows 外壳自己的设置：关闭行为、开机自启、系统通知。上游设置页来自 Android 源树，不会显示它们。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SectionTitle("关闭窗口（决策 #3）")
            ToggleRow(
                title = "关闭窗口时最小化到托盘",
                subtitle = if (config.closeToTray) {
                    "点 ✕ 只隐藏窗口：托盘常驻、后台任务和 dock 里的终端都继续跑。"
                } else {
                    "点 ✕ 直接退出 Minis（托盘图标也会消失）。"
                },
                checked = config.closeToTray,
                onChange = { value -> DesktopSettings.update { it.copy(closeToTray = value) } },
            )

            HorizontalDivider(Modifier.padding(vertical = 6.dp))

            SectionTitle("开机自启（决策 #4）")
            val autostart = snapshot.autostart
            ToggleRow(
                title = "登录 Windows 时自动启动 Minis",
                subtitle = when {
                    AppIdentity.executable == null ->
                        "当前是开发运行（javaw.exe），没有可注册的 Minis.exe。"
                    autostart.error != null -> autostart.message
                    autostart.isStale -> "注册表里指向另一个路径：${autostart.command}"
                    autostart.enabled -> "已开启：${autostart.command}"
                    else -> "写入 HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run\\Minis"
                },
                checked = autostart.enabled,
                enabled = !busy && AppIdentity.executable != null,
                onChange = { value ->
                    scope.launch {
                        busy = true
                        val status = withContext(Dispatchers.IO) {
                            if (value) AutoStart.enable() else AutoStart.disable()
                        }
                        snapshot = snapshot.copy(autostart = status)
                        busy = false
                    }
                },
            )
            if (autostart.error != null) {
                Text(
                    "注册表操作失败：${autostart.error}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 6.dp))

            SectionTitle("通知（决策 #6 / #7 / #8）")
            ToggleRow(
                title = "系统通知",
                subtitle = "四类事件：等你回答 / 回合结束 / 后台任务完成 / 错误失败。",
                checked = config.notifyEnabled,
                onChange = { value -> DesktopSettings.update { it.copy(notifyEnabled = value) } },
            )
            ToggleRow(
                title = "等你回答",
                subtitle = "user_ask、权限确认、需要你拍板的配置改动。",
                checked = config.notifyUserAsk,
                enabled = config.notifyEnabled,
                onChange = { value -> DesktopSettings.update { it.copy(notifyUserAsk = value) } },
            )
            ToggleRow(
                title = "回合结束",
                subtitle = "一轮 agent 回复收尾（运行不足 3 秒的不打扰）。",
                checked = config.notifyTurnEnd,
                enabled = config.notifyEnabled,
                onChange = { value -> DesktopSettings.update { it.copy(notifyTurnEnd = value) } },
            )
            ToggleRow(
                title = "后台任务完成",
                subtitle = "子任务 / 定时任务收尾。",
                checked = config.notifyBackgroundJob,
                enabled = config.notifyEnabled,
                onChange = { value -> DesktopSettings.update { it.copy(notifyBackgroundJob = value) } },
            )
            ToggleRow(
                title = "错误失败",
                subtitle = "回合以错误结束，或后台任务失败 / 超时。",
                checked = config.notifyFailure,
                enabled = config.notifyEnabled,
                onChange = { value -> DesktopSettings.update { it.copy(notifyFailure = value) } },
            )
            ToggleRow(
                title = "只在应用不在前台时提醒",
                subtitle = "默认开启（决策 #7）。关掉后即使窗口在前台也会弹通知。",
                checked = config.notifyOnlyWhenAway,
                enabled = config.notifyEnabled,
                onChange = { value -> DesktopSettings.update { it.copy(notifyOnlyWhenAway = value) } },
            )
            ToggleRow(
                title = "使用 Windows 通知（WinRT toast）",
                subtitle = "关掉后只用托盘气泡；两条路都不通时用窗口内横幅。",
                checked = config.toastEnabled,
                enabled = config.notifyEnabled,
                onChange = { value -> DesktopSettings.update { it.copy(toastEnabled = value) } },
            )
            ToggleRow(
                title = "后台调用 PowerShell 时隐去控制台",
                subtitle = "通过 wscript.exe 以隐藏窗口运行，避免黑框闪一下。",
                checked = config.toastViaWscript,
                enabled = config.notifyEnabled && snapshot.wscript,
                onChange = { value -> DesktopSettings.update { it.copy(toastViaWscript = value) } },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = { Notifier.test() }) { Text("测试通知") }
                OutlinedButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { ToastHelper.ensureRegistered(force = true) }
                        refresh()
                    }
                }) { Text("重新注册 AUMID") }
            }

            HorizontalDivider(Modifier.padding(vertical = 6.dp))

            SectionTitle("诊断")
            DiagnosticLine("托盘", snapshot.tray)
            DiagnosticLine("前台状态", snapshot.foreground)
            DiagnosticLine("AppUserModelID", snapshot.aumid)
            DiagnosticLine("开始菜单快捷方式", snapshot.shortcut + if (snapshot.shortcutExists) "（存在）" else "（缺失）")
            DiagnosticLine("辅助脚本", snapshot.toastScript)
            DiagnosticLine("PowerShell / wscript", "powershell=${snapshot.powershell} · wscript=${snapshot.wscript}")
            DiagnosticLine(
                "最近一次 toast",
                toastResult?.let { "${it.outcome} · ${it.detail}（${it.durationMs} ms）" } ?: "本次启动还没有发过",
            )
            DiagnosticLine(
                "最近一次注册",
                registration?.let { "${it.outcome} · ${it.detail}" } ?: "本次启动还没有注册过",
            )
            DiagnosticLine(
                "通知统计",
                "发出 ${notifierDiagnostics.delivered}（气泡 ${notifierDiagnostics.balloons} / 横幅 ${notifierDiagnostics.banners}）" +
                    " · 前台抑制 ${notifierDiagnostics.suppressedForeground}" +
                    " · 重复抑制 ${notifierDiagnostics.suppressedDuplicate}" +
                    " · 设置关闭 ${notifierDiagnostics.suppressedSetting}",
            )
            DiagnosticLine("helper 自检", snapshot.toastDetail)
            // 定时任务：这是这一版新增的一行，也是唯一说清「什么时候真的会跑」的地方。
            // 之前 AlarmManager 注册成功后进程内没有任何接收方，界面只显示「已登记」，
            // 用户以为任务会跑。
            DiagnosticLine("定时任务调度器", schedulerStatus)
            DiagnosticLine(
                "定时任务闹钟接收者",
                com.openminis.app.scheduled.AlarmDispatch.registeredActions()
                    .joinToString(", ")
                    .ifEmpty { "（未注册：任务不会触发）" },
            )
            DiagnosticLine("配置文件", DesktopSettings.file.absolutePath)
            // 审计 C P1-4：这一行是本平台「密钥有没有加密」的唯一界面依据，
            // 不是装饰——DPAPI 不可用时它必须明说，而不是让用户以为已经加密。
            DiagnosticLine("本地密钥（prefs）", com.openminis.desktop.system.Dpapi.describe())

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { refresh() }) { Text("刷新") }
                TextButton(onClick = {
                    runCatching {
                        java.awt.Desktop.getDesktop().open(DesktopSettings.file.parentFile)
                    }.onFailure { AppLogger.warning("DesktopSettings", "open config dir: ${it.message}") }
                }) { Text("打开配置目录") }
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = { WindowController.exit() }) { Text("退出 Minis") }
            }

            Text(
                "提示：这些改动立即生效并写入 desktop.json；关窗行为下一次点 ✕ 时生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun DiagnosticLine(label: String, value: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall)
    }
}
