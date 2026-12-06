# 桌面系统集成 · 设计（v0.8.0）

`docs/DESKTOP-SHELL.md` 里决策 **#3 / #4 / #6 / #7 / #8 / #9** 的落地说明。
全部代码在 `src/desktop/src/main/kotlin/com/openminis/desktop/system/`，随包脚本与图标在
`src/desktop/src/main/resources/system/`。**没有编辑任何上游文件**：设置页、通知调用点都是上游代码，
本轮通过「桌面自己的设置窗口 + 订阅上游状态源」接入。

## 1. 组件

| 文件 | 作用 |
|---|---|
| `TrayIcon.kt` | 托盘常驻图标 + 右键菜单（决策 #3 / #9） |
| `WindowController.kt` | 关窗到托盘、抬起窗口、托盘/通知发起导航 |
| `AutoStart.kt` | `HKCU\…\Run` 读写（决策 #4） |
| `Notifier.kt` | 四类事件 → 门控 → 投递链 → 激活回跳（#6 / #7 / #8） |
| `ToastHelper.kt` | WinRT toast 的 Java 侧：解压脚本、写 payload、起进程、映射退出码 |
| `PowerShell.kt` | 唯一的进程出口：无 shell、硬超时、必杀进程树、永不抛 |
| `ForegroundState.kt` | 「应用是否在前台」的实时判定（决策 #7） |
| `SingleInstance.kt` | 排他锁 + 回环端口转发（toast 点击 / 第二次启动） |
| `DesktopSettings.kt` | `%LOCALAPPDATA%\Minis\config\desktop.json`（原子写） |
| `DesktopSettingsWindow.kt` / `NotificationBanner.kt` | 「桌面设置」窗口；回退链最后一级横幅 |
| `SystemIntegration.kt` | `main()` 的第一步：设置 / AUMID / 单实例 / 启动参数 / 事件源 |
| `resources/system/toast.ps1` | toast 发送 + AUMID 开始菜单快捷方式（注册/反注册/自检） |
| `resources/system/toast-hidden.vbs` | 经 `wscript.exe` 以 window style 0 起 PowerShell（不闪黑框） |
| `resources/system/make-tray-icon.py` | 生成 `minis-tray-{16,32,64}.png` |

## 2. 托盘与关窗（#3 / #9）

- 菜单：**主窗口 / 新会话 / 终端 / 桌面设置 / 退出**。后两项是外壳自身需要：终端走
  `DockController.openTerminal()`（dock 拥有 shell 会话），新会话走 `Routes.chat("__new__<uuid>")`
  （与 App 自己的「新会话」同一条路由）。
- 左键单击（以及双击）抬起并聚焦主窗口：`toFront()` + 恢复最小化 + 一次 `alwaysOnTop` 翻转
  （Windows 不允许后台进程直接抢前台，这是不抢焦点的惯例做法）。
- 关窗：`DesktopConfig.closeToTray`（默认 `true`）→ 隐藏窗口；`false` → 真退出。
  **托盘不存在时一律真退出**（否则会留下一个够不着的进程）。首次隐藏会弹一条窗口内横幅说明。
- 窗口**保持 Windows 原生装饰**（决策 #1）：`Main.kt` 的 `Window(...)` 没有 `undecorated`。

## 3. 开机自启（#4）

```
HKCU\Software\Microsoft\Windows\CurrentVersion\Run
    Minis    REG_SZ    "C:\Program Files\Minis\Minis.exe"
```

- `reg.exe` 以**参数数组**调用（`ProcessBuilder`，不经 `cmd.exe`）→ 路径里任何字符都不会被当成 shell 元字符；
  值本身按 Run 键的约定加引号（未加引号的含空格路径是自启失败的经典原因）。
- 只写 HKCU：jpackage 的 `perUserInstall` 镜像无需管理员。
- 开关状态**回读注册表**：`reg query` 解析出值数据后与当前 `Minis.exe` 比较，路径变了会显示「指向另一个路径」。
- 开发运行（`jpackage.app-path` 缺失 → 进程是 javaw.exe）时开关禁用并写明原因。

## 4. 通知（#6 / #7 / #8）

### 事件源

| 决策 | 事件 | 订阅点 |
|---|---|---|
| #6 ① | 等你回答 / 权限确认 / 需要拍板 | `UserAskCenter.asks`（PENDING）+ `ConfigConfirmationGate.pending`（`minis-config` 改动等待批准） |
| #6 ② | 回合结束 | `SessionActivityTracker.activeSessions` 中会话退出（运行 < 3 s 不打扰）+ `AgentForegroundService.onWorkFinished` |
| #6 ③ | 后台任务完成 | `AgentJobRegistry.completions` 的 `DONE` |
| #6 ④ | 错误失败 | 同上 `FAILED` / `TIMEOUT`；回合以 `ToolOutcome.Error` 收尾时也归到这里 |
| 补充 | 任何走 `android.app.NotificationManager` 的旧路径 | `DesktopNotificationCenter.addItemListener`（带 channel / category / 会话 id） |

> 上游的后台通知实际走 `androidx.core.app.NotificationManagerCompat`，桌面替身只写日志。
> 本轮不改那个文件（不在本任务归属范围），改为订阅它**背后的状态源**——不会漏事件，
> 也正好拿到通知内容里没有的会话 id。

### 门控（#7）

`ForegroundState.isForeground()` 实时问 AWT：**本进程有没有「显示 + 未最小化 + 聚焦」的窗口**。
这样 Compose 的 `Dialog`、桌面设置窗口、主窗口任一在前都算「前台」；隐藏到托盘 / 最小化算「不在前台」。
被前台抑制的提问**不会丢**：记在 `announcedAsks` 之外，窗口失焦时 `rescan()` 补发。

### 投递链

1. **WinRT toast**（`toast.ps1`）：`[Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications,
   ContentType=WindowsRuntime]` + 手搓 toast XML（`activationType="foreground"`，`launch="minis:open/<sid>"`，
   两个按钮 `前往对话` / `忽略`）。先用 `CreateToastNotifier($aumid).Setting` 自检：
   不是 `Enabled` 就直接退出码 3，让调用方回退（否则 Windows 会静默吞掉 toast）。
2. **托盘气泡**：`TrayIcon.displayMessage(...)`（`MessageType` 按事件类型）。
3. **窗口内横幅**：`NotificationBanner`（8 s 自动消失，可「打开」）。
每次结果写进「桌面设置 → 诊断」：退出码 + 脚本原话（`posted aumid=… setting=Enabled` / `notifications DisabledForUser` …）。

### 点击回到对应会话

```
toast 点击/按钮  →  参数串 minis:open/<sessionId>
                 →  Windows 启动第二个 Minis.exe（未打包应用没有 COM 激活器）
                 →  SingleInstance：拿不到锁 → 连回环端口把参数发给主实例 → 自己退出
                 →  Notifier.handleActivation → WindowController.show() + navRequest
                 →  Main.kt 的 LaunchedEffect 执行 navigate(Routes.chat(sessionId))
```

`--aumid-args <token>` 与裸 `<token>` 两种写法都接受（`SystemIntegration.activationTokens`）。

### 不闪黑框 / 不阻塞

`PowerShell.kt` 是唯一出口：`wscript.exe //B //Nologo toast-hidden.vbs <ps1> …`（GUI 子系统宿主，
子进程 window style 0）或退化到 `powershell -WindowStyle Hidden`；`ProcessBuilder` 直连参数；
stdout 合并读到 16 KB；注册 25 s、发送 15 s、状态 15 s 硬超时，超时 kill 进程树。
发送在**单线程有界队列**（8）上跑，队列满即丢弃并计数——绝不阻塞 UI/agent 线程，绝不因通知崩应用。

### AUMID

- 常量 `OpenMinis.MinisWin.Desktop`，同时写 `%LOCALAPPDATA%\Minis\config\aumid.txt`（可在真机上核对/替换）。
- 开始菜单快捷方式 `%APPDATA%\Microsoft\Windows\Start Menu\Programs\Minis.lnk`：
  `IShellLink` + `IPropertyStore`（`PKEY_AppUserModel_ID`）由 `toast.ps1` 里 `Add-Type` 的内联 C# 写；
  `Add-Type` 被策略挡住时退回 `WScript.Shell`（快捷方式有效但无 AUMID，会体现在诊断里）。
- 同时写 `HKCU\Software\Classes\AppUserModelId\<aumid>` 的 `DisplayName` / `IconUri` / `IconBackgroundColor`，
  让通知横幅上的名字和图标正确。

## 5. 设置

`%LOCALAPPDATA%\Minis\config\desktop.json`（原子写，缺失/损坏即默认值）：

```json
{ "closeToTray": true, "notifyEnabled": true, "notifyUserAsk": true, "notifyTurnEnd": true,
  "notifyBackgroundJob": true, "notifyFailure": true, "notifyOnlyWhenAway": true,
  "toastEnabled": true, "toastViaWscript": true, "helperVersion": "0.8.0" }
```

入口：托盘 → **桌面设置**（也可由 `minis:settings` 激活打开）。上游设置页来自 Android 源树，不改。

## 6. 需要真机验证

CI 只编译，下面每一条都必须在真实 Windows 10/11 上过一遍（`桌面设置 → 诊断` 会显示每一步的结果）：

1. **托盘**：图标是否出现在通知区域、是否清晰（16/24/32 px）、左键是否抬起窗口、
   右键菜单五项是否都可点、`终端` 是否打开 dock 的终端 tab、`退出` 是否清掉托盘图标后退出。
2. **关窗**：默认关窗后进程仍在、托盘图标在、再点图标能恢复；把 `closeToTray` 关掉后关窗应真退出。
3. **开机自启**：打开开关 → `reg query HKCU\Software\Microsoft\Windows\CurrentVersion\Run /v Minis`
   应看到带引号的 `Minis.exe`；注销/重启后应自动启动；关闭开关后值应消失。
4. **toast 是否真的出现**：`测试通知` 按钮；如果没出现，看诊断里的 `Setting` 值
   （`DisabledForUser` = 系统通知关；`DisabledForApplication` = 应用被静音；`Unavailable` = WinRT 不可用）。
5. **开始菜单快捷方式与 AUMID**：`%APPDATA%\Microsoft\Windows\Start Menu\Programs\Minis.lnk` 是否创建；
   属性里是否有 AppUserModelID（`Add-Type` 被拦时会是普通快捷方式，诊断里写 `wscript (no aumid: …)`）；
   通知横幅上的应用名/图标是否正确。
6. **点击回跳**：应用最小化到托盘时点 toast 正文 → 窗口应抬起并停在**该会话**；
   点「前往对话」同上；点「忽略」应无动作。应用**完全退出**时点 toast → 应启动 Minis 并进到该会话。
7. **单实例**：应用在跑时再启动一次 `Minis.exe`（或点开始菜单）→ 不应出现第二个窗口，而是抬起现有窗口。
8. **不闪黑框**：连续触发 5 次通知，观察是否有一帧黑色控制台窗口；若有，把「隐去控制台」关掉再试
   （关掉后是 `powershell -WindowStyle Hidden` 路径）。
9. **通知不吵**：应用在前台时任何事件都不该弹 toast（诊断里的「前台抑制」计数应增长）；
   切到别的应用后，原本被抑制的提问应补发一次。
10. **PowerShell 被策略拦**（组策略禁用脚本 / AppLocker）：应回退到托盘气泡或窗口内横幅，且应用不崩。
11. **多实例并发**：`UserAsk` 连续两问 + 后台任务同时结束，确认不重复弹、不卡死。
12. **高分屏**：125 % / 150 % 缩放下托盘图标与 toast 图标是否糊。

## 7. 已知限制

- toast 发出后**无法撤回**（`ToastNotifier.Hide` 需要另一个进程且需要 tag，值不值得另说）；
  问题被回答后旧 toast 会留在操作中心，直到用户清理或点开。
- 未打包应用**没有 COM 激活器**，所以「点击 toast 直接唤回同一进程」在 Windows 上不存在；
  本实现用「第二个进程 + 本地转发」达到同样效果，代价是一次进程启动（约 1–2 s）。
- 冷启动时第一次 toast 会顺带创建快捷方式，可能比后续慢 1–2 s（脚本内已做 marker 缓存）。
- 通知分类是启发式的：`errors`（回合失败）以 `ToolOutcome.Error` 为准，工具级超时/取消不算失败。
