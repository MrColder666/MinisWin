# 右侧 dock · 设计（v0.7.0）

决策 #2（`docs/DESKTOP-SHELL.md`）：**终端 / 浏览器 / 文件预览 = 右侧 dock 面板，不再弹窗；Rootfs 入口删除。**
本文只描述落地方式，交互决定不再讨论。

## 1. 布局

```
Window(原生装饰)
└─ MinisTheme
   └─ DesktopShell          Main.kt
      └─ BoxWithConstraints        ← 拖拽需要窗口宽度
         └─ Row
            ├─ Box(weight 1) → AppNavigation(...)    上游导航图，原样
            └─ DockPanel(containerWidth)             兄弟列，不是浮层
```

因为是 `Row` 的两个兄弟，打开 dock 时聊天区**变窄**而不是被盖住；dock 关闭时聊天恢复全宽。
`AppNavigation` 的签名没变，所以上游导航图一行没动。

## 2. 交互模型

| 动作 | 结果 |
|---|---|
| 任何原来弹窗的入口（菜单 终端 / 浏览器 / 浏览会话文件、`Routes.TERMINAL`、`Routes.FILE_BROWSER`、`Routes.FILE_PREVIEW`、网页预览） | 调 `DockController.open*()`，面板出现并切到对应 tab；路由自己 `pop`，只留一张紧凑提示卡作兜底 |
| tab row 点 终端 / 浏览器 / 文件 | 切换内容（内容各自保活，不重建） |
| 收起（chevron） | 宽度 46 dp 的图标条；点任一图标展开到原宽度和该 tab |
| ✕ | 隐藏面板；shell 进程、浏览器标签、预览页都不销毁，下次打开还在 |
| 拖左边缘（6 dp 把手） | 宽度按**窗口宽度比例**变化，22%–68%，默认 42%；松手时写进 `%LOCALAPPDATA%\Minis\config\dock.txt`（连同最后使用的 tab），重启后还原 |

`DockController`（`com.openminis.desktop.dock`，object，因为调用方是拿不到外壳句柄的上游 composable）：

```kotlin
state: StateFlow<DockState>            // visible / tab / widthFraction / collapsed
open(tab)  toggle(tab)  close()        // toggle: 当前 tab 再点一次就关
openTerminal(session, initCommand, sessionId)
openBrowser(pool, url, panel, historyStore, onNavigate, onClose)
openPreview(holder, title, onClose)
openFiles(directory, file, sessionId, onOpenFile)
consumeInitCommand() closePreview() closePanel() setWidthFraction() persistWidth() toggleCollapsed()
```

## 3. 每个 tab 装什么

### 终端（`DockTerminalTab`）
- `TerminalSession` 启动 **`powershell.exe -NoLogo -NoProfile -NoExit -Command -`**（`MINIS_SHELL` 可覆盖；
  找不到 PowerShell 才退回 Git Bash / `sh`）。stdin/stdout 管道，同一 runspace 存活 → `cd`、变量、函数跨命令保留。
- `transcript: StateFlow<String>`：增量 UTF-8 解码 → ANSI 转义剥离（`AnsiStripper`，跨 chunk 的半截序列会带下去）
  → `\r\n` 归一 → 截断到 20 万字符。它活在 session 里，所以切到浏览器再回来滚动缓冲还在。
- 输入：底部输入框，回车（`onPreviewKeyEvent` + IME action）发送；界面上回显 `PS> <命令>`，因为管道不回显。
- 按钮：`Ctrl+C`（管道没有 SIGINT：写明后杀掉进程树并重启同一 runspace）、清屏、新会话（重启 + 清空）。
- 路由带 `initCommand` 时，命令只发一次（`DockController.consumeInitCommand()`），再进 tab 不会重发。

### 浏览器（`DockBrowserTab`）
- 复用 `CefTabs` / `CefBrowserSurface` / `BrowserTabPool`：**一个 tab 一个 Chromium 浏览器**，
  所以 dock 里的页面就是 `browser_use` 操作的那个页面，关闭 dock 不丢页面。
- 工具栏：后退 / 前进 / 刷新 / 地址栏（回车或 Go）/ 用系统浏览器打开；下面是标签条（切换、关闭、新建）。
- 下载 / 历史 / 浏览器设置是**同一个 tab 里的 inline 面板**（`BrowserPanel`），不再是 Dialog；
  「返回网页」回到页面。历史点击优先走上游传进来的 `onNavigate`。
- 网页预览（`WebPreviewBottomSheet` / `WebPreviewFullscreenScreen`）也占用这个 tab：
  同一个 `WebViewHolder`，关闭时回调上游的 `onDismiss`（聊天自己去销毁 holder）。

### 文件（`DockFilesTab`）
- 根：`%LOCALAPPDATA%\Minis` 下的 workspace / attachments / shared / offloads / browser / skills / memory / downloads。
- 列目录：文件夹在前、忽略大小写排序、隐藏文件开关、`..` 上一级、显示绝对路径。
- 点文件 → 就地预览：文本 `TextPreview`、图片 `ImagePreview`（都是上游现成的 composable）、
  HTML 走同一个 Chromium（`WebPreviewDockContent`）、其它给「用系统程序打开」。
- 上游 `onPreviewFile` 有传进来时优先调它（`Routes.FILE_PREVIEW` 会再进 dock，契约不变），否则就地预览。

## 4. 上游路由现在的行为

| 上游 | 以前 | 现在 |
|---|---|---|
| `TerminalScreen(session, onBack, initCommand, sessionId)` | 全屏说明页 | 把 session 交给 dock 的终端 tab → 提示卡 → `onBack()` |
| `FileBrowserScreen(vm, onBack, onPreviewFile)` | 全屏文件浏览器 | 用 `vm.uiState.currentPath` 定位 dock 文件 tab → 提示卡 → `onBack()` |
| `FilePreviewScreen(item, sessionId, onBack)` | `dialog()` 全屏 Dialog | dock 文件 tab 直接预览该文件 → 提示卡 → `onBack()` |
| `WebPreviewBottomSheet` / `WebPreviewFullscreenScreen` | Dialog 浮层 / 全屏 | dock 浏览器 tab 的预览模式（不渲染任何东西，避免盖住聊天） |
| `BrowserSheet(tabPool, onDismiss)` | 上游 ModalBottomSheet | **桌面替身**（同包同名同签名）→ dock 浏览器 tab + `onDismiss()` |
| `BrowserDownloadsSheet` / `BrowserHistorySheet` / `BrowserSettingsSheet` | Dialog | 同一 tab 的 inline 面板 + `onDismiss()` |
| `Routes.ROOTFS_MANAGEMENT` → `RootfsManagementScreen` | 全屏 + 「浏览文件」按钮 + 镜像列表 | 只剩 Android-only 说明；没有按钮 |
| `MirrorCategoryDetailScreen` / `ContainerDnsScreen` | 全屏说明 | 说明（无动作） |

`BrowserSheet.kt` 因此从 `port/upstream-files.txt` 移除（原因写在该文件末尾的注释里）。

## 5. Rootfs

- 桌面端**没有任何** Rootfs 入口/按钮：`RootfsManagementScreen` 去掉了「浏览文件」、镜像行和 mirror 回调按钮；
  dock、菜单、外壳里都不出现 Rootfs。
- 上游聊天菜单本身没有 Rootfs 项（终端 / 浏览器 / 浏览会话文件 / 技能 / MCP / 记忆 / 用量 / 缓存 / 快速模式…），
  所以那三个入口对应到 dock 的三个 tab。
- 仍存在的一行是上游「设置 → 存储」里 `storage_overview_shell` → `Routes.ROOTFS_MANAGEMENT`：
  `SettingsScreen.kt` / `StorageManagementScreen.kt` 在 `port/upstream-files.txt` 里按原样编译，本轮不可改；
  它的落点就是上面那个纯说明页。

## 6. 占位与已知限制

- 管道不是 PTY：没有行编辑、没有提示符重绘；`Ctrl+C` 只能重启 PowerShell（界面上写明了）。
- 预览 holder 的所有权仍在上游（`ChatScreen`）：聊天销毁 holder 后，dock 的预览页会显示「浏览器拒绝创建」的兜底。
- `WebPreviewBottomSheet` 桌面替身不渲染任何东西——在聊天树里画提示卡等于又盖住聊天。
- dock 内容不会在收起时销毁，但收起状态下不组合 tab 内容（浏览器组件会重新挂载，页面不重载）。
